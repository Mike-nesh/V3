use crate::persistence::guard_registry::{
    clear_all_tickets, drain_expired_tickets, list_tickets, register_ticket, take_ticket,
    GuardTicket,
};
use crate::persistence::journal_codec::{
    decode_owner, ExtendedRecoveryEntry, TuningJournalEntry, NO_OWNER_ACTION,
};
use crate::persistence::journal_store::{
    has_pending_recovery, load_journal, record_extended_entries, remove_extended_entry,
    replace_tuning_entries, set_session_metadata, TransactionState,
};
use crate::persistence::profile_codec::{
    GameMode, GameProfileRecord, PersistenceError, ProfileSnapshotRecord, ThermalMode,
    MAX_TARGET_FPS, MIN_TARGET_FPS,
};
use crate::persistence::profile_store::{
    decode_profile_base64, encode_profile_base64, get_profile, load_snapshot,
    quarantine_corrupt_store, remove_profile, upsert_profile,
};
use crate::persistence::transaction::{
    begin_apply_transaction, begin_rollback_plan, commit_apply_transaction,
    complete_rollback_transaction, RollbackStep,
};
use std::ffi::c_void;
use std::path::Path;

pub const GB_PERSIST_OK: i32 = 0;
pub const GB_PERSIST_ERR_INVALID_INPUT: i32 = -1;
pub const GB_PERSIST_ERR_INVALID_PACKAGE: i32 = -2;
pub const GB_PERSIST_ERR_INVALID_DISPLAY_NAME: i32 = -3;
pub const GB_PERSIST_ERR_INVALID_TARGET_FPS: i32 = -4;
pub const GB_PERSIST_ERR_INVALID_REFRESH_RATE: i32 = -5;
pub const GB_PERSIST_ERR_CORRUPT: i32 = -6;
pub const GB_PERSIST_ERR_IO: i32 = -7;
pub const GB_PERSIST_ERR_NOT_FOUND: i32 = -8;
pub const GB_PERSIST_ERR_LIMIT_EXCEEDED: i32 = -9;
pub const GB_PERSIST_ERR_DUPLICATE_KEY: i32 = -10;

#[repr(C)]
pub struct GbStrSlice {
    pub ptr: *const u8,
    pub len: usize,
}

#[repr(C)]
pub struct GbProfileInput {
    pub package_ptr: *const u8,
    pub package_len: usize,
    pub display_name_ptr: *const u8,
    pub display_name_len: usize,
    pub has_target_fps: bool,
    pub target_fps: i32,
    pub has_refresh_rate: bool,
    pub refresh_rate_hz: f32,
    pub has_resolution: bool,
    pub resolution_ptr: *const u8,
    pub resolution_len: usize,
    pub thermal_mode: u8,
    pub has_dns: bool,
    pub dns_ptr: *const u8,
    pub dns_len: usize,
    pub dnd_enabled: bool,
    pub game_mode: u8,
}

#[repr(C)]
pub struct GbTuningEntryInput {
    pub key_ptr: *const u8,
    pub key_len: usize,
    pub before_ptr: *const u8,
    pub before_len: usize,
    pub requested_ptr: *const u8,
    pub requested_len: usize,
    pub boot: i32,
    pub owner_action_number: i32,
}

#[repr(C)]
pub struct GbExtendedEntryInput {
    pub key_ptr: *const u8,
    pub key_len: usize,
    pub kind_ptr: *const u8,
    pub kind_len: usize,
    pub previous_value_ptr: *const u8,
    pub previous_value_len: usize,
    pub extra_ptr: *const u8,
    pub extra_len: usize,
    pub owner_action_number: i32,
}

#[repr(C)]
pub struct GbGuardTicketInput {
    pub ticket_id_ptr: *const u8,
    pub ticket_id_len: usize,
    pub action_id_ptr: *const u8,
    pub action_id_len: usize,
    pub action_label_ptr: *const u8,
    pub action_label_len: usize,
    pub started_mono_ms: i64,
    pub deadline_mono_ms: i64,
    pub started_wall_ms: i64,
    pub boot_count: i32,
}

pub type GbProfileVisitor = unsafe extern "C" fn(
    ctx: *mut c_void,
    package_ptr: *const u8,
    package_len: usize,
    display_name_ptr: *const u8,
    display_name_len: usize,
    has_target_fps: bool,
    target_fps: u16,
    has_refresh_rate: bool,
    refresh_rate_hz: f32,
    has_resolution: bool,
    resolution_ptr: *const u8,
    resolution_len: usize,
    thermal_mode: u8,
    has_dns: bool,
    dns_ptr: *const u8,
    dns_len: usize,
    dnd_enabled: bool,
    game_mode: u8,
) -> bool;

pub type GbStringVisitor =
    unsafe extern "C" fn(ctx: *mut c_void, data_ptr: *const u8, data_len: usize) -> bool;

pub type GbTuningEntryVisitor = unsafe extern "C" fn(
    ctx: *mut c_void,
    key_ptr: *const u8,
    key_len: usize,
    before_ptr: *const u8,
    before_len: usize,
    requested_ptr: *const u8,
    requested_len: usize,
    boot: i32,
    owner_action_number: i32,
) -> bool;

pub type GbExtendedEntryVisitor = unsafe extern "C" fn(
    ctx: *mut c_void,
    key_ptr: *const u8,
    key_len: usize,
    kind_ptr: *const u8,
    kind_len: usize,
    previous_value_ptr: *const u8,
    previous_value_len: usize,
    extra_ptr: *const u8,
    extra_len: usize,
    owner_action_number: i32,
) -> bool;

