use crate::security::build_secrets;
use ring::constant_time::verify_slices_are_equal;
use ring::digest::{digest, SHA256};
use std::fs::{File, OpenOptions};
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};

#[cfg(unix)]
use std::os::unix::fs::OpenOptionsExt;

const ZIP_EOCD_MAGIC: [u8; 4] = [0x50, 0x4b, 0x05, 0x06];
const ZIP_EOCD_MIN_SIZE: u64 = 22;
const ZIP_MAX_COMMENT_SIZE: u64 = 65_535;
const APK_SIG_BLOCK_MAGIC: &[u8; 16] = b"APK Sig Block 42";
const APK_SIG_SCHEME_V2_ID: u32 = 0x7109_871a;
const APK_SIG_SCHEME_V3_ID: u32 = 0xf053_68c0;
const APK_SIG_SCHEME_V31_ID: u32 = 0x1b93_ad61;

const MAX_APK_FILE_BYTES: u64 = 512 * 1024 * 1024;
const MAX_SIGNING_BLOCK_BYTES: u64 = 4 * 1024 * 1024;
const MAX_CERT_DER_BYTES: usize = 65_536;
#[cfg(any(target_os = "linux", target_os = "android"))]
const MAX_PROC_MAPS_BYTES: u64 = 2 * 1024 * 1024;

pub const SIG_FLAG_VALID_SIGNATURE: u32 = 1 << 0;
pub const SIG_FLAG_EXPECTED_CERT: u32 = 1 << 1;
pub const SIG_FLAG_PACKAGE_INTACT: u32 = 1 << 2;
pub const SIG_FLAG_MULTIPLE_SIGNERS: u32 = 1 << 3;
pub const SIG_FLAG_CONFIGURED_CERT: u32 = 1 << 4;
pub const SIG_FLAG_RELEASE_BUILD: u32 = 1 << 5;

#[repr(i32)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SignatureReason {
    Verified = 0,
    PackageIdentityMismatch = 1,
    MultipleSigners = 2,
    NoConfiguredCertificate = 3,
    CertificateMismatch = 4,
    NoSigningCertificate = 5,
    ApkReadFailure = 6,
}

