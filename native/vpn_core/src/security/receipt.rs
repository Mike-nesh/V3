use base64::engine::general_purpose::{STANDARD as BASE64_STANDARD, URL_SAFE_NO_PAD};
use base64::Engine;
use ring::constant_time::verify_slices_are_equal;
use ring::digest::{digest, SHA256};
use ring::rand::{SecureRandom, SystemRandom};
use ring::signature::{UnparsedPublicKey, RSA_PKCS1_2048_8192_SHA256};
use rsa::pkcs8::DecodePublicKey;
use rsa::traits::PublicKeyParts;
use rsa::RsaPublicKey;

pub const MAX_RECEIPT_EXPIRY_HORIZON_MS: i64 = 72 * 3_600 * 1_000;
pub const MAX_FRESH_RESPONSE_AGE_MS: i64 = 60_000;
pub const MAX_RECEIPT_ADS_TODAY: i32 = 12;

const MAX_PAYLOAD_B64_BYTES: usize = 16_384;
const MAX_SIGNATURE_B64_BYTES: usize = 4_096;
const MAX_JSON_BYTES: usize = 16_384;
const MAX_INTENT_STATE_BYTES: usize = 32;
const MIN_RSA_KEY_BITS: usize = 2048;

/// ASN.1 OID for `rsaEncryption` (1.2.840.113549.1.1.1).
const RSA_ENCRYPTION_OID_TLV: &[u8] = &[
    0x06, 0x09, 0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x01,
];

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ReceiptError {
    MissingPublicKey,
    InvalidPublicKey,
    InvalidEncoding,
    InvalidSignature,
    MalformedJson,
    IdentityMismatch,
    ResponseTimeout,
    PolicyViolation,
    CryptoFailure,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct VerifiedReceipt {
    pub issued_at_ms: i64,
    pub expires_at_ms: i64,
    pub total_ads: i32,
    pub ads_today: i32,
    pub day: i64,
    pub last_grant_ms: i64,
    pub pending_intent_id: Option<String>,
    pub pending_until_ms: i64,
    pub intent_state: String,
    pub app_verified: bool,
    pub device_ok: bool,
}

pub fn sha256_b64url(input: &[u8]) -> String {
    let hash = digest(&SHA256, input);
    URL_SAFE_NO_PAD.encode(hash.as_ref())
}

pub fn generate_nonce_b64url() -> Result<String, ReceiptError> {
    let mut raw = [0u8; 32];
    SystemRandom::new()
        .fill(&mut raw)
        .map_err(|_| ReceiptError::CryptoFailure)?;
    Ok(URL_SAFE_NO_PAD.encode(raw))
}

pub fn decode_spki_b64(spki_b64: &str) -> Result<Vec<u8>, ReceiptError> {
    let compact: String = spki_b64
        .chars()
        .filter(|c| !c.is_ascii_whitespace())
        .collect();
    if compact.is_empty() {
        return Err(ReceiptError::MissingPublicKey);
    }
    BASE64_STANDARD
        .decode(compact.as_bytes())
        .map_err(|_| ReceiptError::InvalidPublicKey)
}

fn decode_url_safe_flexible(input: &str) -> Result<Vec<u8>, ReceiptError> {
    let trimmed = input.trim().trim_end_matches('=');
    if trimmed.is_empty() {
        return Err(ReceiptError::InvalidEncoding);
    }
    URL_SAFE_NO_PAD
        .decode(trimmed.as_bytes())
        .map_err(|_| ReceiptError::InvalidEncoding)
}

fn read_der_tlv(input: &[u8]) -> Option<(u8, &[u8], &[u8])> {
    let &tag = input.first()?;
    let &len_byte = input.get(1)?;
    let (header_len, value_len) = if (len_byte & 0x80) == 0 {
        (2usize, usize::from(len_byte))
    } else {
        let num_octets = usize::from(len_byte & 0x7f);
        if num_octets == 0 || num_octets > 4 || input.len() < 2 + num_octets {
            return None;
        }
        let mut len = 0usize;
        for &b in &input[2..2 + num_octets] {
            len = (len << 8) | usize::from(b);
        }
        (2 + num_octets, len)
    };
    let end = header_len.checked_add(value_len)?;
    if end > input.len() {
        return None;
    }
    Some((tag, &input[header_len..end], &input[end..]))
}

/// Validates an X.509 SubjectPublicKeyInfo DER RSA key (>= 2048 bits) and extracts its inner PKCS#1 RSAPublicKey DER
/// required by `ring::signature::RSA_PKCS1_2048_8192_SHA256`.
pub fn extract_rsa_pkcs1_from_spki_der(spki_der: &[u8]) -> Result<&[u8], ReceiptError> {
    let rsa_pub =
        RsaPublicKey::from_public_key_der(spki_der).map_err(|_| ReceiptError::InvalidPublicKey)?;
    if rsa_pub.n().bits() < MIN_RSA_KEY_BITS {
        return Err(ReceiptError::InvalidPublicKey);
    }

    let (seq_tag, seq_val, trailing) =
        read_der_tlv(spki_der).ok_or(ReceiptError::InvalidPublicKey)?;
    if seq_tag != 0x30 || !trailing.is_empty() {
        return Err(ReceiptError::InvalidPublicKey);
    }
    let (alg_tag, alg_val, after_alg) =
        read_der_tlv(seq_val).ok_or(ReceiptError::InvalidPublicKey)?;
    if alg_tag != 0x30 || !alg_val.starts_with(RSA_ENCRYPTION_OID_TLV) {
        return Err(ReceiptError::InvalidPublicKey);
    }
    let (bit_tag, bit_val, after_bit) =
        read_der_tlv(after_alg).ok_or(ReceiptError::InvalidPublicKey)?;
    if bit_tag != 0x03 || !after_bit.is_empty() || bit_val.len() < 2 || bit_val[0] != 0x00 {
        return Err(ReceiptError::InvalidPublicKey);
    }
    let pkcs1_der = &bit_val[1..];
    if pkcs1_der.first() != Some(&0x30) {
        return Err(ReceiptError::InvalidPublicKey);
    }
    Ok(pkcs1_der)
}

/// Verifies an RSA-PKCS1v1.5-SHA256 signed receipt envelope and validates every policy and freshness invariant.
#[allow(clippy::too_many_arguments)]
pub fn verify_signed_receipt(
    spki_der: &[u8],
    payload_b64: &str,
    signature_b64: &str,
    expected_sub_sha256: &str,
    expected_nonce: &str,
    started_boottime_ms: i64,
    now_boottime_ms: i64,
    same_boot: bool,
    require_fresh_response: bool,
) -> Result<VerifiedReceipt, ReceiptError> {
    if payload_b64.is_empty()
        || payload_b64.len() > MAX_PAYLOAD_B64_BYTES
        || signature_b64.is_empty()
        || signature_b64.len() > MAX_SIGNATURE_B64_BYTES
    {
        return Err(ReceiptError::InvalidEncoding);
    }

    let pkcs1_der = extract_rsa_pkcs1_from_spki_der(spki_der)?;
    let sig_bytes = decode_url_safe_flexible(signature_b64)?;
    let verifier = UnparsedPublicKey::new(&RSA_PKCS1_2048_8192_SHA256, pkcs1_der);
    verifier
        .verify(payload_b64.as_bytes(), &sig_bytes)
        .map_err(|_| ReceiptError::InvalidSignature)?;

    let payload_json_bytes = decode_url_safe_flexible(payload_b64)?;
    if payload_json_bytes.is_empty() || payload_json_bytes.len() > MAX_JSON_BYTES {
        return Err(ReceiptError::MalformedJson);
    }
    let payload_str =
        std::str::from_utf8(&payload_json_bytes).map_err(|_| ReceiptError::MalformedJson)?;
    let parsed = parse_receipt_json(payload_str)?;

    if parsed.v != 1 {
        return Err(ReceiptError::IdentityMismatch);
    }
    if expected_sub_sha256.is_empty()
        || expected_nonce.is_empty()
        || verify_slices_are_equal(parsed.sub.as_bytes(), expected_sub_sha256.as_bytes()).is_err()
        || verify_slices_are_equal(parsed.nonce.as_bytes(), expected_nonce.as_bytes()).is_err()
    {
        return Err(ReceiptError::IdentityMismatch);
    }

    if started_boottime_ms < 0 {
        return Err(ReceiptError::ResponseTimeout);
    }
    if same_boot && now_boottime_ms < started_boottime_ms {
        return Err(ReceiptError::ResponseTimeout);
    }
    if require_fresh_response {
        if !same_boot {
            return Err(ReceiptError::ResponseTimeout);
        }
        let elapsed = now_boottime_ms.saturating_sub(started_boottime_ms);
        if elapsed > MAX_FRESH_RESPONSE_AGE_MS {
            return Err(ReceiptError::ResponseTimeout);
        }
    }

    if parsed.issued_at_ms <= 0
        || parsed.expires_at_ms < 0
        || parsed.expires_at_ms > parsed.issued_at_ms.saturating_add(MAX_RECEIPT_EXPIRY_HORIZON_MS)
        || parsed.total_ads < 0
        || !(0..=MAX_RECEIPT_ADS_TODAY).contains(&parsed.ads_today)
        || parsed.last_grant_ms < 0
        || parsed.intent_state.len() > MAX_INTENT_STATE_BYTES
    {
        return Err(ReceiptError::PolicyViolation);
    }

    let pending_intent_id = match parsed.pending_intent_id {
        Some(id) if !id.is_empty() => {
            if !is_valid_uuid_lower(&id) {
                return Err(ReceiptError::PolicyViolation);
            }
            Some(id)
        }
        _ => None,
    };

    Ok(VerifiedReceipt {
        issued_at_ms: parsed.issued_at_ms,
        expires_at_ms: parsed.expires_at_ms,
        total_ads: parsed.total_ads,
        ads_today: parsed.ads_today,
        day: parsed.day,
        last_grant_ms: parsed.last_grant_ms,
        pending_intent_id,
        pending_until_ms: parsed.pending_until_ms,
        intent_state: parsed.intent_state,
        app_verified: parsed.app_verified,
        device_ok: parsed.device_ok,
    })
}

pub fn is_valid_uuid_lower(value: &str) -> bool {
    value.len() == 36
        && value
            .bytes()
            .all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f' | b'-'))
}

// ---------- Strict, zero-dependency flat JSON parser for backend reward receipts ----------

#[derive(Debug)]
struct RawReceiptFields {
    v: i64,
    sub: String,
    nonce: String,
    issued_at_ms: i64,
    expires_at_ms: i64,
    total_ads: i32,
    ads_today: i32,
    day: i64,
    last_grant_ms: i64,
    pending_intent_id: Option<String>,
    pending_until_ms: i64,
    intent_state: String,
    app_verified: bool,
    device_ok: bool,
}

#[derive(Debug)]
enum JsonVal {
    Str(String),
    Int(i64),
    Bool(bool),
    Null,
}

struct JsonScanner<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> JsonScanner<'a> {
    fn new(src: &'a str) -> Self {
        Self {
            bytes: src.as_bytes(),
            pos: 0,
        }
    }

    fn skip_ws(&mut self) {
        while self.pos < self.bytes.len() {
            match self.bytes[self.pos] {
                b' ' | b'\t' | b'\r' | b'\n' => self.pos += 1,
                _ => break,
            }
        }
    }

    fn peek(&self) -> Option<u8> {
        self.bytes.get(self.pos).copied()
    }

    fn expect_byte(&mut self, expected: u8) -> Result<(), ReceiptError> {
        self.skip_ws();
        if self.peek() == Some(expected) {
            self.pos += 1;
            Ok(())
        } else {
            Err(ReceiptError::MalformedJson)
        }
    }

    fn parse_string(&mut self) -> Result<String, ReceiptError> {
        self.skip_ws();
        if self.peek() != Some(b'"') {
            return Err(ReceiptError::MalformedJson);
        }
        self.pos += 1;
        let mut out = String::new();
        while self.pos < self.bytes.len() {
            let b = self.bytes[self.pos];
            self.pos += 1;
            match b {
                b'"' => return Ok(out),
                b'\\' => {
                    if self.pos >= self.bytes.len() {
                        return Err(ReceiptError::MalformedJson);
                    }
                    let esc = self.bytes[self.pos];
                    self.pos += 1;
                    match esc {
                        b'"' => out.push('"'),
                        b'\\' => out.push('\\'),
                        b'/' => out.push('/'),
                        b'b' => out.push('\u{0008}'),
                        b'f' => out.push('\u{000c}'),
                        b'n' => out.push('\n'),
                        b'r' => out.push('\r'),
                        b't' => out.push('\t'),
                        b'u' => {
                            if self.pos + 4 > self.bytes.len() {
                                return Err(ReceiptError::MalformedJson);
                            }
                            let hex_str = std::str::from_utf8(&self.bytes[self.pos..self.pos + 4])
                                .map_err(|_| ReceiptError::MalformedJson)?;
                            let code = u16::from_str_radix(hex_str, 16)
                                .map_err(|_| ReceiptError::MalformedJson)?;
                            self.pos += 4;
                            let ch = char::from_u32(u32::from(code))
                                .ok_or(ReceiptError::MalformedJson)?;
                            out.push(ch);
                        }
                        _ => return Err(ReceiptError::MalformedJson),
                    }
                }
                0x00..=0x1f => return Err(ReceiptError::MalformedJson),
                _ => {
                    // Preserve valid multi-byte UTF-8 sequences directly from the source slice.
                    let start = self.pos - 1;
                    if b < 0x80 {
                        out.push(b as char);
                    } else {
                        let width = if (b & 0xe0) == 0xc0 {
                            2
                        } else if (b & 0xf0) == 0xe0 {
                            3
                        } else if (b & 0xf8) == 0xf0 {
                            4
                        } else {
                            return Err(ReceiptError::MalformedJson);
                        };
                        let end = start + width;
                        if end > self.bytes.len() {
                            return Err(ReceiptError::MalformedJson);
                        }
                        let ch_str = std::str::from_utf8(&self.bytes[start..end])
                            .map_err(|_| ReceiptError::MalformedJson)?;
                        out.push_str(ch_str);
                        self.pos = end;
                    }
                }
            }
            if out.len() > 4_096 {
                return Err(ReceiptError::MalformedJson);
            }
        }
        Err(ReceiptError::MalformedJson)
    }

    fn parse_value(&mut self) -> Result<JsonVal, ReceiptError> {
        self.skip_ws();
        match self.peek() {
            Some(b'"') => self.parse_string().map(JsonVal::Str),
            Some(b't') => {
                if self.bytes[self.pos..].starts_with(b"true") {
                    self.pos += 4;
                    Ok(JsonVal::Bool(true))
                } else {
                    Err(ReceiptError::MalformedJson)
                }
            }
            Some(b'f') => {
                if self.bytes[self.pos..].starts_with(b"false") {
                    self.pos += 5;
                    Ok(JsonVal::Bool(false))
                } else {
                    Err(ReceiptError::MalformedJson)
                }
            }
            Some(b'n') => {
                if self.bytes[self.pos..].starts_with(b"null") {
                    self.pos += 4;
                    Ok(JsonVal::Null)
                } else {
                    Err(ReceiptError::MalformedJson)
                }
            }
            Some(b'-' | b'0'..=b'9') => {
                let start = self.pos;
                if self.bytes[self.pos] == b'-' {
                    self.pos += 1;
                }
                let digits_start = self.pos;
                while self.pos < self.bytes.len() && self.bytes[self.pos].is_ascii_digit() {
                    self.pos += 1;
                }
                if self.pos == digits_start {
                    return Err(ReceiptError::MalformedJson);
                }
                let slice = std::str::from_utf8(&self.bytes[start..self.pos])
                    .map_err(|_| ReceiptError::MalformedJson)?;
                let num = slice
                    .parse::<i64>()
                    .map_err(|_| ReceiptError::MalformedJson)?;
                Ok(JsonVal::Int(num))
            }
            _ => Err(ReceiptError::MalformedJson),
        }
    }
}

