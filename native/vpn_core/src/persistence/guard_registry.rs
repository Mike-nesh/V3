use crate::persistence::atomic_fs::{
    read_existing_or_bak, remove_with_backup, write_atomic_verified,
};
use crate::persistence::journal_codec::{
    push_len_str, read_i32_le, read_i64_le, read_len_str, read_u16_le,
};
use crate::persistence::profile_codec::{PersistenceError, CRC_BYTES};
use std::collections::HashSet;
use std::path::Path;
use std::sync::Mutex;

pub const GUARD_MAGIC: [u8; 4] = *b"GBGR";
pub const GUARD_VERSION: u8 = 1;
const GUARD_HEADER_BYTES: usize = 8;

pub const MAX_GUARD_TICKETS: usize = 64;
pub const MAX_GUARD_BYTES: usize = 65_536;
pub const MAX_TICKET_ID_BYTES: usize = 96;
pub const MAX_ACTION_ID_BYTES: usize = 192;
pub const MAX_ACTION_LABEL_BYTES: usize = 192;

static GUARD_IO_LOCK: Mutex<()> = Mutex::new(());

fn lock_guard() -> std::sync::MutexGuard<'static, ()> {
    GUARD_IO_LOCK
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GuardTicket {
    pub ticket_id: String,
    pub action_id: String,
    pub action_label: String,
    pub started_mono_ms: i64,
    pub deadline_mono_ms: i64,
    pub started_wall_ms: i64,
    pub boot_count: i32,
}

fn validate_ticket(ticket: &GuardTicket) -> Result<(), PersistenceError> {
    if ticket.ticket_id.trim().is_empty()
        || ticket.ticket_id.len() > MAX_TICKET_ID_BYTES
        || ticket.ticket_id.as_bytes().contains(&0)
        || ticket.action_id.trim().is_empty()
        || ticket.action_id.len() > MAX_ACTION_ID_BYTES
        || ticket.action_id.as_bytes().contains(&0)
        || ticket.action_label.len() > MAX_ACTION_LABEL_BYTES
        || ticket.action_label.as_bytes().contains(&0)
        || ticket.deadline_mono_ms <= ticket.started_mono_ms
    {
        return Err(PersistenceError::InvalidField);
    }
    Ok(())
}

