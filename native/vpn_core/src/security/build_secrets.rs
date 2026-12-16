use zeroize::Zeroizing;

include!(concat!(env!("OUT_DIR"), "/gb_build_secrets.rs"));

#[inline]
fn mask_byte(index: usize, seed: u64) -> u8 {
    let mut x = seed
        .wrapping_add((index as u64).wrapping_mul(0x9e37_79b9_7f4a_7c15))
        .wrapping_mul(0xbf58_476d_1ce4_e5b9);
    x ^= x >> 30;
    x = x.wrapping_mul(0x94d0_49bb_1331_11eb);
    x ^= x >> 31;
    (x & 0xff) as u8
}

fn unmask_bytes(masked: &[u8], seed: u64) -> Zeroizing<Vec<u8>> {
    let mut out = Zeroizing::new(Vec::with_capacity(masked.len()));
    for (i, &b) in masked.iter().enumerate() {
        out.push(b ^ mask_byte(i, seed));
    }
    out
}

#[inline]
pub fn is_release_build() -> bool {
    BUILD_IS_RELEASE
}

#[inline]
pub fn expected_version_code() -> i64 {
    BUILD_EXPECTED_VERSION_CODE
}

pub fn expected_package_name() -> String {
    let unmasked = unmask_bytes(MASKED_EXPECTED_PACKAGE, PKG_MASK_SEED);
    String::from_utf8(unmasked.to_vec()).unwrap_or_else(|_| "com.thapp.gamebooster".to_string())
}

pub fn expected_release_sha256() -> Option<Zeroizing<[u8; 32]>> {
    if MASKED_EXPECTED_RELEASE_SHA256.len() != 32 {
        return None;
    }
    let mut out = Zeroizing::new([0u8; 32]);
    for (i, &b) in MASKED_EXPECTED_RELEASE_SHA256.iter().enumerate() {
        out[i] = b ^ mask_byte(i, SHA_MASK_SEED);
    }
    Some(out)
}

pub fn rewards_public_key_spki_der() -> Option<Zeroizing<Vec<u8>>> {
    if MASKED_REWARDS_SPKI_DER.is_empty() {
        return None;
    }
    Some(unmask_bytes(MASKED_REWARDS_SPKI_DER, KEY_MASK_SEED))
}

pub fn has_embedded_receipt_key() -> bool {
    !MASKED_REWARDS_SPKI_DER.is_empty()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unmasks_expected_package_name_and_version_code() {
        assert!(!expected_package_name().is_empty());
        assert!(expected_version_code() > 0);
    }
}
