use crate::persistence::atomic_fs::{read_existing_or_bak, write_atomic_verified};
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM};
use ring::rand::{SecureRandom, SystemRandom};
use std::path::Path;
use zeroize::Zeroizing;

pub const VAULT_KEK_LEN: usize = 32;
pub const RECEIPT_VAULT_FILE: &str = "gb_vip_receipt_v2.vault";
pub const CLOCK_VAULT_FILE: &str = "gb_vip_clock_v2.vault";

const VAULT_MAGIC: &[u8; 4] = b"GBV2";
const VAULT_VERSION: u8 = 1;
const VAULT_NONCE_LEN: usize = 12;
const VAULT_HEADER_LEN: usize = 4 + 1 + 1 + VAULT_NONCE_LEN + 4; // 22 bytes
const VAULT_CRC_LEN: usize = 4;
const MAX_PLAINTEXT_BYTES: usize = 65_536;
const MAX_VAULT_FILE_BYTES: usize = VAULT_HEADER_LEN + MAX_PLAINTEXT_BYTES + 16 + VAULT_CRC_LEN;

const AAD_RECEIPT: &[u8] = b"com.thapp.gamebooster/vip-vault-v2/receipt";
const AAD_CLOCK: &[u8] = b"com.thapp.gamebooster/vip-vault-v2/clock";

const RECORD_VERSION: u8 = 1;

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VaultDomain {
    Receipt = 1,
    Clock = 2,
}

impl VaultDomain {
    #[inline]
    const fn as_u8(self) -> u8 {
        self as u8
    }

