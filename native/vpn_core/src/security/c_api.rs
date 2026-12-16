use crate::security::apk_signature::verify_current_apk;
use crate::security::build_secrets;
use crate::security::receipt::{generate_nonce_b64url, sha256_b64url};
use crate::security::vault::VAULT_KEK_LEN;
use crate::security::vip_engine::{global_vip, ActiveVipRecord};
use std::path::PathBuf;

pub const SEC_ERR_OK: i32 = 0;
pub const SEC_ERR_INVALID_INPUT: i32 = -1;

pub const VIP_SNAPSHOT_I64_COUNT: usize = 10;
pub const VIP_STATE_I64_COUNT: usize = 9;
pub const VIP_GRANT_I64_COUNT: usize = 6;

const MAX_PATH_BYTES: usize = 4_096;
const MAX_PKG_BYTES: usize = 256;
const MAX_SPKI_B64_BYTES: usize = 4_096;
const MAX_SUB_BYTES: usize = 256;
const MAX_NONCE_BYTES: usize = 256;
const MAX_PAYLOAD_B64_BYTES: usize = 16_384;
const MAX_SIGNATURE_B64_BYTES: usize = 4_096;
const MAX_HASH_INPUT_BYTES: usize = 65_536;

/// Verifies the running APK signature (APK Signing Block v2/v3) and package identity natively in Rust.
#[no_mangle]
pub unsafe extern "C" fn gb_sec_verify_apk_signature(
    apk_path_ptr: *const u8,
    apk_path_len: usize,
    reported_pkg_ptr: *const u8,
    reported_pkg_len: usize,
    installed_version_code: i64,
    first_install_ms: i64,
    last_update_ms: i64,
    out_flags: *mut u32,
    out_reason_code: *mut i32,
    out_sha_buf: *mut u8,
    sha_cap: usize,
    out_sha_len: *mut usize,
) -> i32 {
    if out_flags.is_null() || out_reason_code.is_null() || out_sha_len.is_null() {
        return SEC_ERR_INVALID_INPUT;
    }
    if reported_pkg_ptr.is_null() || reported_pkg_len == 0 || reported_pkg_len > MAX_PKG_BYTES {
        return SEC_ERR_INVALID_INPUT;
    }

    let apk_hint: Option<&str> = if apk_path_ptr.is_null() || apk_path_len == 0 {
        None
    } else {
        if apk_path_len > MAX_PATH_BYTES {
            return SEC_ERR_INVALID_INPUT;
        }
        // SAFETY: Caller guarantees `apk_path_ptr` is readable for `apk_path_len` bytes.
        let raw = unsafe { std::slice::from_raw_parts(apk_path_ptr, apk_path_len) };
        match std::str::from_utf8(raw) {
            Ok(s) => Some(s),
            Err(_) => return SEC_ERR_INVALID_INPUT,
        }
    };

    // SAFETY: Caller guarantees `reported_pkg_ptr` is readable for `reported_pkg_len` bytes.
    let pkg_raw = unsafe { std::slice::from_raw_parts(reported_pkg_ptr, reported_pkg_len) };
    let Ok(reported_pkg) = std::str::from_utf8(pkg_raw) else {
        return SEC_ERR_INVALID_INPUT;
    };

    let report = verify_current_apk(
        apk_hint,
        reported_pkg,
        installed_version_code,
        first_install_ms,
        last_update_ms,
    );

    let sha_copy_len = match report.sha256_colon_hex.as_deref() {
        Some(hex) if !out_sha_buf.is_null() && sha_cap > 0 => {
            let bytes = hex.as_bytes();
            let len = bytes.len().min(sha_cap);
            // SAFETY: `out_sha_buf` is writable for `sha_cap >= len` bytes.
            unsafe {
                std::ptr::copy_nonoverlapping(bytes.as_ptr(), out_sha_buf, len);
            }
            len
        }
        _ => 0,
    };

    // SAFETY: Output pointers were validated non-null above.
    unsafe {
        *out_flags = report.flags_bitmask();
        *out_reason_code = report.reason.as_i32();
        *out_sha_len = sha_copy_len;
    }
    SEC_ERR_OK
}

#[no_mangle]
pub extern "C" fn gb_sec_is_release_build() -> bool {
    build_secrets::is_release_build()
}