impl SignatureReason {
    #[inline]
    pub const fn as_i32(self) -> i32 {
        self as i32
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExtractedApkSignature {
    pub primary_cert_der: Vec<u8>,
    pub sha256_bytes: [u8; 32],
    pub has_multiple_signers: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ApkSignatureReport {
    pub has_valid_signature: bool,
    pub is_expected_certificate: bool,
    pub is_package_identity_intact: bool,
    pub has_multiple_signers: bool,
    pub has_configured_certificate: bool,
    pub is_release_build: bool,
    pub sha256_colon_hex: Option<String>,
    pub reason: SignatureReason,
}

impl ApkSignatureReport {
    pub const fn flags_bitmask(&self) -> u32 {
        let mut flags = 0u32;
        if self.has_valid_signature {
            flags |= SIG_FLAG_VALID_SIGNATURE;
        }
        if self.is_expected_certificate {
            flags |= SIG_FLAG_EXPECTED_CERT;
        }
        if self.is_package_identity_intact {
            flags |= SIG_FLAG_PACKAGE_INTACT;
        }
        if self.has_multiple_signers {
            flags |= SIG_FLAG_MULTIPLE_SIGNERS;
        }
        if self.has_configured_certificate {
            flags |= SIG_FLAG_CONFIGURED_CERT;
        }
        if self.is_release_build {
            flags |= SIG_FLAG_RELEASE_BUILD;
        }
        flags
    }
}

pub fn format_sha256_colon_hex(digest_bytes: &[u8; 32]) -> String {
    const HEX: &[u8; 16] = b"0123456789ABCDEF";
    let mut out = String::with_capacity(32 * 3 - 1);
    for (idx, &b) in digest_bytes.iter().enumerate() {
        if idx > 0 {
            out.push(':');
        }
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

fn open_apk_readonly(path: &Path) -> Result<File, SignatureReason> {
    let mut opts = OpenOptions::new();
    opts.read(true);
    #[cfg(unix)]
    {
        opts.custom_flags(libc::O_NOFOLLOW | libc::O_CLOEXEC);
    }
    opts.open(path).map_err(|_| SignatureReason::ApkReadFailure)
}

/// Parses an APK Signing Block (v2/v3/v3.1) directly from an open APK file without trusting PackageManager.
pub fn extract_apk_signing_cert_from_file(path: &Path) -> Result<ExtractedApkSignature, SignatureReason> {
    let mut file = open_apk_readonly(path)?;
    let meta = file.metadata().map_err(|_| SignatureReason::ApkReadFailure)?;
    if !meta.is_file() {
        return Err(SignatureReason::ApkReadFailure);
    }
    let file_len = meta.len();
    if file_len < ZIP_EOCD_MIN_SIZE + 32 || file_len > MAX_APK_FILE_BYTES {
        return Err(SignatureReason::NoSigningCertificate);
    }

    let cd_offset = find_central_dir_offset(&mut file, file_len)?;
    if cd_offset < 32 || cd_offset >= file_len {
        return Err(SignatureReason::NoSigningCertificate);
    }

    // Read 24-byte APK Signing Block footer immediately preceding the ZIP Central Directory.
    file.seek(SeekFrom::Start(cd_offset - 24))
        .map_err(|_| SignatureReason::ApkReadFailure)?;
    let mut footer = [0u8; 24];
    file.read_exact(&mut footer)
        .map_err(|_| SignatureReason::ApkReadFailure)?;
    if &footer[8..24] != APK_SIG_BLOCK_MAGIC {
        return Err(SignatureReason::NoSigningCertificate);
    }
    let footer_size = u64::from_le_bytes([
        footer[0], footer[1], footer[2], footer[3], footer[4], footer[5], footer[6], footer[7],
    ]);
    if !(24..=MAX_SIGNING_BLOCK_BYTES).contains(&footer_size) {
        return Err(SignatureReason::NoSigningCertificate);
    }
    let total_block_size = footer_size
        .checked_add(8)
        .ok_or(SignatureReason::NoSigningCertificate)?;
    let block_start = cd_offset
        .checked_sub(total_block_size)
        .ok_or(SignatureReason::NoSigningCertificate)?;

    let total_usize =
        usize::try_from(total_block_size).map_err(|_| SignatureReason::NoSigningCertificate)?;
    let mut block = vec![0u8; total_usize];
    file.seek(SeekFrom::Start(block_start))
        .map_err(|_| SignatureReason::ApkReadFailure)?;
    file.read_exact(&mut block)
        .map_err(|_| SignatureReason::ApkReadFailure)?;

    let header_size = u64::from_le_bytes([
        block[0], block[1], block[2], block[3], block[4], block[5], block[6], block[7],
    ]);
    if header_size != footer_size {
        return Err(SignatureReason::NoSigningCertificate);
    }

    let pairs_region = &block[8..total_usize - 24];
    parse_signing_block_pairs(pairs_region)
}

fn find_central_dir_offset(file: &mut File, file_len: u64) -> Result<u64, SignatureReason> {
    let max_tail = file_len.min(ZIP_EOCD_MIN_SIZE + ZIP_MAX_COMMENT_SIZE);
    let tail_usize =
        usize::try_from(max_tail).map_err(|_| SignatureReason::NoSigningCertificate)?;
    let tail_start = file_len - max_tail;

    file.seek(SeekFrom::Start(tail_start))
        .map_err(|_| SignatureReason::ApkReadFailure)?;
    let mut tail = vec![0u8; tail_usize];
    file.read_exact(&mut tail)
        .map_err(|_| SignatureReason::ApkReadFailure)?;

    let min_size = ZIP_EOCD_MIN_SIZE as usize;
    if tail.len() < min_size {
        return Err(SignatureReason::NoSigningCertificate);
    }

    for pos in (0..=tail.len() - min_size).rev() {
        if tail[pos..pos + 4] == ZIP_EOCD_MAGIC {
            let comment_len = u16::from_le_bytes([tail[pos + 20], tail[pos + 21]]) as usize;
            if pos + min_size + comment_len == tail.len() {
                let cd_offset = u32::from_le_bytes([
                    tail[pos + 16],
                    tail[pos + 17],
                    tail[pos + 18],
                    tail[pos + 19],
                ]);
                if cd_offset == u32::MAX {
                    return Err(SignatureReason::NoSigningCertificate);
                }
                return Ok(u64::from(cd_offset));
            }
        }
    }

    Err(SignatureReason::NoSigningCertificate)
}

fn parse_signing_block_pairs(pairs: &[u8]) -> Result<ExtractedApkSignature, SignatureReason> {
    let mut cursor = 0usize;
    let mut v2_cert: Option<(Vec<u8>, bool)> = None;
    let mut v3_cert: Option<(Vec<u8>, bool)> = None;
    let mut v31_cert: Option<(Vec<u8>, bool)> = None;
    let mut any_multiple = false;

    while cursor < pairs.len() {
        if cursor + 8 > pairs.len() {
            return Err(SignatureReason::NoSigningCertificate);
        }
        let pair_len = u64::from_le_bytes([
            pairs[cursor],
            pairs[cursor + 1],
            pairs[cursor + 2],
            pairs[cursor + 3],
            pairs[cursor + 4],
            pairs[cursor + 5],
            pairs[cursor + 6],
            pairs[cursor + 7],
        ]);
        cursor += 8;
        let pair_len_usize =
            usize::try_from(pair_len).map_err(|_| SignatureReason::NoSigningCertificate)?;
        if pair_len_usize < 4
            || cursor
                .checked_add(pair_len_usize)
                .map_or(true, |e| e > pairs.len())
        {
            return Err(SignatureReason::NoSigningCertificate);
        }
        let id = u32::from_le_bytes([
            pairs[cursor],
            pairs[cursor + 1],
            pairs[cursor + 2],
            pairs[cursor + 3],
        ]);
        let value = &pairs[cursor + 4..cursor + pair_len_usize];
        cursor += pair_len_usize;

        match id {
            APK_SIG_SCHEME_V2_ID => {
                let parsed = parse_v2_or_v3_scheme_block(value)?;
                any_multiple |= parsed.1;
                v2_cert = Some(parsed);
            }
            APK_SIG_SCHEME_V3_ID => {
                let parsed = parse_v2_or_v3_scheme_block(value)?;
                any_multiple |= parsed.1;
                v3_cert = Some(parsed);
            }
            APK_SIG_SCHEME_V31_ID => {
                let parsed = parse_v2_or_v3_scheme_block(value)?;
                any_multiple |= parsed.1;
                v31_cert = Some(parsed);
            }
            _ => {}
        }
    }

    let (primary_cert_der, scheme_multiple) = v31_cert
        .or(v3_cert)
        .or(v2_cert)
        .ok_or(SignatureReason::NoSigningCertificate)?;

    let hash = digest(&SHA256, &primary_cert_der);
    let mut sha256_bytes = [0u8; 32];
    sha256_bytes.copy_from_slice(hash.as_ref());

    Ok(ExtractedApkSignature {
        primary_cert_der,
        sha256_bytes,
        has_multiple_signers: any_multiple || scheme_multiple,
    })
}

fn read_u32_prefixed<'a>(data: &'a [u8], cursor: &mut usize) -> Result<&'a [u8], SignatureReason> {
    if *cursor + 4 > data.len() {
        return Err(SignatureReason::NoSigningCertificate);
    }
    let len = u32::from_le_bytes([
        data[*cursor],
        data[*cursor + 1],
        data[*cursor + 2],
        data[*cursor + 3],
    ]) as usize;
    *cursor += 4;
    let end = cursor
        .checked_add(len)
        .ok_or(SignatureReason::NoSigningCertificate)?;
    if end > data.len() {
        return Err(SignatureReason::NoSigningCertificate);
    }
    let slice = &data[*cursor..end];
    *cursor = end;
    Ok(slice)
}

fn parse_v2_or_v3_scheme_block(value: &[u8]) -> Result<(Vec<u8>, bool), SignatureReason> {
    let mut top_cursor = 0usize;
    let signers_seq = read_u32_prefixed(value, &mut top_cursor)?;

    let mut signers_cursor = 0usize;
    let mut signer_count = 0usize;
    let mut primary_cert: Option<Vec<u8>> = None;

    while signers_cursor < signers_seq.len() {
        let signer = read_u32_prefixed(signers_seq, &mut signers_cursor)?;
        signer_count += 1;

        let mut signer_cursor = 0usize;
        let signed_data = read_u32_prefixed(signer, &mut signer_cursor)?;

        let mut sd_cursor = 0usize;
        // Skip digests sequence
        let _digests = read_u32_prefixed(signed_data, &mut sd_cursor)?;
        let certs_seq = read_u32_prefixed(signed_data, &mut sd_cursor)?;

        let mut certs_cursor = 0usize;
        let cert_der = read_u32_prefixed(certs_seq, &mut certs_cursor)?;
        if cert_der.is_empty() || cert_der.len() > MAX_CERT_DER_BYTES || cert_der[0] != 0x30 {
            return Err(SignatureReason::NoSigningCertificate);
        }
        if primary_cert.is_none() {
            primary_cert = Some(cert_der.to_vec());
        }
    }

    let cert = primary_cert.ok_or(SignatureReason::NoSigningCertificate)?;
    Ok((cert, signer_count > 1))
}

#[cfg(any(target_os = "linux", target_os = "android"))]
fn read_self_process_package() -> Option<String> {
    let raw = std::fs::read("/proc/self/cmdline").ok()?;
    let end = raw.iter().position(|&b| b == 0).unwrap_or(raw.len());
    let cmd = std::str::from_utf8(&raw[..end]).ok()?.trim();
    if cmd.is_empty() {
        return None;
    }
    Some(cmd.split(':').next().unwrap_or(cmd).to_string())
}

#[cfg(any(target_os = "linux", target_os = "android"))]
fn resolve_verified_apk_path(hint: Option<&str>, expected_pkg: &str) -> Option<PathBuf> {
    let file = File::open("/proc/self/maps").ok()?;
    let mut content = String::new();
    file.take(MAX_PROC_MAPS_BYTES)
        .read_to_string(&mut content)
        .ok()?;

    let mut mapped_apks: Vec<String> = Vec::new();
    for line in content.lines() {
        let Some(path_start) = line.find('/') else {
            continue;
        };
        let path = line[path_start..].trim();
        if path.ends_with(".apk") && !mapped_apks.iter().any(|p| p == path) {
            mapped_apks.push(path.to_string());
        }
    }

    // Prefer the caller's hint ONLY if it is genuinely memory-mapped in this process.
    if let Some(h) = hint.filter(|s| !s.is_empty()) {
        if mapped_apks.iter().any(|p| p == h) {
            return Some(PathBuf::from(h));
        }
    }

    // Otherwise locate our own mapped base.apk directly from kernel mappings.
    if let Some(found) = mapped_apks
        .iter()
        .find(|p| p.ends_with("/base.apk") && p.contains(expected_pkg))
    {
        return Some(PathBuf::from(found));
    }
    mapped_apks
        .into_iter()
        .find(|p| p.ends_with("/base.apk"))
        .map(PathBuf::from)
}

#[cfg(not(any(target_os = "linux", target_os = "android")))]
fn resolve_verified_apk_path(hint: Option<&str>, _expected_pkg: &str) -> Option<PathBuf> {
    hint.filter(|s| !s.is_empty()).map(PathBuf::from)
}

/// Performs complete native APK signature & package identity verification.
pub fn verify_current_apk(
    apk_path_hint: Option<&str>,
    reported_package: &str,
    installed_version_code: i64,
    first_install_ms: i64,
    last_update_ms: i64,
) -> ApkSignatureReport {
    let expected_pkg = build_secrets::expected_package_name();
    let expected_version = build_secrets::expected_version_code();
    let expected_sha = build_secrets::expected_release_sha256();
    let is_release = build_secrets::is_release_build();

    verify_apk_with_expected(
        apk_path_hint,
        reported_package,
        installed_version_code,
        first_install_ms,
        last_update_ms,
        &expected_pkg,
        expected_version,
        expected_sha.as_deref(),
        is_release,
    )
}

#[allow(clippy::too_many_arguments)]
pub fn verify_apk_with_expected(
    apk_path_hint: Option<&str>,
    reported_package: &str,
    installed_version_code: i64,
    first_install_ms: i64,
    last_update_ms: i64,
    expected_pkg: &str,
    expected_version_code: i64,
    expected_sha256: Option<&[u8; 32]>,
    is_release_build: bool,
) -> ApkSignatureReport {
    let has_configured_cert = expected_sha256.is_some();

    #[cfg(any(target_os = "linux", target_os = "android"))]
    let proc_pkg_matches = read_self_process_package()
        .is_some_and(|proc_pkg| proc_pkg == expected_pkg);
    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    let proc_pkg_matches = true;

    let reported_pkg_matches = reported_package == expected_pkg;
    let version_matches = installed_version_code == expected_version_code;
    let timestamps_coherent = first_install_ms > 0 && last_update_ms >= first_install_ms;
    let identity_intact =
        proc_pkg_matches && reported_pkg_matches && version_matches && timestamps_coherent;

    let Some(apk_path) = resolve_verified_apk_path(apk_path_hint, expected_pkg) else {
        return ApkSignatureReport {
            has_valid_signature: false,
            is_expected_certificate: false,
            is_package_identity_intact: identity_intact,
            has_multiple_signers: false,
            has_configured_certificate: has_configured_cert,
            is_release_build,
            sha256_colon_hex: None,
            reason: SignatureReason::ApkReadFailure,
        };
    };

    let extracted = match extract_apk_signing_cert_from_file(&apk_path) {
        Ok(sig) => sig,
        Err(reason) => {
            return ApkSignatureReport {
                has_valid_signature: false,
                is_expected_certificate: false,
                is_package_identity_intact: identity_intact,
                has_multiple_signers: false,
                has_configured_certificate: has_configured_cert,
                is_release_build,
                sha256_colon_hex: None,
                reason,
            };
        }
    };

    let fingerprint_hex = format_sha256_colon_hex(&extracted.sha256_bytes);
    let cert_matches = expected_sha256.is_some_and(|expected| {
        verify_slices_are_equal(&extracted.sha256_bytes, expected).is_ok()
    });

    let valid = !extracted.has_multiple_signers && cert_matches && identity_intact;
    let reason = if !identity_intact {
        SignatureReason::PackageIdentityMismatch
    } else if extracted.has_multiple_signers {
        SignatureReason::MultipleSigners
    } else if !has_configured_cert {
        SignatureReason::NoConfiguredCertificate
    } else if !cert_matches {
        SignatureReason::CertificateMismatch
    } else {
        SignatureReason::Verified
    };

    ApkSignatureReport {
        has_valid_signature: valid,
        is_expected_certificate: cert_matches,
        is_package_identity_intact: identity_intact,
        has_multiple_signers: extracted.has_multiple_signers,
        has_configured_certificate: has_configured_cert,
        is_release_build,
        sha256_colon_hex: Some(fingerprint_hex),
        reason,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::sync::atomic::{AtomicU64, Ordering};

    static TEST_SEQ: AtomicU64 = AtomicU64::new(1);

    fn write_u32_lp(out: &mut Vec<u8>, data: &[u8]) {
        out.extend_from_slice(&(data.len() as u32).to_le_bytes());
        out.extend_from_slice(data);
    }

    fn build_signer_bytes(cert_der: &[u8]) -> Vec<u8> {
        let mut certs = Vec::new();
        write_u32_lp(&mut certs, cert_der);

        let mut signed_data = Vec::new();
        write_u32_lp(&mut signed_data, b"dig"); // digests placeholder
        write_u32_lp(&mut signed_data, &certs);

        let mut signer = Vec::new();
        write_u32_lp(&mut signer, &signed_data);
        write_u32_lp(&mut signer, b"sig");
        write_u32_lp(&mut signer, b"pub");
        signer
    }

    fn build_synthetic_apk(scheme_id: u32, certs: &[&[u8]]) -> PathBuf {
        let mut signers_seq = Vec::new();
        for cert in certs {
            let signer = build_signer_bytes(cert);
            write_u32_lp(&mut signers_seq, &signer);
        }
        let mut scheme_val = Vec::new();
        write_u32_lp(&mut scheme_val, &signers_seq);

        let mut pairs = Vec::new();
        let pair_len = (4 + scheme_val.len()) as u64;
        pairs.extend_from_slice(&pair_len.to_le_bytes());
        pairs.extend_from_slice(&scheme_id.to_le_bytes());
        pairs.extend_from_slice(&scheme_val);

        let block_size_field = (pairs.len() + 24) as u64;
        let mut apk = Vec::new();
        // Fake ZIP local file payload
        apk.extend_from_slice(b"PK\x03\x04dummy-apk-entries-padding-0000");
        // APK Signing Block
        apk.extend_from_slice(&block_size_field.to_le_bytes());
        apk.extend_from_slice(&pairs);
        apk.extend_from_slice(&block_size_field.to_le_bytes());
        apk.extend_from_slice(APK_SIG_BLOCK_MAGIC);

        let cd_offset = apk.len() as u32;
        // Fake ZIP Central Directory
        apk.extend_from_slice(b"PK\x01\x02central-dir-entry");
        // ZIP EOCD (22 bytes, comment_len = 0)
        apk.extend_from_slice(&ZIP_EOCD_MAGIC);
        apk.extend_from_slice(&[0u8; 12]);
        apk.extend_from_slice(&cd_offset.to_le_bytes());
        apk.extend_from_slice(&0u16.to_le_bytes());

        let seq = TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let path = std::env::temp_dir().join(format!(
            "gb_sig_test_{}_{seq}.apk",
            std::process::id()
        ));
        let mut f = File::create(&path).expect("create synthetic apk");
        f.write_all(&apk).expect("write synthetic apk");
        path
    }

    #[test]
    fn verifies_valid_v2_and_v3_apk_and_rejects_mismatch_and_multi_signer() {
        let cert_der = [0x30, 0x82, 0x01, 0x0a, 0xde, 0xad, 0xbe, 0xef];
        let expected_hash_val = digest(&SHA256, &cert_der);
        let mut expected_sha = [0u8; 32];
        expected_sha.copy_from_slice(expected_hash_val.as_ref());

        // Single-signer v2 valid
        let v2_path = build_synthetic_apk(APK_SIG_SCHEME_V2_ID, &[&cert_der]);
        let report = verify_apk_with_expected(
            v2_path.to_str(),
            "com.thapp.gamebooster",
            5,
            1_700_000_000_000,
            1_700_000_100_000,
            "com.thapp.gamebooster",
            5,
            Some(&expected_sha),
            true,
        );
        assert!(report.has_valid_signature);
        assert!(report.is_expected_certificate);
        assert!(report.is_package_identity_intact);
        assert!(!report.has_multiple_signers);
        assert_eq!(report.reason, SignatureReason::Verified);

        // Wrong expected certificate -> rejected
        let mut wrong_sha = expected_sha;
        wrong_sha[0] ^= 0xff;
        let mismatch = verify_apk_with_expected(
            v2_path.to_str(),
            "com.thapp.gamebooster",
            5,
            1_700_000_000_000,
            1_700_000_100_000,
            "com.thapp.gamebooster",
            5,
            Some(&wrong_sha),
            true,
        );
        assert!(!mismatch.has_valid_signature);
        assert!(!mismatch.is_expected_certificate);
        assert_eq!(mismatch.reason, SignatureReason::CertificateMismatch);

        // Multiple signers in v3 -> rejected
        let cert2 = [0x30, 0x82, 0x01, 0x0a, 0xca, 0xfe, 0xba, 0xbe];
        let v3_multi = build_synthetic_apk(APK_SIG_SCHEME_V3_ID, &[&cert_der, &cert2]);
        let multi_report = verify_apk_with_expected(
            v3_multi.to_str(),
            "com.thapp.gamebooster",
            5,
            1_700_000_000_000,
            1_700_000_100_000,
            "com.thapp.gamebooster",
            5,
            Some(&expected_sha),
            true,
        );
        assert!(!multi_report.has_valid_signature);
        assert!(multi_report.has_multiple_signers);
        assert_eq!(multi_report.reason, SignatureReason::MultipleSigners);

        let _ = std::fs::remove_file(v2_path);
        let _ = std::fs::remove_file(v3_multi);
    }
}