fn parse_receipt_json(src: &str) -> Result<RawReceiptFields, ReceiptError> {
    let mut scanner = JsonScanner::new(src);
    scanner.expect_byte(b'{')?;
    scanner.skip_ws();

    let mut v: Option<i64> = None;
    let mut sub: Option<String> = None;
    let mut nonce: Option<String> = None;
    let mut issued_at_ms: Option<i64> = None;
    let mut expires_at_ms: Option<i64> = None;
    let mut total_ads: Option<i32> = None;
    let mut ads_today: Option<i32> = None;
    let mut day: Option<i64> = None;
    let mut last_grant_ms: Option<i64> = None;
    let mut pending_intent_id: Option<Option<String>> = None;
    let mut pending_until_ms: Option<i64> = None;
    let mut intent_state: Option<String> = None;
    let mut app_verified: Option<bool> = None;
    let mut device_ok: Option<bool> = None;

    let mut field_count = 0usize;
    if scanner.peek() != Some(b'}') {
        loop {
            field_count += 1;
            if field_count > 32 {
                return Err(ReceiptError::MalformedJson);
            }
            let key = scanner.parse_string()?;
            scanner.expect_byte(b':')?;
            let val = scanner.parse_value()?;

            match key.as_str() {
                "v" => match (v.is_none(), val) {
                    (true, JsonVal::Int(n)) => v = Some(n),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "sub" => match (sub.is_none(), val) {
                    (true, JsonVal::Str(s)) => sub = Some(s),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "nonce" => match (nonce.is_none(), val) {
                    (true, JsonVal::Str(s)) => nonce = Some(s),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "issuedAtMs" => match (issued_at_ms.is_none(), val) {
                    (true, JsonVal::Int(n)) => issued_at_ms = Some(n),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "expiresAtMs" => match (expires_at_ms.is_none(), val) {
                    (true, JsonVal::Int(n)) => expires_at_ms = Some(n),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "totalAds" => match (total_ads.is_none(), val) {
                    (true, JsonVal::Int(n)) => {
                        total_ads = Some(i32::try_from(n).map_err(|_| ReceiptError::PolicyViolation)?);
                    }
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "adsToday" => match (ads_today.is_none(), val) {
                    (true, JsonVal::Int(n)) => {
                        ads_today = Some(i32::try_from(n).map_err(|_| ReceiptError::PolicyViolation)?);
                    }
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "day" => match (day.is_none(), val) {
                    (true, JsonVal::Int(n)) => day = Some(n),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "lastGrantMs" => match (last_grant_ms.is_none(), val) {
                    (true, JsonVal::Int(n)) => last_grant_ms = Some(n),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "pendingIntentId" => match (pending_intent_id.is_none(), val) {
                    (true, JsonVal::Str(s)) => pending_intent_id = Some(Some(s)),
                    (true, JsonVal::Null) => pending_intent_id = Some(None),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "pendingUntilMs" => match (pending_until_ms.is_none(), val) {
                    (true, JsonVal::Int(n)) => pending_until_ms = Some(n),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "intentState" => match (intent_state.is_none(), val) {
                    (true, JsonVal::Str(s)) => intent_state = Some(s),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "appVerified" => match (app_verified.is_none(), val) {
                    (true, JsonVal::Bool(b)) => app_verified = Some(b),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                "deviceOk" => match (device_ok.is_none(), val) {
                    (true, JsonVal::Bool(b)) => device_ok = Some(b),
                    _ => return Err(ReceiptError::MalformedJson),
                },
                _ => {
                    // Ignore unknown flat fields for forward compatibility while keeping strict value typing.
                }
            }

            scanner.skip_ws();
            match scanner.peek() {
                Some(b',') => {
                    scanner.pos += 1;
                }
                Some(b'}') => break,
                _ => return Err(ReceiptError::MalformedJson),
            }
        }
    }

    scanner.expect_byte(b'}')?;
    scanner.skip_ws();
    if scanner.pos != scanner.bytes.len() {
        return Err(ReceiptError::MalformedJson);
    }

    Ok(RawReceiptFields {
        v: v.ok_or(ReceiptError::MalformedJson)?,
        sub: sub.ok_or(ReceiptError::MalformedJson)?,
        nonce: nonce.ok_or(ReceiptError::MalformedJson)?,
        issued_at_ms: issued_at_ms.ok_or(ReceiptError::MalformedJson)?,
        expires_at_ms: expires_at_ms.ok_or(ReceiptError::MalformedJson)?,
        total_ads: total_ads.ok_or(ReceiptError::MalformedJson)?,
        ads_today: ads_today.ok_or(ReceiptError::MalformedJson)?,
        day: day.ok_or(ReceiptError::MalformedJson)?,
        last_grant_ms: last_grant_ms.ok_or(ReceiptError::MalformedJson)?,
        pending_intent_id: pending_intent_id.unwrap_or(None),
        pending_until_ms: pending_until_ms.ok_or(ReceiptError::MalformedJson)?,
        intent_state: intent_state.ok_or(ReceiptError::MalformedJson)?,
        app_verified: app_verified.ok_or(ReceiptError::MalformedJson)?,
        device_ok: device_ok.ok_or(ReceiptError::MalformedJson)?,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use rand_core::OsRng;
    use rsa::pkcs8::EncodePublicKey;
    use rsa::{Pkcs1v15Sign, RsaPrivateKey};

    const SHA256_DIGEST_INFO_PREFIX: [u8; 19] = [
        0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01,
        0x05, 0x00, 0x04, 0x20,
    ];

    fn sign_payload_rsa_sha256(priv_key: &RsaPrivateKey, payload_b64: &str) -> String {
        let hash = digest(&SHA256, payload_b64.as_bytes());
        let mut digest_info = Vec::with_capacity(19 + 32);
        digest_info.extend_from_slice(&SHA256_DIGEST_INFO_PREFIX);
        digest_info.extend_from_slice(hash.as_ref());
        let sig = priv_key
            .sign(Pkcs1v15Sign::new_unprefixed(), &digest_info)
            .expect("sign rsa");
        URL_SAFE_NO_PAD.encode(sig)
    }

    #[test]
    fn verifies_valid_rsa2048_receipt_and_rejects_tampering_or_daily_limit_overflow() {
        let mut rng = OsRng;
        let priv_key = RsaPrivateKey::new(&mut rng, 2048).expect("gen rsa-2048");
        let spki_doc = RsaPublicKey::from(&priv_key)
            .to_public_key_der()
            .expect("encode spki");
        let spki_der = spki_doc.as_bytes();

        let sub = sha256_b64url(b"test-bearer-secret");
        let nonce = generate_nonce_b64url().expect("nonce");
        let issued = 1_760_000_000_000i64;
        let expires = issued + 2 * 3_600 * 1_000;
        let json = format!(
            "{{\"v\":1,\"sub\":\"{sub}\",\"nonce\":\"{nonce}\",\"issuedAtMs\":{issued},\"expiresAtMs\":{expires},\"totalAds\":5,\"adsToday\":3,\"day\":20370,\"lastGrantMs\":{issued},\"pendingIntentId\":\"\",\"pendingUntilMs\":0,\"intentState\":\"granted\",\"appVerified\":true,\"deviceOk\":true}}"
        );
        let payload_b64 = URL_SAFE_NO_PAD.encode(json.as_bytes());
        let sig_b64 = sign_payload_rsa_sha256(&priv_key, &payload_b64);

        let verified = verify_signed_receipt(
            spki_der,
            &payload_b64,
            &sig_b64,
            &sub,
            &nonce,
            10_000,
            10_200,
            true,
            true,
        )
        .expect("valid receipt");
        assert_eq!(verified.total_ads, 5);
        assert_eq!(verified.ads_today, 3);
        assert_eq!(verified.intent_state, "granted");
        assert!(verified.pending_intent_id.is_none());

        // Flip 1 byte in signature -> InvalidSignature
        let mut bad_sig = sig_b64.clone().into_bytes();
        bad_sig[0] = if bad_sig[0] == b'A' { b'B' } else { b'A' };
        assert_eq!(
            verify_signed_receipt(
                spki_der,
                &payload_b64,
                std::str::from_utf8(&bad_sig).unwrap(),
                &sub,
                &nonce,
                10_000,
                10_200,
                true,
                true
            ),
            Err(ReceiptError::InvalidSignature)
        );

        // Enforce strict 12 ads/day (reject 13 even if signed)
        let bad_quota_json = json.replace("\"adsToday\":3", "\"adsToday\":13");
        let bad_payload = URL_SAFE_NO_PAD.encode(bad_quota_json.as_bytes());
        let bad_quota_sig = sign_payload_rsa_sha256(&priv_key, &bad_payload);
        assert_eq!(
            verify_signed_receipt(
                spki_der,
                &bad_payload,
                &bad_quota_sig,
                &sub,
                &nonce,
                10_000,
                10_200,
                true,
                true
            ),
            Err(ReceiptError::PolicyViolation)
        );
    }
}
