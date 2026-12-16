use crate::time::clock::{boottime_millis, global_clock, kernel_boot_id, wall_clock_millis};
use crate::time::ntp::{synchronize_global_clock, DEFAULT_TIMEOUT_MS};

pub const TIME_READ_FIELD_COUNT: usize = 5;
pub const TIME_SYNC_FIELD_COUNT: usize = 4;

pub const TIME_ERR_OK: i32 = 0;
pub const TIME_ERR_INVALID_INPUT: i32 = -1;

#[no_mangle]
pub extern "C" fn gb_time_boottime_ms() -> i64 {
    boottime_millis()
}

#[no_mangle]
pub extern "C" fn gb_time_wall_ms() -> i64 {
    wall_clock_millis()
}

/// Writes 5 `i64` fields into `out_fields`:
/// `[time_ms, boottime_ms, source_code, system_clock_drift_ms, flags_bitmask]`.
#[no_mangle]
pub unsafe extern "C" fn gb_time_read_now(out_fields: *mut i64, capacity: usize) -> i32 {
    if out_fields.is_null() || capacity < TIME_READ_FIELD_COUNT {
        return TIME_ERR_INVALID_INPUT;
    }
    let reading = global_clock().read_now();
    // SAFETY: Caller guarantees `out_fields` points to at least `TIME_READ_FIELD_COUNT` writable `i64`s.
    let target = unsafe { std::slice::from_raw_parts_mut(out_fields, TIME_READ_FIELD_COUNT) };
    target[0] = reading.time_ms;
    target[1] = reading.boottime_ms;
    target[2] = i64::from(reading.source.as_u8());
    target[3] = reading.system_clock_drift_ms;
    target[4] = reading.flags_bitmask();
    TIME_ERR_OK
}

/// Synchronizes global trusted clock via SNTP with multi-server consensus.
/// Writes 4 `i64` fields into `out_fields`:
/// `[network_time_ms, boottime_ms, round_trip_ms, consensus_count]`.
#[no_mangle]
pub unsafe extern "C" fn gb_time_sync_ntp(
    servers_ptr: *const u8,
    servers_len: usize,
    timeout_ms: i32,
    out_fields: *mut i64,
    fields_cap: usize,
    out_host: *mut u8,
    host_cap: usize,
    out_host_len: *mut usize,
) -> i32 {
    if out_fields.is_null() || fields_cap < TIME_SYNC_FIELD_COUNT || out_host_len.is_null() {
        return TIME_ERR_INVALID_INPUT;
    }

    let owned_servers: Vec<String> = if servers_ptr.is_null() || servers_len == 0 {
        Vec::new()
    } else {
        if servers_len > 2_048 {
            return TIME_ERR_INVALID_INPUT;
        }
        // SAFETY: Caller guarantees `servers_ptr` is readable for `servers_len` bytes.
        let raw = unsafe { std::slice::from_raw_parts(servers_ptr, servers_len) };
        let Ok(text) = std::str::from_utf8(raw) else {
            return TIME_ERR_INVALID_INPUT;
        };
        text.lines()
            .map(str::trim)
            .filter(|line| !line.is_empty())
            .map(ToOwned::to_owned)
            .collect()
    };

    let server_refs: Vec<&str> = owned_servers.iter().map(String::as_str).collect();
    let override_opt = if server_refs.is_empty() {
        None
    } else {
        Some(server_refs.as_slice())
    };
    let safe_timeout = if timeout_ms > 0 {
        timeout_ms as u64
    } else {
        DEFAULT_TIMEOUT_MS
    };

    let sample = match synchronize_global_clock(override_opt, safe_timeout) {
        Ok(s) => s,
        Err(err) => {
            // SAFETY: `out_host_len` was checked non-null above.
            unsafe { *out_host_len = 0 };
            return err.code();
        }
    };

    // SAFETY: `out_fields` has at least `TIME_SYNC_FIELD_COUNT` writable `i64` elements.
    let target = unsafe { std::slice::from_raw_parts_mut(out_fields, TIME_SYNC_FIELD_COUNT) };
    target[0] = sample.network_time_ms;
    target[1] = sample.boottime_ms;
    target[2] = sample.round_trip_ms;
    target[3] = i64::from(sample.consensus_count);

    let host_bytes = sample.server_host.as_bytes();
    let copy_len = if out_host.is_null() || host_cap == 0 {
        0
    } else {
        let len = host_bytes.len().min(host_cap);
        // SAFETY: `out_host` is writable for `host_cap >= len` bytes and non-overlapping with `host_bytes`.
        unsafe {
            std::ptr::copy_nonoverlapping(host_bytes.as_ptr(), out_host, len);
        }
        len
    };
    // SAFETY: `out_host_len` was checked non-null above.
    unsafe { *out_host_len = copy_len };
    TIME_ERR_OK
}

#[no_mangle]
pub extern "C" fn gb_time_is_synchronized() -> bool {
    global_clock().is_synchronized()
}

#[no_mangle]
pub extern "C" fn gb_time_is_ntp_synchronized() -> bool {
    global_clock().is_ntp_synchronized()
}

#[no_mangle]
pub unsafe extern "C" fn gb_time_boot_id(
    out_buf: *mut u8,
    capacity: usize,
    out_len: *mut usize,
) -> i32 {
    if out_buf.is_null() || out_len.is_null() {
        return TIME_ERR_INVALID_INPUT;
    }
    let boot_id = kernel_boot_id().as_bytes();
    let copy_len = boot_id.len().min(capacity);
    // SAFETY: `out_buf` is valid for `capacity >= copy_len` bytes.
    unsafe {
        std::ptr::copy_nonoverlapping(boot_id.as_ptr(), out_buf, copy_len);
        *out_len = copy_len;
    }
    TIME_ERR_OK
}