    #[inline]
    const fn aad(self) -> &'static [u8] {
        match self {
            Self::Receipt => AAD_RECEIPT,
            Self::Clock => AAD_CLOCK,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VaultError {
    InvalidInput,
    CryptoFailure,
    Corrupt,
    Io,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PersistedReceiptRecord {
    pub boot_id: String,
    pub anchor_boottime_ms: i64,
    pub nonce: String,
    pub payload_b64: String,
    pub signature_b64: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct PersistedClockRecord {
    pub last_known_now_ms: i64,
}

pub fn seal_domain_blob(
    kek: &[u8; VAULT_KEK_LEN],
    domain: VaultDomain,
    plaintext: &[u8],
) -> Result<Vec<u8>, VaultError> {
    if plaintext.is_empty() || plaintext.len() > MAX_PLAINTEXT_BYTES {
        return Err(VaultError::InvalidInput);
    }

    let mut nonce_bytes = [0u8; VAULT_NONCE_LEN];
    SystemRandom::new()
        .fill(&mut nonce_bytes)
        .map_err(|_| VaultError::CryptoFailure)?;

    let unbound = UnboundKey::new(&AES_256_GCM, kek).map_err(|_| VaultError::CryptoFailure)?;
    let key = LessSafeKey::new(unbound);

    let mut ciphertext = plaintext.to_vec();
    key.seal_in_place_append_tag(
        Nonce::assume_unique_for_key(nonce_bytes),
        Aad::from(domain.aad()),
        &mut ciphertext,
    )
    .map_err(|_| VaultError::CryptoFailure)?;

    let ct_len = u32::try_from(ciphertext.len()).map_err(|_| VaultError::InvalidInput)?;
    let mut wire = Vec::with_capacity(VAULT_HEADER_LEN + ciphertext.len() + VAULT_CRC_LEN);
    wire.extend_from_slice(VAULT_MAGIC);
    wire.push(VAULT_VERSION);
    wire.push(domain.as_u8());
    wire.extend_from_slice(&nonce_bytes);
    wire.extend_from_slice(&ct_len.to_le_bytes());
    wire.extend_from_slice(&ciphertext);
    let crc = crc32fast::hash(&wire);
    wire.extend_from_slice(&crc.to_le_bytes());
    Ok(wire)
}

pub fn open_domain_blob(
    kek: &[u8; VAULT_KEK_LEN],
    expected_domain: VaultDomain,
    raw: &[u8],
) -> Result<Zeroizing<Vec<u8>>, VaultError> {
    let min_len = VAULT_HEADER_LEN + AES_256_GCM.tag_len() + VAULT_CRC_LEN;
    if raw.len() < min_len || raw.len() > MAX_VAULT_FILE_BYTES {
        return Err(VaultError::Corrupt);
    }
    if &raw[0..4] != VAULT_MAGIC || raw[4] != VAULT_VERSION || raw[5] != expected_domain.as_u8() {
        return Err(VaultError::Corrupt);
    }

    let crc_offset = raw.len() - VAULT_CRC_LEN;
    let stored_crc = u32::from_le_bytes([
        raw[crc_offset],
        raw[crc_offset + 1],
        raw[crc_offset + 2],
        raw[crc_offset + 3],
    ]);
    if crc32fast::hash(&raw[..crc_offset]) != stored_crc {
        return Err(VaultError::Corrupt);
    }

    let mut nonce_bytes = [0u8; VAULT_NONCE_LEN];
    nonce_bytes.copy_from_slice(&raw[6..18]);
    let ct_len = u32::from_le_bytes([raw[18], raw[19], raw[20], raw[21]]) as usize;
    if VAULT_HEADER_LEN + ct_len != crc_offset {
        return Err(VaultError::Corrupt);
    }

    let unbound = UnboundKey::new(&AES_256_GCM, kek).map_err(|_| VaultError::CryptoFailure)?;
    let key = LessSafeKey::new(unbound);

    let mut buf = Zeroizing::new(raw[VAULT_HEADER_LEN..VAULT_HEADER_LEN + ct_len].to_vec());
    let plain_len = key
        .open_in_place(
            Nonce::assume_unique_for_key(nonce_bytes),
            Aad::from(expected_domain.aad()),
            buf.as_mut(),
        )
        .map_err(|_| VaultError::CryptoFailure)?
        .len();
    buf.truncate(plain_len);
    if buf.len() > MAX_PLAINTEXT_BYTES {
        return Err(VaultError::Corrupt);
    }
    Ok(buf)
}

pub fn save_receipt_record(
    vault_dir: &Path,
    kek: &[u8; VAULT_KEK_LEN],
    record: &PersistedReceiptRecord,
) -> Result<(), VaultError> {
    let encoded = encode_receipt_record(record)?;
    let sealed = seal_domain_blob(kek, VaultDomain::Receipt, &encoded)?;
    let target = vault_dir.join(RECEIPT_VAULT_FILE);
    write_atomic_verified(&target, &sealed).map_err(|_| VaultError::Io)
}

pub fn load_receipt_record(
    vault_dir: &Path,
    kek: &[u8; VAULT_KEK_LEN],
) -> Result<Option<PersistedReceiptRecord>, VaultError> {
    let target = vault_dir.join(RECEIPT_VAULT_FILE);
    let Some(raw) = read_existing_or_bak(&target, MAX_VAULT_FILE_BYTES).map_err(|_| VaultError::Io)?
    else {
        return Ok(None);
    };
    let plain = open_domain_blob(kek, VaultDomain::Receipt, &raw)?;
    decode_receipt_record(&plain).map(Some)
}

pub fn save_clock_record(
    vault_dir: &Path,
    kek: &[u8; VAULT_KEK_LEN],
    record: PersistedClockRecord,
) -> Result<(), VaultError> {
    if record.last_known_now_ms <= 0 {
        return Err(VaultError::InvalidInput);
    }
    let mut plain = Zeroizing::new(Vec::with_capacity(9));
    plain.push(RECORD_VERSION);
    plain.extend_from_slice(&record.last_known_now_ms.to_le_bytes());
    let sealed = seal_domain_blob(kek, VaultDomain::Clock, &plain)?;
    let target = vault_dir.join(CLOCK_VAULT_FILE);
    write_atomic_verified(&target, &sealed).map_err(|_| VaultError::Io)
}

pub fn load_clock_record(
    vault_dir: &Path,
    kek: &[u8; VAULT_KEK_LEN],
) -> Result<Option<PersistedClockRecord>, VaultError> {
    let target = vault_dir.join(CLOCK_VAULT_FILE);
    let Some(raw) = read_existing_or_bak(&target, MAX_VAULT_FILE_BYTES).map_err(|_| VaultError::Io)?
    else {
        return Ok(None);
    };
    let plain = open_domain_blob(kek, VaultDomain::Clock, &raw)?;
    if plain.len() != 9 || plain[0] != RECORD_VERSION {
        return Err(VaultError::Corrupt);
    }
    let ms = i64::from_le_bytes([
        plain[1], plain[2], plain[3], plain[4], plain[5], plain[6], plain[7], plain[8],
    ]);
    if ms <= 0 {
        return Err(VaultError::Corrupt);
    }
    Ok(Some(PersistedClockRecord {
        last_known_now_ms: ms,
    }))
}

fn push_len_prefixed(out: &mut Vec<u8>, bytes: &[u8], max_len: usize) -> Result<(), VaultError> {
    if bytes.is_empty() || bytes.len() > max_len {
        return Err(VaultError::InvalidInput);
    }
    let len = u32::try_from(bytes.len()).map_err(|_| VaultError::InvalidInput)?;
    out.extend_from_slice(&len.to_le_bytes());
    out.extend_from_slice(bytes);
    Ok(())
}

fn take_len_prefixed<'a>(
    data: &'a [u8],
    cursor: &mut usize,
    max_len: usize,
) -> Result<&'a str, VaultError> {
    if *cursor + 4 > data.len() {
        return Err(VaultError::Corrupt);
    }
    let len = u32::from_le_bytes([
        data[*cursor],
        data[*cursor + 1],
        data[*cursor + 2],
        data[*cursor + 3],
    ]) as usize;
    *cursor += 4;
    if len == 0 || len > max_len {
        return Err(VaultError::Corrupt);
    }
    let end = cursor.checked_add(len).ok_or(VaultError::Corrupt)?;
    if end > data.len() {
        return Err(VaultError::Corrupt);
    }
    let slice = &data[*cursor..end];
    *cursor = end;
    std::str::from_utf8(slice).map_err(|_| VaultError::Corrupt)
}

fn encode_receipt_record(record: &PersistedReceiptRecord) -> Result<Zeroizing<Vec<u8>>, VaultError> {
    if record.anchor_boottime_ms < 0 {
        return Err(VaultError::InvalidInput);
    }
    let mut out = Zeroizing::new(Vec::with_capacity(
        1 + 8
            + 4
            + record.boot_id.len()
            + 4
            + record.nonce.len()
            + 4
            + record.payload_b64.len()
            + 4
            + record.signature_b64.len(),
    ));
    out.push(RECORD_VERSION);
    out.extend_from_slice(&record.anchor_boottime_ms.to_le_bytes());
    push_len_prefixed(&mut out, record.boot_id.as_bytes(), 128)?;
    push_len_prefixed(&mut out, record.nonce.as_bytes(), 256)?;
    push_len_prefixed(&mut out, record.payload_b64.as_bytes(), 16_384)?;
    push_len_prefixed(&mut out, record.signature_b64.as_bytes(), 4_096)?;
    Ok(out)
}

fn decode_receipt_record(data: &[u8]) -> Result<PersistedReceiptRecord, VaultError> {
    if data.len() < 9 || data[0] != RECORD_VERSION {
        return Err(VaultError::Corrupt);
    }
    let anchor_boottime_ms = i64::from_le_bytes([
        data[1], data[2], data[3], data[4], data[5], data[6], data[7], data[8],
    ]);
    if anchor_boottime_ms < 0 {
        return Err(VaultError::Corrupt);
    }
    let mut cursor = 9usize;
    let boot_id = take_len_prefixed(data, &mut cursor, 128)?.to_string();
    let nonce = take_len_prefixed(data, &mut cursor, 256)?.to_string();
    let payload_b64 = take_len_prefixed(data, &mut cursor, 16_384)?.to_string();
    let signature_b64 = take_len_prefixed(data, &mut cursor, 4_096)?.to_string();
    if cursor != data.len() {
        return Err(VaultError::Corrupt);
    }
    Ok(PersistedReceiptRecord {
        boot_id,
        anchor_boottime_ms,
        nonce,
        payload_b64,
        signature_b64,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicU64, Ordering};

    static VAULT_TEST_SEQ: AtomicU64 = AtomicU64::new(1);

    fn temp_vault_dir(label: &str) -> std::path::PathBuf {
        let seq = VAULT_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_vip_vault_test_{label}_{}_{seq}",
            std::process::id()
        ));
        std::fs::create_dir_all(&dir).expect("create temp vault dir");
        dir
    }

    #[test]
    fn vault_roundtrip_enforces_domain_aad_and_rejects_swapping_or_tampering() {
        let dir = temp_vault_dir("aad");
        let kek = [0x42u8; VAULT_KEK_LEN];

        let rec = PersistedReceiptRecord {
            boot_id: "550e8400-e29b-41d4-a716-446655440000".to_string(),
            anchor_boottime_ms: 123_456,
            nonce: "nonce-value-123".to_string(),
            payload_b64: "eyJ2IjoxfQ".to_string(),
            signature_b64: "c2lnbmF0dXJl".to_string(),
        };
        save_receipt_record(&dir, &kek, &rec).expect("save receipt");
        save_clock_record(
            &dir,
            &kek,
            PersistedClockRecord {
                last_known_now_ms: 1_760_000_000_000,
            },
        )
        .expect("save clock");

        assert_eq!(load_receipt_record(&dir, &kek).expect("load receipt"), Some(rec));
        assert_eq!(
            load_clock_record(&dir, &kek).expect("load clock"),
            Some(PersistedClockRecord {
                last_known_now_ms: 1_760_000_000_000
            })
        );

        // Ciphertext swapping attack: copy clock blob over receipt blob -> MUST fail AAD/domain check
        let clock_bytes = std::fs::read(dir.join(CLOCK_VAULT_FILE)).expect("read clock file");
        assert_eq!(
            open_domain_blob(&kek, VaultDomain::Receipt, &clock_bytes),
            Err(VaultError::Corrupt)
        );

        // Flip 1 bit in receipt ciphertext -> MUST fail CRC32/GCM
        let mut receipt_bytes =
            std::fs::read(dir.join(RECEIPT_VAULT_FILE)).expect("read receipt file");
        receipt_bytes[25] ^= 0x01;
        assert_eq!(
            open_domain_blob(&kek, VaultDomain::Receipt, &receipt_bytes),
            Err(VaultError::Corrupt)
        );

        // Wrong KEK -> MUST fail AEAD
        let wrong_kek = [0x99u8; VAULT_KEK_LEN];
        assert_eq!(
            load_receipt_record(&dir, &wrong_kek),
            Err(VaultError::CryptoFailure)
        );

        let _ = std::fs::remove_dir_all(&dir);
    }
}