#[no_mangle]
pub extern "C" fn gb_sec_has_embedded_receipt_key() -> bool {
    build_secrets::has_embedded_receipt_key()
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_init(
    vault_dir_ptr: *const u8,
    vault_dir_len: usize,
    kek_ptr: *const u8,
    kek_len: usize,
    debug_spki_ptr: *const u8,
    debug_spki_len: usize,
) -> i32 {
    if vault_dir_ptr.is_null()
        || vault_dir_len == 0
        || vault_dir_len > MAX_PATH_BYTES
        || kek_ptr.is_null()
        || kek_len != VAULT_KEK_LEN
    {
        return SEC_ERR_INVALID_INPUT;
    }

    // SAFETY: `vault_dir_ptr` is readable for `vault_dir_len` bytes.
    let dir_bytes = unsafe { std::slice::from_raw_parts(vault_dir_ptr, vault_dir_len) };
    let Ok(dir_str) = std::str::from_utf8(dir_bytes) else {
        return SEC_ERR_INVALID_INPUT;
    };

    let mut kek = [0u8; VAULT_KEK_LEN];
    // SAFETY: `kek_ptr` is readable for `VAULT_KEK_LEN` bytes.
    unsafe {
        std::ptr::copy_nonoverlapping(kek_ptr, kek.as_mut_ptr(), VAULT_KEK_LEN);
    }

    let debug_spki: Option<&str> = if debug_spki_ptr.is_null() || debug_spki_len == 0 {
        None
    } else {
        if debug_spki_len > MAX_SPKI_B64_BYTES {
            return SEC_ERR_INVALID_INPUT;
        }
        // SAFETY: `debug_spki_ptr` is readable for `debug_spki_len` bytes.
        let raw = unsafe { std::slice::from_raw_parts(debug_spki_ptr, debug_spki_len) };
        match std::str::from_utf8(raw) {
            Ok(s) => Some(s),
            Err(_) => return SEC_ERR_INVALID_INPUT,
        }
    };

    match global_vip().initialize(PathBuf::from(dir_str), kek, debug_spki) {
        Ok(()) => SEC_ERR_OK,
        Err(err) => err.code(),
    }
}

unsafe fn write_active_record_outputs(
    record: &ActiveVipRecord,
    out_i64: *mut i64,
    out_pending_buf: *mut u8,
    pending_cap: usize,
    out_pending_len: *mut usize,
    out_intent_buf: *mut u8,
    intent_cap: usize,
    out_intent_len: *mut usize,
) {
    // SAFETY: Caller verified `out_i64` has capacity >= VIP_SNAPSHOT_I64_COUNT.
    let fields = unsafe { std::slice::from_raw_parts_mut(out_i64, VIP_SNAPSHOT_I64_COUNT) };
    fields[0] = record.receipt.issued_at_ms;
    fields[1] = record.receipt.expires_at_ms;
    fields[2] = i64::from(record.receipt.total_ads);
    fields[3] = i64::from(record.receipt.ads_today);
    fields[4] = record.receipt.day;
    fields[5] = record.receipt.last_grant_ms;
    fields[6] = record.receipt.pending_until_ms;
    fields[7] = i64::from(record.receipt.app_verified);
    fields[8] = i64::from(record.receipt.device_ok);
    fields[9] = record.anchor_boottime_ms;

    let pending_len = match record.receipt.pending_intent_id.as_deref() {
        Some(p) if !out_pending_buf.is_null() && pending_cap > 0 => {
            let bytes = p.as_bytes();
            let len = bytes.len().min(pending_cap);
            // SAFETY: `out_pending_buf` has at least `pending_cap >= len` writable bytes.
            unsafe {
                std::ptr::copy_nonoverlapping(bytes.as_ptr(), out_pending_buf, len);
            }
            len
        }
        _ => 0,
    };
    let intent_bytes = record.receipt.intent_state.as_bytes();
    let intent_len = if !out_intent_buf.is_null() && intent_cap > 0 {
        let len = intent_bytes.len().min(intent_cap);
        // SAFETY: `out_intent_buf` has at least `intent_cap >= len` writable bytes.
        unsafe {
            std::ptr::copy_nonoverlapping(intent_bytes.as_ptr(), out_intent_buf, len);
        }
        len
    } else {
        0
    };

    // SAFETY: Caller validated `out_pending_len` and `out_intent_len` are non-null.
    unsafe {
        *out_pending_len = pending_len;
        *out_intent_len = intent_len;
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_restore_cached(
    expected_sub_ptr: *const u8,
    expected_sub_len: usize,
    out_found: *mut bool,
    out_i64: *mut i64,
    out_i64_cap: usize,
    out_pending_buf: *mut u8,
    pending_cap: usize,
    out_pending_len: *mut usize,
    out_intent_buf: *mut u8,
    intent_cap: usize,
    out_intent_len: *mut usize,
) -> i32 {
    if expected_sub_ptr.is_null()
        || expected_sub_len == 0
        || expected_sub_len > MAX_SUB_BYTES
        || out_found.is_null()
        || out_i64.is_null()
        || out_i64_cap < VIP_SNAPSHOT_I64_COUNT
        || out_pending_len.is_null()
        || out_intent_len.is_null()
    {
        return SEC_ERR_INVALID_INPUT;
    }

    // SAFETY: `expected_sub_ptr` is readable for `expected_sub_len` bytes.
    let sub_raw = unsafe { std::slice::from_raw_parts(expected_sub_ptr, expected_sub_len) };
    let Ok(expected_sub) = std::str::from_utf8(sub_raw) else {
        return SEC_ERR_INVALID_INPUT;
    };

    match global_vip().restore_cached(expected_sub) {
        Ok(Some(record)) => {
            // SAFETY: Output pointers validated above.
            unsafe {
                *out_found = true;
                write_active_record_outputs(
                    &record,
                    out_i64,
                    out_pending_buf,
                    pending_cap,
                    out_pending_len,
                    out_intent_buf,
                    intent_cap,
                    out_intent_len,
                );
            }
            SEC_ERR_OK
        }
        Ok(None) => {
            // SAFETY: Output pointers validated above.
            unsafe {
                *out_found = false;
                *out_pending_len = 0;
                *out_intent_len = 0;
            }
            SEC_ERR_OK
        }
        Err(err) => {
            // SAFETY: Output pointers validated above.
            unsafe {
                *out_found = false;
                *out_pending_len = 0;
                *out_intent_len = 0;
            }
            err.code()
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_ingest_receipt(
    payload_b64_ptr: *const u8,
    payload_b64_len: usize,
    sig_b64_ptr: *const u8,
    sig_b64_len: usize,
    expected_sub_ptr: *const u8,
    expected_sub_len: usize,
    expected_nonce_ptr: *const u8,
    expected_nonce_len: usize,
    started_boottime_ms: i64,
    out_i64: *mut i64,
    out_i64_cap: usize,
    out_pending_buf: *mut u8,
    pending_cap: usize,
    out_pending_len: *mut usize,
    out_intent_buf: *mut u8,
    intent_cap: usize,
    out_intent_len: *mut usize,
) -> i32 {
    if payload_b64_ptr.is_null()
        || payload_b64_len == 0
        || payload_b64_len > MAX_PAYLOAD_B64_BYTES
        || sig_b64_ptr.is_null()
        || sig_b64_len == 0
        || sig_b64_len > MAX_SIGNATURE_B64_BYTES
        || expected_sub_ptr.is_null()
        || expected_sub_len == 0
        || expected_sub_len > MAX_SUB_BYTES
        || expected_nonce_ptr.is_null()
        || expected_nonce_len == 0
        || expected_nonce_len > MAX_NONCE_BYTES
        || out_i64.is_null()
        || out_i64_cap < VIP_SNAPSHOT_I64_COUNT
        || out_pending_len.is_null()
        || out_intent_len.is_null()
    {
        return SEC_ERR_INVALID_INPUT;
    }

    // SAFETY: All input pointer/length pairs were validated non-null and bounded above.
    let (payload_raw, sig_raw, sub_raw, nonce_raw) = unsafe {
        (
            std::slice::from_raw_parts(payload_b64_ptr, payload_b64_len),
            std::slice::from_raw_parts(sig_b64_ptr, sig_b64_len),
            std::slice::from_raw_parts(expected_sub_ptr, expected_sub_len),
            std::slice::from_raw_parts(expected_nonce_ptr, expected_nonce_len),
        )
    };
    let (Ok(payload), Ok(sig), Ok(sub), Ok(nonce)) = (
        std::str::from_utf8(payload_raw),
        std::str::from_utf8(sig_raw),
        std::str::from_utf8(sub_raw),
        std::str::from_utf8(nonce_raw),
    ) else {
        return SEC_ERR_INVALID_INPUT;
    };

    match global_vip().ingest_signed_receipt(payload, sig, sub, nonce, started_boottime_ms) {
        Ok(record) => {
            // SAFETY: Output pointers validated above.
            unsafe {
                write_active_record_outputs(
                    &record,
                    out_i64,
                    out_pending_buf,
                    pending_cap,
                    out_pending_len,
                    out_intent_buf,
                    intent_cap,
                    out_intent_len,
                );
            }
            SEC_ERR_OK
        }
        Err(err) => {
            // SAFETY: Output pointers validated above.
            unsafe {
                *out_pending_len = 0;
                *out_intent_len = 0;
            }
            err.code()
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_evaluate_state(
    backend_configured: bool,
    out_fields: *mut i64,
    capacity: usize,
) -> i32 {
    if out_fields.is_null() || capacity < VIP_STATE_I64_COUNT {
        return SEC_ERR_INVALID_INPUT;
    }
    let eval = global_vip().evaluate_state(backend_configured);
    // SAFETY: Caller verified `out_fields` has capacity >= VIP_STATE_I64_COUNT.
    let target = unsafe { std::slice::from_raw_parts_mut(out_fields, VIP_STATE_I64_COUNT) };
    target[0] = eval.status_code;
    target[1] = eval.expires_at_ms;
    target[2] = eval.remaining_ms;
    target[3] = i64::from(eval.total_ads);
    target[4] = i64::from(eval.ads_today);
    target[5] = i64::from(eval.max_ads_per_day);
    target[6] = i64::from(eval.cooldown_remaining_secs);
    target[7] = eval.flags;
    target[8] = eval.message_code;
    SEC_ERR_OK
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_evaluate_grant(
    is_game_session_active: bool,
    out_fields: *mut i64,
    capacity: usize,
) -> i32 {
    if out_fields.is_null() || capacity < VIP_GRANT_I64_COUNT {
        return SEC_ERR_INVALID_INPUT;
    }
    let decision = global_vip().evaluate_grant(is_game_session_active);
    // SAFETY: Caller verified `out_fields` has capacity >= VIP_GRANT_I64_COUNT.
    let target = unsafe { std::slice::from_raw_parts_mut(out_fields, VIP_GRANT_I64_COUNT) };
    target[0] = decision.verdict_code;
    target[1] = decision.primary_value_ms;
    target[2] = decision.added_ms;
    target[3] = i64::from(decision.updated_ads_today);
    target[4] = decision.current_day_index;
    target[5] = i64::from(decision.max_ads_per_day);
    SEC_ERR_OK
}

#[no_mangle]
pub extern "C" fn gb_vip_is_unlocked() -> bool {
    global_vip().is_vip_unlocked_now()
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_sha256_b64url(
    input_ptr: *const u8,
    input_len: usize,
    out_buf: *mut u8,
    out_cap: usize,
    out_len: *mut usize,
) -> i32 {
    if out_buf.is_null() || out_len.is_null() || input_len > MAX_HASH_INPUT_BYTES {
        return SEC_ERR_INVALID_INPUT;
    }
    let input = if input_len == 0 || input_ptr.is_null() {
        &[]
    } else {
        // SAFETY: `input_ptr` is readable for `input_len` bytes.
        unsafe { std::slice::from_raw_parts(input_ptr, input_len) }
    };
    let encoded = sha256_b64url(input);
    let bytes = encoded.as_bytes();
    if bytes.len() > out_cap {
        return SEC_ERR_INVALID_INPUT;
    }
    // SAFETY: `out_buf` has `out_cap >= bytes.len()` writable bytes.
    unsafe {
        std::ptr::copy_nonoverlapping(bytes.as_ptr(), out_buf, bytes.len());
        *out_len = bytes.len();
    }
    SEC_ERR_OK
}

#[no_mangle]
pub unsafe extern "C" fn gb_vip_generate_nonce_b64url(
    out_buf: *mut u8,
    out_cap: usize,
    out_len: *mut usize,
) -> i32 {
    if out_buf.is_null() || out_len.is_null() {
        return SEC_ERR_INVALID_INPUT;
    }
    let Ok(nonce) = generate_nonce_b64url() else {
        return -11;
    };
    let bytes = nonce.as_bytes();
    if bytes.len() > out_cap {
        return SEC_ERR_INVALID_INPUT;
    }
    // SAFETY: `out_buf` has `out_cap >= bytes.len()` writable bytes.
    unsafe {
        std::ptr::copy_nonoverlapping(bytes.as_ptr(), out_buf, bytes.len());
        *out_len = bytes.len();
    }
    SEC_ERR_OK
}
