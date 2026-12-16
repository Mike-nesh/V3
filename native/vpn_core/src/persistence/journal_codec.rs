use crate::persistence::profile_codec::{PersistenceError, CRC_BYTES};
use std::collections::HashSet;

pub const JOURNAL_MAGIC: [u8; 4] = *b"GBRJ";
pub const JOURNAL_VERSION: u8 = 1;
pub const JOURNAL_VERSION_V2: u8 = 2;
pub const JOURNAL_HEADER_BYTES: usize = 10;

pub const JOURNAL_KIND_TUNING: u8 = 1;
pub const JOURNAL_KIND_UNIFIED: u8 = 3;
pub const JOURNAL_KIND_KERNEL_NODES: u8 = 4;

pub const MAX_JOURNAL_ENTRIES: usize = 128;
pub const MAX_KERNEL_NODE_ENTRIES: usize = 256;
pub const MAX_JOURNAL_BYTES: usize = 262_144;
pub const MAX_KEY_BYTES: usize = 256;
pub const MAX_KIND_BYTES: usize = 64;
pub const MAX_VALUE_BYTES: usize = 1_024;
pub const MAX_CHANNEL_BYTES: usize = 32;
pub const NO_OWNER_ACTION: i32 = -1;

pub const ANGLE_PKGS_KEY: &str = "angle_gl_driver_selection_pkgs";
pub const ANGLE_VALUES_KEY: &str = "angle_gl_driver_selection_values";

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TuningJournalEntry {
    pub key: String,
    pub before: String,
    pub requested: String,
    pub boot: i32,
    pub owner_action_number: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExtendedRecoveryEntry {
    pub key: String,
    pub kind: String,
    pub previous_value: String,
    pub extra: String,
    pub owner_action_number: Option<i32>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KernelNodeBackupEntry {
    pub path: String,
    pub canonical_path: String,
    pub original: String,
    pub applied: String,
}

pub(crate) fn push_len_str(
    out: &mut Vec<u8>,
    text: &str,
    max_len: usize,
) -> Result<(), PersistenceError> {
    if text.len() > max_len || text.as_bytes().contains(&0) {
        return Err(PersistenceError::InvalidField);
    }
    let len = u16::try_from(text.len()).map_err(|_| PersistenceError::LimitExceeded)?;
    out.extend_from_slice(&len.to_le_bytes());
    out.extend_from_slice(text.as_bytes());
    Ok(())
}

pub(crate) fn read_u8(input: &[u8], cursor: &mut usize) -> Result<u8, PersistenceError> {
    let &b = input.get(*cursor).ok_or(PersistenceError::Truncated)?;
    *cursor += 1;
    Ok(b)
}

pub(crate) fn read_u16_le(input: &[u8], cursor: &mut usize) -> Result<u16, PersistenceError> {
    let end = cursor.checked_add(2).ok_or(PersistenceError::Truncated)?;
    let slice = input.get(*cursor..end).ok_or(PersistenceError::Truncated)?;
    *cursor = end;
    Ok(u16::from_le_bytes([slice[0], slice[1]]))
}

pub(crate) fn read_i32_le(input: &[u8], cursor: &mut usize) -> Result<i32, PersistenceError> {
    let end = cursor.checked_add(4).ok_or(PersistenceError::Truncated)?;
    let slice = input.get(*cursor..end).ok_or(PersistenceError::Truncated)?;
    *cursor = end;
    Ok(i32::from_le_bytes([slice[0], slice[1], slice[2], slice[3]]))
}

pub(crate) fn read_u64_le(input: &[u8], cursor: &mut usize) -> Result<u64, PersistenceError> {
    let end = cursor.checked_add(8).ok_or(PersistenceError::Truncated)?;
    let slice = input.get(*cursor..end).ok_or(PersistenceError::Truncated)?;
    *cursor = end;
    Ok(u64::from_le_bytes([
        slice[0], slice[1], slice[2], slice[3], slice[4], slice[5], slice[6], slice[7],
    ]))
}

pub(crate) fn read_i64_le(input: &[u8], cursor: &mut usize) -> Result<i64, PersistenceError> {
    let end = cursor.checked_add(8).ok_or(PersistenceError::Truncated)?;
    let slice = input.get(*cursor..end).ok_or(PersistenceError::Truncated)?;
    *cursor = end;
    Ok(i64::from_le_bytes([
        slice[0], slice[1], slice[2], slice[3], slice[4], slice[5], slice[6], slice[7],
    ]))
}

pub(crate) fn read_len_str(
    input: &[u8],
    cursor: &mut usize,
    max_len: usize,
) -> Result<String, PersistenceError> {
    let len = usize::from(read_u16_le(input, cursor)?);
    if len > max_len {
        return Err(PersistenceError::LimitExceeded);
    }
    let end = cursor.checked_add(len).ok_or(PersistenceError::Truncated)?;
    let slice = input.get(*cursor..end).ok_or(PersistenceError::Truncated)?;
    *cursor = end;
    let text = std::str::from_utf8(slice).map_err(|_| PersistenceError::InvalidUtf8)?;
    if text.as_bytes().contains(&0) {
        return Err(PersistenceError::InvalidField);
    }
    Ok(text.to_string())
}

pub(crate) fn decode_owner(raw: i32) -> Result<Option<i32>, PersistenceError> {
    if raw == NO_OWNER_ACTION {
        Ok(None)
    } else if raw > 0 {
        Ok(Some(raw))
    } else {
        Err(PersistenceError::InvalidField)
    }
}

pub(crate) fn encode_owner(owner: Option<i32>) -> Result<i32, PersistenceError> {
    match owner {
        None => Ok(NO_OWNER_ACTION),
        Some(v) if v > 0 => Ok(v),
        Some(_) => Err(PersistenceError::InvalidField),
    }
}

fn verify_v1_tuning_envelope(sealed: &[u8]) -> Result<(usize, &[u8]), PersistenceError> {
    if sealed.len() > MAX_JOURNAL_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    if sealed.len() < JOURNAL_HEADER_BYTES + CRC_BYTES {
        return Err(PersistenceError::Truncated);
    }
    if sealed[0..4] != JOURNAL_MAGIC
        || sealed[4] != JOURNAL_VERSION
        || sealed[5] != JOURNAL_KIND_TUNING
        || sealed[8] != 0
        || sealed[9] != 0
    {
        return Err(PersistenceError::InvalidMagicOrVersion);
    }
    let count = usize::from(u16::from_le_bytes([sealed[6], sealed[7]]));
    if count > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    let body_end = sealed.len() - CRC_BYTES;
    let expected_crc = u32::from_le_bytes([
        sealed[body_end],
        sealed[body_end + 1],
        sealed[body_end + 2],
        sealed[body_end + 3],
    ]);
    let actual_crc = crc32fast::hash(&sealed[..body_end]);
    if actual_crc != expected_crc {
        return Err(PersistenceError::ChecksumMismatch);
    }
    Ok((count, &sealed[JOURNAL_HEADER_BYTES..body_end]))
}

#[cfg(test)]
pub fn encode_tuning_journal(entries: &[TuningJournalEntry]) -> Result<Vec<u8>, PersistenceError> {
    if entries.len() > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    let mut out = Vec::with_capacity(JOURNAL_HEADER_BYTES + entries.len() * 48 + CRC_BYTES);
    out.extend_from_slice(&JOURNAL_MAGIC);
    out.push(JOURNAL_VERSION);
    out.push(JOURNAL_KIND_TUNING);
    out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
    out.extend_from_slice(&0u16.to_le_bytes());

    let mut seen = HashSet::with_capacity(entries.len());
    for entry in entries {
        if entry.key.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(entry.key.as_str()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let owner = encode_owner(entry.owner_action_number)?;
        push_len_str(&mut out, &entry.key, MAX_KEY_BYTES)?;
        push_len_str(&mut out, &entry.before, MAX_VALUE_BYTES)?;
        push_len_str(&mut out, &entry.requested, MAX_VALUE_BYTES)?;
        out.extend_from_slice(&entry.boot.to_le_bytes());
        out.extend_from_slice(&owner.to_le_bytes());
    }
    if out.len() + CRC_BYTES > MAX_JOURNAL_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    let crc = crc32fast::hash(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

/// Decodes `GBRJ` v1 (`kind=1`) tuning journals for transparent one-way migration to `GBRJ` v2.
pub fn decode_tuning_journal(sealed: &[u8]) -> Result<Vec<TuningJournalEntry>, PersistenceError> {
    let (count, body) = verify_v1_tuning_envelope(sealed)?;
    let mut cursor = 0usize;
    let mut entries = Vec::with_capacity(count);
    let mut seen = HashSet::with_capacity(count);
    for _ in 0..count {
        let key = read_len_str(body, &mut cursor, MAX_KEY_BYTES)?;
        if key.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(key.clone()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let before = read_len_str(body, &mut cursor, MAX_VALUE_BYTES)?;
        let requested = read_len_str(body, &mut cursor, MAX_VALUE_BYTES)?;
        let boot = read_i32_le(body, &mut cursor)?;
        let owner_action_number = decode_owner(read_i32_le(body, &mut cursor)?)?;
        entries.push(TuningJournalEntry {
            key,
            before,
            requested,
            boot,
            owner_action_number,
        });
    }
    if cursor != body.len() {
        return Err(PersistenceError::TrailingBytes);
    }
    Ok(entries)
}

pub(crate) fn encode_extended_entries_body(
    entries: &[ExtendedRecoveryEntry],
    out: &mut Vec<u8>,
) -> Result<(), PersistenceError> {
    if entries.len() > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    let mut seen = HashSet::with_capacity(entries.len());
    for entry in entries {
        if entry.key.is_empty() || entry.kind.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(entry.key.as_str()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let owner = encode_owner(entry.owner_action_number)?;
        push_len_str(out, &entry.key, MAX_KEY_BYTES)?;
        push_len_str(out, &entry.kind, MAX_KIND_BYTES)?;
        push_len_str(out, &entry.previous_value, MAX_VALUE_BYTES)?;
        push_len_str(out, &entry.extra, MAX_VALUE_BYTES)?;
        out.extend_from_slice(&owner.to_le_bytes());
    }
    Ok(())
}

pub(crate) fn decode_extended_entries_from_cursor(
    body: &[u8],
    cursor: &mut usize,
    count: usize,
) -> Result<Vec<ExtendedRecoveryEntry>, PersistenceError> {
    let mut entries = Vec::with_capacity(count);
    let mut seen = HashSet::with_capacity(count);
    for _ in 0..count {
        let key = read_len_str(body, cursor, MAX_KEY_BYTES)?;
        let kind = read_len_str(body, cursor, MAX_KIND_BYTES)?;
        if key.is_empty() || kind.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(key.clone()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let previous_value = read_len_str(body, cursor, MAX_VALUE_BYTES)?;
        let extra = read_len_str(body, cursor, MAX_VALUE_BYTES)?;
        let owner_action_number = decode_owner(read_i32_le(body, cursor)?)?;
        entries.push(ExtendedRecoveryEntry {
            key,
            kind,
            previous_value,
            extra,
            owner_action_number,
        });
    }
    Ok(entries)
}

/// Validates structural invariants for a tuning transaction commit:
/// - distinct non-empty keys in `new_keys`
/// - no overlap with `existing_keys`
/// - combined entry count `<= MAX_JOURNAL_ENTRIES`
/// - ANGLE paired-key atomicity (`angle_gl_driver_selection_pkgs` and `angle_gl_driver_selection_values` together)
pub fn validate_transaction_keys(
    existing_keys: &[&str],
    new_keys: &[&str],
) -> Result<(), PersistenceError> {
    let total = existing_keys
        .len()
        .checked_add(new_keys.len())
        .ok_or(PersistenceError::LimitExceeded)?;
    if total > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }

    let mut seen_existing = HashSet::with_capacity(existing_keys.len());
    for &key in existing_keys {
        if key.is_empty() || key.len() > MAX_KEY_BYTES || !seen_existing.insert(key) {
            return Err(PersistenceError::DuplicateKey);
        }
    }

    let mut seen_new = HashSet::with_capacity(new_keys.len());
    let mut has_angle_pkgs = false;
    let mut has_angle_values = false;
    for &key in new_keys {
        if key.is_empty() || key.len() > MAX_KEY_BYTES {
            return Err(PersistenceError::InvalidField);
        }
        if !seen_new.insert(key) || seen_existing.contains(key) {
            return Err(PersistenceError::DuplicateKey);
        }
        if key == ANGLE_PKGS_KEY {
            has_angle_pkgs = true;
        } else if key == ANGLE_VALUES_KEY {
            has_angle_values = true;
        }
    }

    if has_angle_pkgs != has_angle_values {
        return Err(PersistenceError::InvalidField);
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn v1_tuning_journal_migration_decode_and_corruption_detection() {
        let entries = vec![
            TuningJournalEntry {
                key: "window_animation_scale".to_string(),
                before: "1.0".to_string(),
                requested: "0.5".to_string(),
                boot: 12,
                owner_action_number: Some(4),
            },
            TuningJournalEntry {
                key: "game:com.example.game".to_string(),
                before: "1".to_string(),
                requested: "2".to_string(),
                boot: 12,
                owner_action_number: None,
            },
        ];
        let sealed = encode_tuning_journal(&entries).expect("encode");
        let decoded = decode_tuning_journal(&sealed).expect("decode");
        assert_eq!(decoded, entries);

        let mut tampered = sealed;
        tampered[JOURNAL_HEADER_BYTES] ^= 0x80;
        assert_eq!(
            decode_tuning_journal(&tampered),
            Err(PersistenceError::ChecksumMismatch)
        );
    }

    #[test]
    fn transaction_validation_enforces_uniqueness_and_angle_pair() {
        assert!(validate_transaction_keys(&["k1"], &["k2", "k3"]).is_ok());
        assert_eq!(
            validate_transaction_keys(&["k1"], &["k1"]),
            Err(PersistenceError::DuplicateKey)
        );
        assert_eq!(
            validate_transaction_keys(&[], &[ANGLE_PKGS_KEY]),
            Err(PersistenceError::InvalidField)
        );
        assert!(validate_transaction_keys(&[], &[ANGLE_PKGS_KEY, ANGLE_VALUES_KEY]).is_ok());
    }
}