pub type GbRollbackStepVisitor = unsafe extern "C" fn(
    ctx: *mut c_void,
    step_kind: u8,
    key_ptr: *const u8,
    key_len: usize,
    before_ptr: *const u8,
    before_len: usize,
    requested_ptr: *const u8,
    requested_len: usize,
    boot: i32,
    owner_action_number: i32,
) -> bool;

pub type GbGuardTicketVisitor = unsafe extern "C" fn(
    ctx: *mut c_void,
    ticket_id_ptr: *const u8,
    ticket_id_len: usize,
    action_id_ptr: *const u8,
    action_id_len: usize,
    action_label_ptr: *const u8,
    action_label_len: usize,
    started_mono_ms: i64,
    deadline_mono_ms: i64,
    started_wall_ms: i64,
    boot_count: i32,
) -> bool;

pub(crate) fn map_error(err: PersistenceError) -> i32 {
    match err {
        PersistenceError::InvalidPackageName => GB_PERSIST_ERR_INVALID_PACKAGE,
        PersistenceError::InvalidDisplayName => GB_PERSIST_ERR_INVALID_DISPLAY_NAME,
        PersistenceError::InvalidTargetFps => GB_PERSIST_ERR_INVALID_TARGET_FPS,
        PersistenceError::InvalidRefreshRate => GB_PERSIST_ERR_INVALID_REFRESH_RATE,
        PersistenceError::InvalidField => GB_PERSIST_ERR_INVALID_INPUT,
        PersistenceError::DuplicateKey => GB_PERSIST_ERR_DUPLICATE_KEY,
        PersistenceError::LimitExceeded => GB_PERSIST_ERR_LIMIT_EXCEEDED,
        PersistenceError::Io => GB_PERSIST_ERR_IO,
        PersistenceError::NotFound => GB_PERSIST_ERR_NOT_FOUND,
        PersistenceError::InvalidMagicOrVersion
        | PersistenceError::ChecksumMismatch
        | PersistenceError::Truncated
        | PersistenceError::TrailingBytes
        | PersistenceError::InvalidUtf8
        | PersistenceError::InvalidBase64 => GB_PERSIST_ERR_CORRUPT,
    }
}

unsafe fn str_from_raw<'a>(ptr: *const u8, len: usize) -> Result<&'a str, PersistenceError> {
    if len == 0 {
        return Ok("");
    }
    if ptr.is_null() {
        return Err(PersistenceError::InvalidField);
    }
    // SAFETY: Caller guarantees `ptr` is valid for reading `len` bytes during this FFI call.
    let bytes = unsafe { std::slice::from_raw_parts(ptr, len) };
    std::str::from_utf8(bytes).map_err(|_| PersistenceError::InvalidUtf8)
}

unsafe fn str_list_from_raw<'a>(
    ptr: *const GbStrSlice,
    len: usize,
) -> Result<Vec<&'a str>, PersistenceError> {
    if len == 0 {
        return Ok(Vec::new());
    }
    if ptr.is_null() {
        return Err(PersistenceError::InvalidField);
    }
    // SAFETY: Caller guarantees `ptr` points to `len` valid `GbStrSlice` entries.
    let slices = unsafe { std::slice::from_raw_parts(ptr, len) };
    let mut out = Vec::with_capacity(len);
    for item in slices {
        out.push(unsafe { str_from_raw(item.ptr, item.len)? });
    }
    Ok(out)
}

unsafe fn profile_from_input(
    input: *const GbProfileInput,
) -> Result<GameProfileRecord, PersistenceError> {
    if input.is_null() {
        return Err(PersistenceError::InvalidField);
    }
    // SAFETY: Caller guarantees `input` points to a valid `GbProfileInput`.
    let raw = unsafe { &*input };
    let package_name = unsafe { str_from_raw(raw.package_ptr, raw.package_len)? }.to_string();
    let display_name =
        unsafe { str_from_raw(raw.display_name_ptr, raw.display_name_len)? }.to_string();

    let target_fps = if raw.has_target_fps {
        if raw.target_fps < i32::from(MIN_TARGET_FPS) || raw.target_fps > i32::from(MAX_TARGET_FPS) {
            return Err(PersistenceError::InvalidTargetFps);
        }
        Some(raw.target_fps as u16)
    } else {
        None
    };

    let preferred_refresh_rate_hz = if raw.has_refresh_rate {
        Some(raw.refresh_rate_hz)
    } else {
        None
    };

    let preferred_resolution = if raw.has_resolution {
        Some(unsafe { str_from_raw(raw.resolution_ptr, raw.resolution_len)? }.to_string())
    } else {
        None
    };

    let preferred_dns = if raw.has_dns {
        Some(unsafe { str_from_raw(raw.dns_ptr, raw.dns_len)? }.to_string())
    } else {
        None
    };

    let thermal_mode =
        ThermalMode::from_u8(raw.thermal_mode).ok_or(PersistenceError::InvalidField)?;
    let game_mode = GameMode::from_u8(raw.game_mode).ok_or(PersistenceError::InvalidField)?;

    Ok(GameProfileRecord {
        package_name,
        display_name,
        target_fps,
        preferred_refresh_rate_hz,
        preferred_resolution,
        thermal_mode,
        preferred_dns,
        do_not_disturb_enabled: raw.dnd_enabled,
        game_mode,
    })
}