pub fn encode_guard_tickets(tickets: &[GuardTicket]) -> Result<Vec<u8>, PersistenceError> {
    if tickets.len() > MAX_GUARD_TICKETS {
        return Err(PersistenceError::LimitExceeded);
    }
    let mut out = Vec::with_capacity(GUARD_HEADER_BYTES + tickets.len() * 96 + CRC_BYTES);
    out.extend_from_slice(&GUARD_MAGIC);
    out.push(GUARD_VERSION);
    out.push(0u8);
    out.extend_from_slice(&(tickets.len() as u16).to_le_bytes());

    let mut seen = HashSet::with_capacity(tickets.len());
    for ticket in tickets {
        validate_ticket(ticket)?;
        if !seen.insert(ticket.ticket_id.as_str()) {
            return Err(PersistenceError::DuplicateKey);
        }
        push_len_str(&mut out, &ticket.ticket_id, MAX_TICKET_ID_BYTES)?;
        push_len_str(&mut out, &ticket.action_id, MAX_ACTION_ID_BYTES)?;
        push_len_str(&mut out, &ticket.action_label, MAX_ACTION_LABEL_BYTES)?;
        out.extend_from_slice(&ticket.started_mono_ms.to_le_bytes());
        out.extend_from_slice(&ticket.deadline_mono_ms.to_le_bytes());
        out.extend_from_slice(&ticket.started_wall_ms.to_le_bytes());
        out.extend_from_slice(&ticket.boot_count.to_le_bytes());
    }

    if out.len() + CRC_BYTES > MAX_GUARD_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    let crc = crc32fast::hash(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

pub fn decode_guard_tickets(sealed: &[u8]) -> Result<Vec<GuardTicket>, PersistenceError> {
    if sealed.len() > MAX_GUARD_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    if sealed.len() < GUARD_HEADER_BYTES + CRC_BYTES {
        return Err(PersistenceError::Truncated);
    }
    if sealed[0..4] != GUARD_MAGIC || sealed[4] != GUARD_VERSION || sealed[5] != 0 {
        return Err(PersistenceError::InvalidMagicOrVersion);
    }
    let body_end = sealed.len() - CRC_BYTES;
    let expected_crc = u32::from_le_bytes([
        sealed[body_end],
        sealed[body_end + 1],
        sealed[body_end + 2],
        sealed[body_end + 3],
    ]);
    if crc32fast::hash(&sealed[..body_end]) != expected_crc {
        return Err(PersistenceError::ChecksumMismatch);
    }

    let mut cursor = 6usize;
    let count = usize::from(read_u16_le(&sealed[..body_end], &mut cursor)?);
    if count > MAX_GUARD_TICKETS {
        return Err(PersistenceError::LimitExceeded);
    }

    let mut tickets = Vec::with_capacity(count);
    let mut seen = HashSet::with_capacity(count);
    for _ in 0..count {
        let ticket_id = read_len_str(&sealed[..body_end], &mut cursor, MAX_TICKET_ID_BYTES)?;
        let action_id = read_len_str(&sealed[..body_end], &mut cursor, MAX_ACTION_ID_BYTES)?;
        let action_label = read_len_str(&sealed[..body_end], &mut cursor, MAX_ACTION_LABEL_BYTES)?;
        let started_mono_ms = read_i64_le(&sealed[..body_end], &mut cursor)?;
        let deadline_mono_ms = read_i64_le(&sealed[..body_end], &mut cursor)?;
        let started_wall_ms = read_i64_le(&sealed[..body_end], &mut cursor)?;
        let boot_count = read_i32_le(&sealed[..body_end], &mut cursor)?;

        let ticket = GuardTicket {
            ticket_id,
            action_id,
            action_label,
            started_mono_ms,
            deadline_mono_ms,
            started_wall_ms,
            boot_count,
        };
        validate_ticket(&ticket)?;
        if !seen.insert(ticket.ticket_id.clone()) {
            return Err(PersistenceError::DuplicateKey);
        }
        tickets.push(ticket);
    }
    if cursor != body_end {
        return Err(PersistenceError::TrailingBytes);
    }
    tickets.sort_by_key(|t| t.deadline_mono_ms);
    Ok(tickets)
}

fn load_tickets_unlocked(path: &Path) -> Result<Vec<GuardTicket>, PersistenceError> {
    let Some(sealed) = read_existing_or_bak(path, MAX_GUARD_BYTES)? else {
        return Ok(Vec::new());
    };
    decode_guard_tickets(&sealed)
}

fn save_tickets_unlocked(path: &Path, tickets: &mut Vec<GuardTicket>) -> Result<(), PersistenceError> {
    if tickets.is_empty() {
        let _ = remove_with_backup(path)?;
        return Ok(());
    }
    tickets.sort_by_key(|t| t.deadline_mono_ms);
    let sealed = encode_guard_tickets(tickets)?;
    write_atomic_verified(path, &sealed)
}

pub fn list_tickets(path: &Path) -> Result<Vec<GuardTicket>, PersistenceError> {
    let _guard = lock_guard();
    load_tickets_unlocked(path)
}

pub fn register_ticket(
    path: &Path,
    ticket: GuardTicket,
) -> Result<Vec<GuardTicket>, PersistenceError> {
    validate_ticket(&ticket)?;
    let _guard = lock_guard();
    let mut tickets = load_tickets_unlocked(path)?;
    if tickets.iter().any(|t| t.ticket_id == ticket.ticket_id) {
        return Err(PersistenceError::DuplicateKey);
    }
    if tickets.len() >= MAX_GUARD_TICKETS {
        return Err(PersistenceError::LimitExceeded);
    }
    tickets.push(ticket);
    save_tickets_unlocked(path, &mut tickets)?;
    Ok(tickets)
}

/// Atomically claims and removes `ticket_id` from persistent storage, eliminating TOCTOU races.
pub fn take_ticket(
    path: &Path,
    ticket_id: &str,
) -> Result<(Option<GuardTicket>, Vec<GuardTicket>), PersistenceError> {
    if ticket_id.is_empty() {
        return Err(PersistenceError::InvalidField);
    }
    let _guard = lock_guard();
    let mut tickets = load_tickets_unlocked(path)?;
    let Some(idx) = tickets.iter().position(|t| t.ticket_id == ticket_id) else {
        return Ok((None, tickets));
    };
    let taken = tickets.remove(idx);
    save_tickets_unlocked(path, &mut tickets)?;
    Ok((Some(taken), tickets))
}

/// Atomically drains all tickets that are past their monotonic deadline or belong to a prior boot.
pub fn drain_expired_tickets(
    path: &Path,
    now_mono_ms: i64,
    current_boot: i32,
) -> Result<(Vec<GuardTicket>, Vec<GuardTicket>), PersistenceError> {
    let _guard = lock_guard();
    let tickets = load_tickets_unlocked(path)?;
    if tickets.is_empty() {
        return Ok((Vec::new(), Vec::new()));
    }
    let mut expired = Vec::new();
    let mut remaining = Vec::new();
    for ticket in tickets {
        let stale_boot =
            current_boot >= 0 && ticket.boot_count >= 0 && ticket.boot_count != current_boot;
        if stale_boot || ticket.deadline_mono_ms <= now_mono_ms {
            expired.push(ticket);
        } else {
            remaining.push(ticket);
        }
    }
    if !expired.is_empty() {
        save_tickets_unlocked(path, &mut remaining)?;
    }
    Ok((expired, remaining))
}

/// Clears all persistent guard tickets atomically and returns the removed tickets so callers can cancel timers.
pub fn clear_all_tickets(path: &Path) -> Result<Vec<GuardTicket>, PersistenceError> {
    let _guard = lock_guard();
    let existing = load_tickets_unlocked(path)?;
    if !existing.is_empty() {
        let _ = remove_with_backup(path)?;
    }
    Ok(existing)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicU64, Ordering};

    static GUARD_TEST_SEQ: AtomicU64 = AtomicU64::new(1);

    fn temp_guard_path(label: &str) -> (PathBuf, PathBuf) {
        let seq = GUARD_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_guard_reg_{label}_{}_{seq}",
            std::process::id()
        ));
        fs::create_dir_all(&dir).expect("mkdir");
        let path = dir.join("post-optimize-guard.v1");
        (dir, path)
    }

    fn ticket(id: &str, start: i64, deadline: i64, boot: i32) -> GuardTicket {
        GuardTicket {
            ticket_id: id.to_string(),
            action_id: format!("optimize:com.example.{id}"),
            action_label: format!("Game {id}"),
            started_mono_ms: start,
            deadline_mono_ms: deadline,
            started_wall_ms: 1_700_000_000_000,
            boot_count: boot,
        }
    }

    #[test]
    fn register_take_drain_expired_and_clear() {
        let (dir, path) = temp_guard_path("ops");
        let t_late = ticket("late", 1000, 9000, 5);
        let t_soon = ticket("soon", 1000, 3000, 5);
        let t_old_boot = ticket("oldboot", 1000, 999_999, 4);

        register_ticket(&path, t_late.clone()).expect("reg late");
        register_ticket(&path, t_soon.clone()).expect("reg soon");
        let all = register_ticket(&path, t_old_boot.clone()).expect("reg oldboot");
        assert_eq!(all[0].ticket_id, "soon");
        assert_eq!(all[1].ticket_id, "late");
        assert_eq!(all[2].ticket_id, "oldboot");

        // Duplicate ticket rejected.
        assert_eq!(
            register_ticket(&path, t_soon.clone()),
            Err(PersistenceError::DuplicateKey)
        );

        // Drain expired at mono=3500 on boot=5 -> drains `soon` (expired) and `oldboot` (prior boot).
        let (expired, remaining) = drain_expired_tickets(&path, 3500, 5).expect("drain");
        assert_eq!(expired.len(), 2);
        assert_eq!(remaining, vec![t_late.clone()]);

        // Atomic take removes `late` and deletes file.
        let (taken, after_take) = take_ticket(&path, "late").expect("take");
        assert_eq!(taken, Some(t_late));
        assert!(after_take.is_empty());
        assert!(!path.exists());

        // Second take returns None (no TOCTOU double-execution).
        let (taken2, _) = take_ticket(&path, "late").expect("take again");
        assert_eq!(taken2, None);

        let _ = fs::remove_dir_all(&dir);
    }
}