unsafe fn tuning_entries_from_raw(
    ptr: *const GbTuningEntryInput,
    len: usize,
) -> Result<Vec<TuningJournalEntry>, PersistenceError> {
    if len == 0 {
        return Ok(Vec::new());
    }
    if ptr.is_null() {
        return Err(PersistenceError::InvalidField);
    }
    // SAFETY: Caller guarantees `ptr` points to `len` valid `GbTuningEntryInput` entries.
    let raw = unsafe { std::slice::from_raw_parts(ptr, len) };
    let mut out = Vec::with_capacity(len);
    for item in raw {
        let key = unsafe { str_from_raw(item.key_ptr, item.key_len)? }.to_string();
        let before = unsafe { str_from_raw(item.before_ptr, item.before_len)? }.to_string();
        let requested =
            unsafe { str_from_raw(item.requested_ptr, item.requested_len)? }.to_string();
        let owner_action_number = decode_owner(item.owner_action_number)?;
        out.push(TuningJournalEntry {
            key,
            before,
            requested,
            boot: item.boot,
            owner_action_number,
        });
    }
    Ok(out)
}

unsafe fn extended_entries_from_raw(
    ptr: *const GbExtendedEntryInput,
    len: usize,
) -> Result<Vec<ExtendedRecoveryEntry>, PersistenceError> {
    if len == 0 {
        return Ok(Vec::new());
    }
    if ptr.is_null() {
        return Err(PersistenceError::InvalidField);
    }
    // SAFETY: Caller guarantees `ptr` points to `len` valid `GbExtendedEntryInput` entries.
    let raw = unsafe { std::slice::from_raw_parts(ptr, len) };
    let mut out = Vec::with_capacity(len);
    for item in raw {
        let key = unsafe { str_from_raw(item.key_ptr, item.key_len)? }.to_string();
        let kind = unsafe { str_from_raw(item.kind_ptr, item.kind_len)? }.to_string();
        let previous_value =
            unsafe { str_from_raw(item.previous_value_ptr, item.previous_value_len)? }.to_string();
        let extra = unsafe { str_from_raw(item.extra_ptr, item.extra_len)? }.to_string();
        let owner_action_number = decode_owner(item.owner_action_number)?;
        out.push(ExtendedRecoveryEntry {
            key,
            kind,
            previous_value,
            extra,
            owner_action_number,
        });
    }
    Ok(out)
}

unsafe fn guard_ticket_from_input(
    input: *const GbGuardTicketInput,
) -> Result<GuardTicket, PersistenceError> {
    if input.is_null() {
        return Err(PersistenceError::InvalidField);
    }
    // SAFETY: Caller guarantees `input` points to a valid `GbGuardTicketInput`.
    let raw = unsafe { &*input };
    Ok(GuardTicket {
        ticket_id: unsafe { str_from_raw(raw.ticket_id_ptr, raw.ticket_id_len)? }.to_string(),
        action_id: unsafe { str_from_raw(raw.action_id_ptr, raw.action_id_len)? }.to_string(),
        action_label: unsafe { str_from_raw(raw.action_label_ptr, raw.action_label_len)? }
            .to_string(),
        started_mono_ms: raw.started_mono_ms,
        deadline_mono_ms: raw.deadline_mono_ms,
        started_wall_ms: raw.started_wall_ms,
        boot_count: raw.boot_count,
    })
}

unsafe fn emit_profile(
    profile: &GameProfileRecord,
    ctx: *mut c_void,
    visitor: GbProfileVisitor,
) -> bool {
    let (has_res, res_ptr, res_len) = match profile.preferred_resolution.as_deref() {
        Some(s) => (true, s.as_ptr(), s.len()),
        None => (false, std::ptr::null(), 0),
    };
    let (has_dns, dns_ptr, dns_len) = match profile.preferred_dns.as_deref() {
        Some(s) => (true, s.as_ptr(), s.len()),
        None => (false, std::ptr::null(), 0),
    };
    // SAFETY: Caller supplies a valid visitor callback and context pointer.
    unsafe {
        visitor(
            ctx,
            profile.package_name.as_ptr(),
            profile.package_name.len(),
            profile.display_name.as_ptr(),
            profile.display_name.len(),
            profile.target_fps.is_some(),
            profile.target_fps.unwrap_or(0),
            profile.preferred_refresh_rate_hz.is_some(),
            profile.preferred_refresh_rate_hz.unwrap_or(0.0),
            has_res,
            res_ptr,
            res_len,
            profile.thermal_mode as u8,
            has_dns,
            dns_ptr,
            dns_len,
            profile.do_not_disturb_enabled,
            profile.game_mode as u8,
        )
    }
}

unsafe fn emit_snapshot(
    snapshot: &ProfileSnapshotRecord,
    ctx: *mut c_void,
    selected_visitor: Option<GbStringVisitor>,
    profile_visitor: Option<GbProfileVisitor>,
) -> i32 {
    if let (Some(cb), Some(selected)) = (selected_visitor, snapshot.selected_package.as_deref()) {
        // SAFETY: Caller supplies a valid callback and context pointer.
        if !unsafe { cb(ctx, selected.as_ptr(), selected.len()) } {
            return GB_PERSIST_ERR_IO;
        }
    }
    if let Some(cb) = profile_visitor {
        for profile in &snapshot.profiles {
            // SAFETY: Caller supplies a valid visitor callback and context pointer.
            if !unsafe { emit_profile(profile, ctx, cb) } {
                return GB_PERSIST_ERR_IO;
            }
        }
    }
    GB_PERSIST_OK
}

unsafe fn emit_tuning_entry(
    entry: &TuningJournalEntry,
    ctx: *mut c_void,
    visitor: GbTuningEntryVisitor,
) -> bool {
    // SAFETY: Caller supplies a valid visitor callback and context pointer.
    unsafe {
        visitor(
            ctx,
            entry.key.as_ptr(),
            entry.key.len(),
            entry.before.as_ptr(),
            entry.before.len(),
            entry.requested.as_ptr(),
            entry.requested.len(),
            entry.boot,
            entry.owner_action_number.unwrap_or(NO_OWNER_ACTION),
        )
    }
}

unsafe fn emit_extended_entry(
    entry: &ExtendedRecoveryEntry,
    ctx: *mut c_void,
    visitor: GbExtendedEntryVisitor,
) -> bool {
    // SAFETY: Caller supplies a valid visitor callback and context pointer.
    unsafe {
        visitor(
            ctx,
            entry.key.as_ptr(),
            entry.key.len(),
            entry.kind.as_ptr(),
            entry.kind.len(),
            entry.previous_value.as_ptr(),
            entry.previous_value.len(),
            entry.extra.as_ptr(),
            entry.extra.len(),
            entry.owner_action_number.unwrap_or(NO_OWNER_ACTION),
        )
    }
}

unsafe fn emit_rollback_step(
    step: &RollbackStep,
    ctx: *mut c_void,
    visitor: GbRollbackStepVisitor,
) -> bool {
    // SAFETY: Caller supplies a valid visitor callback and context pointer.
    unsafe {
        visitor(
            ctx,
            step.kind as u8,
            step.entry.key.as_ptr(),
            step.entry.key.len(),
            step.entry.before.as_ptr(),
            step.entry.before.len(),
            step.entry.requested.as_ptr(),
            step.entry.requested.len(),
            step.entry.boot,
            step.entry.owner_action_number.unwrap_or(NO_OWNER_ACTION),
        )
    }
}

unsafe fn emit_guard_ticket(
    ticket: &GuardTicket,
    ctx: *mut c_void,
    visitor: GbGuardTicketVisitor,
) -> bool {
    // SAFETY: Caller supplies a valid visitor callback and context pointer.
    unsafe {
        visitor(
            ctx,
            ticket.ticket_id.as_ptr(),
            ticket.ticket_id.len(),
            ticket.action_id.as_ptr(),
            ticket.action_id.len(),
            ticket.action_label.as_ptr(),
            ticket.action_label.len(),
            ticket.started_mono_ms,
            ticket.deadline_mono_ms,
            ticket.started_wall_ms,
            ticket.boot_count,
        )
    }
}

// ---------- Profile Store C-ABI ----------

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_load_snapshot(
    path_ptr: *const u8,
    path_len: usize,
    ctx: *mut c_void,
    selected_visitor: Option<GbStringVisitor>,
    profile_visitor: Option<GbProfileVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match load_snapshot(Path::new(path_str)) {
        Ok(snapshot) => unsafe { emit_snapshot(&snapshot, ctx, selected_visitor, profile_visitor) },
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_get(
    path_ptr: *const u8,
    path_len: usize,
    pkg_ptr: *const u8,
    pkg_len: usize,
    ctx: *mut c_void,
    profile_visitor: Option<GbProfileVisitor>,
    out_found: *mut bool,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let Ok(pkg_str) = (unsafe { str_from_raw(pkg_ptr, pkg_len) }) else {
        return GB_PERSIST_ERR_INVALID_PACKAGE;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match get_profile(Path::new(path_str), pkg_str) {
        Ok(Some(profile)) => {
            if !out_found.is_null() {
                // SAFETY: Caller guarantees `out_found` is writable when non-null.
                unsafe { *out_found = true };
            }
            if let Some(cb) = profile_visitor {
                if !unsafe { emit_profile(&profile, ctx, cb) } {
                    return GB_PERSIST_ERR_IO;
                }
            }
            GB_PERSIST_OK
        }
        Ok(None) => {
            if !out_found.is_null() {
                // SAFETY: Caller guarantees `out_found` is writable when non-null.
                unsafe { *out_found = false };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_upsert(
    path_ptr: *const u8,
    path_len: usize,
    input: *const GbProfileInput,
    select: bool,
    ctx: *mut c_void,
    selected_visitor: Option<GbStringVisitor>,
    profile_visitor: Option<GbProfileVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let profile = match unsafe { profile_from_input(input) } {
        Ok(p) => p,
        Err(err) => return map_error(err),
    };
    match upsert_profile(Path::new(path_str), profile, select) {
        Ok(snapshot) => unsafe { emit_snapshot(&snapshot, ctx, selected_visitor, profile_visitor) },
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_remove(
    path_ptr: *const u8,
    path_len: usize,
    pkg_ptr: *const u8,
    pkg_len: usize,
    out_removed: *mut bool,
    ctx: *mut c_void,
    selected_visitor: Option<GbStringVisitor>,
    profile_visitor: Option<GbProfileVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let Ok(pkg_str) = (unsafe { str_from_raw(pkg_ptr, pkg_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() || pkg_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match remove_profile(Path::new(path_str), pkg_str) {
        Ok((removed, snapshot)) => {
            if !out_removed.is_null() {
                // SAFETY: Caller guarantees `out_removed` is writable when non-null.
                unsafe { *out_removed = removed };
            }
            unsafe { emit_snapshot(&snapshot, ctx, selected_visitor, profile_visitor) }
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_quarantine(
    path_ptr: *const u8,
    path_len: usize,
    timestamp_ms: u64,
    ctx: *mut c_void,
    archived_name_visitor: Option<GbStringVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match quarantine_corrupt_store(Path::new(path_str), timestamp_ms) {
        Ok(archived) => {
            if let Some(cb) = archived_name_visitor {
                // SAFETY: Caller supplies a valid callback and context pointer.
                if !unsafe { cb(ctx, archived.as_ptr(), archived.len()) } {
                    return GB_PERSIST_ERR_IO;
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_encode_base64(
    input: *const GbProfileInput,
    ctx: *mut c_void,
    out_visitor: Option<GbStringVisitor>,
) -> i32 {
    let Some(cb) = out_visitor else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let profile = match unsafe { profile_from_input(input) } {
        Ok(p) => p,
        Err(err) => return map_error(err),
    };
    match encode_profile_base64(&profile) {
        Ok(encoded) => {
            // SAFETY: Caller supplies a valid callback and context pointer.
            if unsafe { cb(ctx, encoded.as_ptr(), encoded.len()) } {
                GB_PERSIST_OK
            } else {
                GB_PERSIST_ERR_IO
            }
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_profile_decode_base64(
    encoded_ptr: *const u8,
    encoded_len: usize,
    ctx: *mut c_void,
    profile_visitor: Option<GbProfileVisitor>,
) -> i32 {
    let Some(cb) = profile_visitor else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let Ok(encoded_str) = (unsafe { str_from_raw(encoded_ptr, encoded_len) }) else {
        return GB_PERSIST_ERR_CORRUPT;
    };
    match decode_profile_base64(encoded_str) {
        Ok(profile) => {
            // SAFETY: Caller supplies a valid visitor callback and context pointer.
            if unsafe { emit_profile(&profile, ctx, cb) } {
                GB_PERSIST_OK
            } else {
                GB_PERSIST_ERR_IO
            }
        }
        Err(err) => map_error(err),
    }
}

// ---------- Unified Recovery Journal & Transaction State Machine C-ABI ----------

#[no_mangle]
pub unsafe extern "C" fn gb_persist_journal_load(
    path_ptr: *const u8,
    path_len: usize,
    out_generation: *mut u64,
    out_tx_state: *mut u8,
    ctx: *mut c_void,
    pkg_visitor: Option<GbStringVisitor>,
    channel_visitor: Option<GbStringVisitor>,
    tuning_visitor: Option<GbTuningEntryVisitor>,
    extended_visitor: Option<GbExtendedEntryVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match load_journal(Path::new(path_str)) {
        Ok(journal) => {
            if !out_generation.is_null() {
                // SAFETY: Caller guarantees `out_generation` is writable when non-null.
                unsafe { *out_generation = journal.generation };
            }
            if !out_tx_state.is_null() {
                // SAFETY: Caller guarantees `out_tx_state` is writable when non-null.
                unsafe { *out_tx_state = journal.tx_state as u8 };
            }
            if let (Some(cb), Some(pkg)) = (pkg_visitor, journal.session_package.as_deref()) {
                // SAFETY: Caller supplies a valid callback and context pointer.
                if !unsafe { cb(ctx, pkg.as_ptr(), pkg.len()) } {
                    return GB_PERSIST_ERR_IO;
                }
            }
            if let (Some(cb), Some(ch)) = (channel_visitor, journal.session_channel.as_deref()) {
                // SAFETY: Caller supplies a valid callback and context pointer.
                if !unsafe { cb(ctx, ch.as_ptr(), ch.len()) } {
                    return GB_PERSIST_ERR_IO;
                }
            }
            if let Some(cb) = tuning_visitor {
                for entry in &journal.tuning_entries {
                    if !unsafe { emit_tuning_entry(entry, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            if let Some(cb) = extended_visitor {
                for entry in &journal.extended_entries {
                    if !unsafe { emit_extended_entry(entry, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_journal_has_pending(
    path_ptr: *const u8,
    path_len: usize,
    out_pending: *mut bool,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match has_pending_recovery(Path::new(path_str)) {
        Ok(pending) => {
            if !out_pending.is_null() {
                // SAFETY: Caller guarantees `out_pending` is writable when non-null.
                unsafe { *out_pending = pending };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_journal_set_session_meta(
    path_ptr: *const u8,
    path_len: usize,
    has_pkg: bool,
    pkg_ptr: *const u8,
    pkg_len: usize,
    has_channel: bool,
    channel_ptr: *const u8,
    channel_len: usize,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let pkg = if has_pkg {
        match unsafe { str_from_raw(pkg_ptr, pkg_len) } {
            Ok(s) => Some(s),
            Err(err) => return map_error(err),
        }
    } else {
        None
    };
    let channel = if has_channel {
        match unsafe { str_from_raw(channel_ptr, channel_len) } {
            Ok(s) => Some(s),
            Err(err) => return map_error(err),
        }
    } else {
        None
    };
    match set_session_metadata(Path::new(path_str), pkg, channel) {
        Ok(()) => GB_PERSIST_OK,
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_journal_replace_tuning(
    path_ptr: *const u8,
    path_len: usize,
    entries_ptr: *const GbTuningEntryInput,
    entries_len: usize,
    tx_state: u8,
    out_generation: *mut u64,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let Some(state) = TransactionState::from_u8(tx_state) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let entries = match unsafe { tuning_entries_from_raw(entries_ptr, entries_len) } {
        Ok(e) => e,
        Err(err) => return map_error(err),
    };
    match replace_tuning_entries(Path::new(path_str), entries, state) {
        Ok(gen_val) => {
            if !out_generation.is_null() {
                // SAFETY: Caller guarantees `out_generation` is writable when non-null.
                unsafe { *out_generation = gen_val };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_journal_record_extended(
    path_ptr: *const u8,
    path_len: usize,
    entries_ptr: *const GbExtendedEntryInput,
    entries_len: usize,
    out_recorded: *mut bool,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let entries = match unsafe { extended_entries_from_raw(entries_ptr, entries_len) } {
        Ok(e) => e,
        Err(err) => return map_error(err),
    };
    match record_extended_entries(Path::new(path_str), &entries) {
        Ok(recorded) => {
            if !out_recorded.is_null() {
                // SAFETY: Caller guarantees `out_recorded` is writable when non-null.
                unsafe { *out_recorded = recorded };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_journal_remove_extended(
    path_ptr: *const u8,
    path_len: usize,
    key_ptr: *const u8,
    key_len: usize,
    out_removed: *mut bool,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let Ok(key_str) = (unsafe { str_from_raw(key_ptr, key_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() || key_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match remove_extended_entry(Path::new(path_str), key_str) {
        Ok(removed) => {
            if !out_removed.is_null() {
                // SAFETY: Caller guarantees `out_removed` is writable when non-null.
                unsafe { *out_removed = removed };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_tx_begin_apply(
    path_ptr: *const u8,
    path_len: usize,
    entries_ptr: *const GbTuningEntryInput,
    entries_len: usize,
    out_generation: *mut u64,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let entries = match unsafe { tuning_entries_from_raw(entries_ptr, entries_len) } {
        Ok(e) => e,
        Err(err) => return map_error(err),
    };
    match begin_apply_transaction(Path::new(path_str), entries) {
        Ok(gen_val) => {
            if !out_generation.is_null() {
                // SAFETY: Caller guarantees `out_generation` is writable when non-null.
                unsafe { *out_generation = gen_val };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_tx_commit_apply(
    path_ptr: *const u8,
    path_len: usize,
    out_generation: *mut u64,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match commit_apply_transaction(Path::new(path_str)) {
        Ok(gen_val) => {
            if !out_generation.is_null() {
                // SAFETY: Caller guarantees `out_generation` is writable when non-null.
                unsafe { *out_generation = gen_val };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_tx_begin_rollback(
    path_ptr: *const u8,
    path_len: usize,
    current_boot: i32,
    has_filter: bool,
    filter_ptr: *const GbStrSlice,
    filter_len: usize,
    out_generation: *mut u64,
    out_tx_state: *mut u8,
    ctx: *mut c_void,
    step_visitor: Option<GbRollbackStepVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let filter_vec = if has_filter {
        match unsafe { str_list_from_raw(filter_ptr, filter_len) } {
            Ok(v) => Some(v),
            Err(err) => return map_error(err),
        }
    } else {
        None
    };
    match begin_rollback_plan(Path::new(path_str), current_boot, filter_vec.as_deref()) {
        Ok(plan) => {
            if !out_generation.is_null() {
                // SAFETY: Caller guarantees `out_generation` is writable when non-null.
                unsafe { *out_generation = plan.generation };
            }
            if !out_tx_state.is_null() {
                // SAFETY: Caller guarantees `out_tx_state` is writable when non-null.
                unsafe { *out_tx_state = plan.tx_state as u8 };
            }
            if let Some(cb) = step_visitor {
                for step in &plan.steps {
                    if !unsafe { emit_rollback_step(step, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_tx_complete_rollback(
    path_ptr: *const u8,
    path_len: usize,
    resolved_ptr: *const GbStrSlice,
    resolved_len: usize,
    has_filter: bool,
    filter_ptr: *const GbStrSlice,
    filter_len: usize,
    out_generation: *mut u64,
    out_tx_state: *mut u8,
    out_remaining_filter: *mut usize,
    out_total_remaining: *mut usize,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let resolved = match unsafe { str_list_from_raw(resolved_ptr, resolved_len) } {
        Ok(v) => v,
        Err(err) => return map_error(err),
    };
    let filter_vec = if has_filter {
        match unsafe { str_list_from_raw(filter_ptr, filter_len) } {
            Ok(v) => Some(v),
            Err(err) => return map_error(err),
        }
    } else {
        None
    };
    match complete_rollback_transaction(Path::new(path_str), &resolved, filter_vec.as_deref()) {
        Ok(done) => {
            if !out_generation.is_null() {
                // SAFETY: Caller guarantees `out_generation` is writable when non-null.
                unsafe { *out_generation = done.generation };
            }
            if !out_tx_state.is_null() {
                // SAFETY: Caller guarantees `out_tx_state` is writable when non-null.
                unsafe { *out_tx_state = done.tx_state as u8 };
            }
            if !out_remaining_filter.is_null() {
                // SAFETY: Caller guarantees `out_remaining_filter` is writable when non-null.
                unsafe { *out_remaining_filter = done.remaining_for_filter };
            }
            if !out_total_remaining.is_null() {
                // SAFETY: Caller guarantees `out_total_remaining` is writable when non-null.
                unsafe { *out_total_remaining = done.total_remaining };
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

// ---------- Persistent PostOptimizeGuard Registry C-ABI ----------

#[no_mangle]
pub unsafe extern "C" fn gb_persist_guard_list(
    path_ptr: *const u8,
    path_len: usize,
    ctx: *mut c_void,
    ticket_visitor: Option<GbGuardTicketVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match list_tickets(Path::new(path_str)) {
        Ok(tickets) => {
            if let Some(cb) = ticket_visitor {
                for ticket in &tickets {
                    if !unsafe { emit_guard_ticket(ticket, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_guard_register(
    path_ptr: *const u8,
    path_len: usize,
    ticket_input: *const GbGuardTicketInput,
    ctx: *mut c_void,
    ticket_visitor: Option<GbGuardTicketVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    let ticket = match unsafe { guard_ticket_from_input(ticket_input) } {
        Ok(t) => t,
        Err(err) => return map_error(err),
    };
    match register_ticket(Path::new(path_str), ticket) {
        Ok(tickets) => {
            if let Some(cb) = ticket_visitor {
                for item in &tickets {
                    if !unsafe { emit_guard_ticket(item, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_guard_take(
    path_ptr: *const u8,
    path_len: usize,
    ticket_id_ptr: *const u8,
    ticket_id_len: usize,
    out_taken: *mut bool,
    ctx: *mut c_void,
    taken_visitor: Option<GbGuardTicketVisitor>,
    remaining_visitor: Option<GbGuardTicketVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    let Ok(ticket_id) = (unsafe { str_from_raw(ticket_id_ptr, ticket_id_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() || ticket_id.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match take_ticket(Path::new(path_str), ticket_id) {
        Ok((taken, remaining)) => {
            if !out_taken.is_null() {
                // SAFETY: Caller guarantees `out_taken` is writable when non-null.
                unsafe { *out_taken = taken.is_some() };
            }
            if let (Some(cb), Some(item)) = (taken_visitor, taken.as_ref()) {
                if !unsafe { emit_guard_ticket(item, ctx, cb) } {
                    return GB_PERSIST_ERR_IO;
                }
            }
            if let Some(cb) = remaining_visitor {
                for item in &remaining {
                    if !unsafe { emit_guard_ticket(item, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_guard_drain_expired(
    path_ptr: *const u8,
    path_len: usize,
    now_mono_ms: i64,
    current_boot: i32,
    ctx: *mut c_void,
    expired_visitor: Option<GbGuardTicketVisitor>,
    remaining_visitor: Option<GbGuardTicketVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match drain_expired_tickets(Path::new(path_str), now_mono_ms, current_boot) {
        Ok((expired, remaining)) => {
            if let Some(cb) = expired_visitor {
                for item in &expired {
                    if !unsafe { emit_guard_ticket(item, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            if let Some(cb) = remaining_visitor {
                for item in &remaining {
                    if !unsafe { emit_guard_ticket(item, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[no_mangle]
pub unsafe extern "C" fn gb_persist_guard_clear_all(
    path_ptr: *const u8,
    path_len: usize,
    ctx: *mut c_void,
    removed_visitor: Option<GbGuardTicketVisitor>,
) -> i32 {
    let Ok(path_str) = (unsafe { str_from_raw(path_ptr, path_len) }) else {
        return GB_PERSIST_ERR_INVALID_INPUT;
    };
    if path_str.is_empty() {
        return GB_PERSIST_ERR_INVALID_INPUT;
    }
    match clear_all_tickets(Path::new(path_str)) {
        Ok(removed) => {
            if let Some(cb) = removed_visitor {
                for item in &removed {
                    if !unsafe { emit_guard_ticket(item, ctx, cb) } {
                        return GB_PERSIST_ERR_IO;
                    }
                }
            }
            GB_PERSIST_OK
        }
        Err(err) => map_error(err),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::sync::atomic::{AtomicU64, Ordering};

    static C_API_TEST_SEQ: AtomicU64 = AtomicU64::new(1);

    unsafe extern "C" fn capture_string(
        ctx: *mut c_void,
        data_ptr: *const u8,
        data_len: usize,
    ) -> bool {
        let out = unsafe { &mut *(ctx as *mut String) };
        let slice = unsafe { std::slice::from_raw_parts(data_ptr, data_len) };
        out.push_str(std::str::from_utf8(slice).expect("utf8"));
        true
    }

    unsafe extern "C" fn count_profiles(
        ctx: *mut c_void,
        _package_ptr: *const u8,
        _package_len: usize,
        _display_name_ptr: *const u8,
        _display_name_len: usize,
        _has_target_fps: bool,
        _target_fps: u16,
        _has_refresh_rate: bool,
        _refresh_rate_hz: f32,
        _has_resolution: bool,
        _resolution_ptr: *const u8,
        _resolution_len: usize,
        _thermal_mode: u8,
        _has_dns: bool,
        _dns_ptr: *const u8,
        _dns_len: usize,
        _dnd_enabled: bool,
        _game_mode: u8,
    ) -> bool {
        let count = unsafe { &mut *(ctx as *mut usize) };
        *count += 1;
        true
    }

    unsafe extern "C" fn count_steps(
        ctx: *mut c_void,
        _step_kind: u8,
        _key_ptr: *const u8,
        _key_len: usize,
        _before_ptr: *const u8,
        _before_len: usize,
        _requested_ptr: *const u8,
        _requested_len: usize,
        _boot: i32,
        _owner_action_number: i32,
    ) -> bool {
        let count = unsafe { &mut *(ctx as *mut usize) };
        *count += 1;
        true
    }

    #[test]
    fn c_api_profile_upsert_load_base64_and_validation() {
        let seq = C_API_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!("gb_persist_capi_{}_{seq}", std::process::id()));
        fs::create_dir_all(&dir).expect("mkdir");
        let path_str = dir.join("game_profiles.v1").to_string_lossy().into_owned();

        let pkg = "com.example.arena";
        let name = "Arena";
        let res = "85%";
        let dns = "1.1.1.1";
        let input = GbProfileInput {
            package_ptr: pkg.as_ptr(),
            package_len: pkg.len(),
            display_name_ptr: name.as_ptr(),
            display_name_len: name.len(),
            has_target_fps: true,
            target_fps: 120,
            has_refresh_rate: true,
            refresh_rate_hz: 120.0,
            has_resolution: true,
            resolution_ptr: res.as_ptr(),
            resolution_len: res.len(),
            thermal_mode: 2,
            has_dns: true,
            dns_ptr: dns.as_ptr(),
            dns_len: dns.len(),
            dnd_enabled: true,
            game_mode: 2,
        };

        let mut count = 0usize;
        let rc = unsafe {
            gb_persist_profile_upsert(
                path_str.as_ptr(),
                path_str.len(),
                &input,
                true,
                (&mut count as *mut usize).cast(),
                None,
                Some(count_profiles),
            )
        };
        assert_eq!(rc, GB_PERSIST_OK);
        assert_eq!(count, 1);

        let mut b64 = String::new();
        let rc_b64 = unsafe {
            gb_persist_profile_encode_base64(
                &input,
                (&mut b64 as *mut String).cast(),
                Some(capture_string),
            )
        };
        assert_eq!(rc_b64, GB_PERSIST_OK);
        assert!(!b64.is_empty());

        let mut decoded_count = 0usize;
        let rc_dec = unsafe {
            gb_persist_profile_decode_base64(
                b64.as_ptr(),
                b64.len(),
                (&mut decoded_count as *mut usize).cast(),
                Some(count_profiles),
            )
        };
        assert_eq!(rc_dec, GB_PERSIST_OK);
        assert_eq!(decoded_count, 1);

        let bad_fps = GbProfileInput {
            target_fps: 999,
            ..input
        };
        let rc_bad = unsafe {
            gb_persist_profile_encode_base64(
                &bad_fps,
                (&mut b64 as *mut String).cast(),
                Some(capture_string),
            )
        };
        assert_eq!(rc_bad, GB_PERSIST_ERR_INVALID_TARGET_FPS);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn c_api_transaction_begin_plan_and_complete() {
        let seq = C_API_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!("gb_tx_capi_{}_{seq}", std::process::id()));
        fs::create_dir_all(&dir).expect("mkdir");
        let path_str = dir.join("tuning-recovery.v1").to_string_lossy().into_owned();

        let key = "window_animation_scale";
        let before = "1.0";
        let req = "0.5";
        let entry = GbTuningEntryInput {
            key_ptr: key.as_ptr(),
            key_len: key.len(),
            before_ptr: before.as_ptr(),
            before_len: before.len(),
            requested_ptr: req.as_ptr(),
            requested_len: req.len(),
            boot: 3,
            owner_action_number: 5,
        };
        let mut gen_val = 0u64;
        assert_eq!(
            unsafe {
                gb_persist_tx_begin_apply(
                    path_str.as_ptr(),
                    path_str.len(),
                    &entry,
                    1,
                    &mut gen_val,
                )
            },
            GB_PERSIST_OK
        );
        assert_eq!(gen_val, 1);
        assert_eq!(
            unsafe { gb_persist_tx_commit_apply(path_str.as_ptr(), path_str.len(), &mut gen_val) },
            GB_PERSIST_OK
        );
        assert_eq!(gen_val, 2);

        let mut steps = 0usize;
        let mut tx_state = 0u8;
        assert_eq!(
            unsafe {
                gb_persist_tx_begin_rollback(
                    path_str.as_ptr(),
                    path_str.len(),
                    3,
                    false,
                    std::ptr::null(),
                    0,
                    &mut gen_val,
                    &mut tx_state,
                    (&mut steps as *mut usize).cast(),
                    Some(count_steps),
                )
            },
            GB_PERSIST_OK
        );
        assert_eq!(steps, 1);
        assert_eq!(tx_state, TransactionState::RollingBack as u8);

        let resolved = GbStrSlice {
            ptr: key.as_ptr(),
            len: key.len(),
        };
        let mut rem_filter = 99usize;
        let mut rem_total = 99usize;
        assert_eq!(
            unsafe {
                gb_persist_tx_complete_rollback(
                    path_str.as_ptr(),
                    path_str.len(),
                    &resolved,
                    1,
                    false,
                    std::ptr::null(),
                    0,
                    &mut gen_val,
                    &mut tx_state,
                    &mut rem_filter,
                    &mut rem_total,
                )
            },
            GB_PERSIST_OK
        );
        assert_eq!(rem_filter, 0);
        assert_eq!(rem_total, 0);
        assert_eq!(tx_state, TransactionState::Idle as u8);

        let _ = fs::remove_dir_all(&dir);
    }
}
