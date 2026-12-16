use crate::persistence::atomic_fs::{
    read_existing_or_bak, remove_with_backup, write_atomic_verified,
};
use crate::persistence::journal_codec::{
    decode_extended_entries_from_cursor, decode_owner, decode_tuning_journal,
    encode_extended_entries_body, encode_owner, push_len_str, read_i32_le, read_len_str,
    read_u16_le, read_u64_le, read_u8, ExtendedRecoveryEntry, KernelNodeBackupEntry,
    TuningJournalEntry, JOURNAL_KIND_KERNEL_NODES, JOURNAL_KIND_TUNING, JOURNAL_KIND_UNIFIED,
    JOURNAL_MAGIC, JOURNAL_VERSION, JOURNAL_VERSION_V2, MAX_CHANNEL_BYTES, MAX_JOURNAL_BYTES,
    MAX_JOURNAL_ENTRIES, MAX_KERNEL_NODE_ENTRIES, MAX_KEY_BYTES, MAX_VALUE_BYTES,
};
use crate::persistence::profile_codec::{PersistenceError, CRC_BYTES, MAX_PACKAGE_BYTES};
use std::collections::HashSet;
use std::path::Path;
use std::sync::Mutex;

const V2_HEADER_BYTES: usize = 18;
const FLAG_HAS_SESSION_PACKAGE: u16 = 1 << 0;
const FLAG_HAS_SESSION_CHANNEL: u16 = 1 << 1;
const VALID_V2_FLAGS_MASK: u16 = FLAG_HAS_SESSION_PACKAGE | FLAG_HAS_SESSION_CHANNEL;

static JOURNAL_IO_LOCK: Mutex<()> = Mutex::new(());

pub(crate) fn lock_journal() -> std::sync::MutexGuard<'static, ()> {
    JOURNAL_IO_LOCK
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TransactionState {
    Idle = 0,
    Preparing = 1,
    Prepared = 2,
    Applying = 3,
    Committed = 4,
    RollingBack = 5,
    RollbackPending = 6,
    Corrupted = 7,
}

impl TransactionState {
    #[inline]
    pub const fn from_u8(value: u8) -> Option<Self> {
        match value {
            0 => Some(Self::Idle),
            1 => Some(Self::Preparing),
            2 => Some(Self::Prepared),
            3 => Some(Self::Applying),
            4 => Some(Self::Committed),
            5 => Some(Self::RollingBack),
            6 => Some(Self::RollbackPending),
            7 => Some(Self::Corrupted),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UnifiedRecoveryJournal {
    pub generation: u64,
    pub tx_state: TransactionState,
    pub session_package: Option<String>,
    pub session_channel: Option<String>,
    pub tuning_entries: Vec<TuningJournalEntry>,
    pub extended_entries: Vec<ExtendedRecoveryEntry>,
    pub kernel_node_entries: Vec<KernelNodeBackupEntry>,
}

impl Default for UnifiedRecoveryJournal {
    fn default() -> Self {
        Self {
            generation: 0,
            tx_state: TransactionState::Idle,
            session_package: None,
            session_channel: None,
            tuning_entries: Vec::new(),
            extended_entries: Vec::new(),
            kernel_node_entries: Vec::new(),
        }
    }
}

impl UnifiedRecoveryJournal {
    pub fn is_completely_empty(&self) -> bool {
        self.tuning_entries.is_empty()
            && self.extended_entries.is_empty()
            && self.kernel_node_entries.is_empty()
            && self.session_package.is_none()
            && self.session_channel.is_none()
            && self.tx_state == TransactionState::Idle
    }

    pub fn has_pending_recovery(&self) -> bool {
        !self.tuning_entries.is_empty()
            || !self.extended_entries.is_empty()
            || !self.kernel_node_entries.is_empty()
            || matches!(
                self.tx_state,
                TransactionState::Applying
                    | TransactionState::RollingBack
                    | TransactionState::RollbackPending
                    | TransactionState::Corrupted
            )
    }
}

fn validate_optional_meta(value: Option<&str>, max_len: usize) -> Result<(), PersistenceError> {
    if let Some(text) = value {
        if text.is_empty() || text.len() > max_len || text.as_bytes().contains(&0) {
            return Err(PersistenceError::InvalidField);
        }
    }
    Ok(())
}

fn encode_tuning_v2(
    entries: &[TuningJournalEntry],
    out: &mut Vec<u8>,
) -> Result<(), PersistenceError> {
    if entries.len() > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
    let mut seen = HashSet::with_capacity(entries.len());
    for entry in entries {
        if entry.key.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(entry.key.as_str()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let owner = encode_owner(entry.owner_action_number)?;
        push_len_str(out, &entry.key, MAX_KEY_BYTES)?;
        push_len_str(out, &entry.before, MAX_VALUE_BYTES)?;
        push_len_str(out, &entry.requested, MAX_VALUE_BYTES)?;
        out.extend_from_slice(&entry.boot.to_le_bytes());
        out.extend_from_slice(&owner.to_le_bytes());
    }
    Ok(())
}

fn decode_tuning_v2(
    body: &[u8],
    cursor: &mut usize,
) -> Result<Vec<TuningJournalEntry>, PersistenceError> {
    let count = usize::from(read_u16_le(body, cursor)?);
    if count > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    let mut entries = Vec::with_capacity(count);
    let mut seen = HashSet::with_capacity(count);
    for _ in 0..count {
        let key = read_len_str(body, cursor, MAX_KEY_BYTES)?;
        if key.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(key.clone()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let before = read_len_str(body, cursor, MAX_VALUE_BYTES)?;
        let requested = read_len_str(body, cursor, MAX_VALUE_BYTES)?;
        let boot = read_i32_le(body, cursor)?;
        let owner_action_number = decode_owner(read_i32_le(body, cursor)?)?;
        entries.push(TuningJournalEntry {
            key,
            before,
            requested,
            boot,
            owner_action_number,
        });
    }
    Ok(entries)
}

fn encode_kernel_nodes(
    entries: &[KernelNodeBackupEntry],
    out: &mut Vec<u8>,
) -> Result<(), PersistenceError> {
    if entries.len() > MAX_KERNEL_NODE_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    out.extend_from_slice(&(entries.len() as u16).to_le_bytes());
    let mut seen = HashSet::with_capacity(entries.len());
    for entry in entries {
        if entry.path.is_empty() || entry.canonical_path.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(entry.path.as_str()) {
            return Err(PersistenceError::DuplicateKey);
        }
        push_len_str(out, &entry.path, MAX_KEY_BYTES)?;
        push_len_str(out, &entry.canonical_path, MAX_KEY_BYTES)?;
        push_len_str(out, &entry.original, MAX_VALUE_BYTES)?;
        push_len_str(out, &entry.applied, MAX_VALUE_BYTES)?;
    }
    Ok(())
}

fn decode_kernel_nodes(
    body: &[u8],
    cursor: &mut usize,
) -> Result<Vec<KernelNodeBackupEntry>, PersistenceError> {
    let count = usize::from(read_u16_le(body, cursor)?);
    if count > MAX_KERNEL_NODE_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    let mut entries = Vec::with_capacity(count);
    let mut seen = HashSet::with_capacity(count);
    for _ in 0..count {
        let path = read_len_str(body, cursor, MAX_KEY_BYTES)?;
        let canonical_path = read_len_str(body, cursor, MAX_KEY_BYTES)?;
        if path.is_empty() || canonical_path.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if !seen.insert(path.clone()) {
            return Err(PersistenceError::DuplicateKey);
        }
        let original = read_len_str(body, cursor, MAX_VALUE_BYTES)?;
        let applied = read_len_str(body, cursor, MAX_VALUE_BYTES)?;
        entries.push(KernelNodeBackupEntry {
            path,
            canonical_path,
            original,
            applied,
        });
    }
    Ok(entries)
}

/// Encodes a `UnifiedRecoveryJournal` into canonical `GBRJ` v2 (`kind=3`) + CRC32.
pub fn encode_unified_journal(
    journal: &UnifiedRecoveryJournal,
) -> Result<Vec<u8>, PersistenceError> {
    validate_optional_meta(journal.session_package.as_deref(), MAX_PACKAGE_BYTES)?;
    validate_optional_meta(journal.session_channel.as_deref(), MAX_CHANNEL_BYTES)?;
    if journal.tuning_entries.len() > MAX_JOURNAL_ENTRIES
        || journal.extended_entries.len() > MAX_JOURNAL_ENTRIES
        || journal.kernel_node_entries.len() > MAX_KERNEL_NODE_ENTRIES
    {
        return Err(PersistenceError::LimitExceeded);
    }

    let mut flags = 0u16;
    if journal.session_package.is_some() {
        flags |= FLAG_HAS_SESSION_PACKAGE;
    }
    if journal.session_channel.is_some() {
        flags |= FLAG_HAS_SESSION_CHANNEL;
    }

    let mut out = Vec::with_capacity(
        V2_HEADER_BYTES
            + journal.tuning_entries.len() * 48
            + journal.extended_entries.len() * 48
            + journal.kernel_node_entries.len() * 64
            + CRC_BYTES,
    );
    out.extend_from_slice(&JOURNAL_MAGIC);
    out.push(JOURNAL_VERSION_V2);
    out.push(JOURNAL_KIND_UNIFIED);
    out.extend_from_slice(&flags.to_le_bytes());
    out.extend_from_slice(&journal.generation.to_le_bytes());
    out.push(journal.tx_state as u8);
    out.push(0u8);

    push_len_str(
        &mut out,
        journal.session_package.as_deref().unwrap_or(""),
        MAX_PACKAGE_BYTES,
    )?;
    push_len_str(
        &mut out,
        journal.session_channel.as_deref().unwrap_or(""),
        MAX_CHANNEL_BYTES,
    )?;
    encode_tuning_v2(&journal.tuning_entries, &mut out)?;
    out.extend_from_slice(&(journal.extended_entries.len() as u16).to_le_bytes());
    encode_extended_entries_body(&journal.extended_entries, &mut out)?;
    encode_kernel_nodes(&journal.kernel_node_entries, &mut out)?;

    if out.len() + CRC_BYTES > MAX_JOURNAL_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    let crc = crc32fast::hash(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

/// Decodes either canonical `GBRJ` v2 (`kind=3`) or legacy `GBRJ` v1 (`kind=1`, transparent read migration).
pub fn decode_unified_journal(sealed: &[u8]) -> Result<UnifiedRecoveryJournal, PersistenceError> {
    if sealed.len() > MAX_JOURNAL_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    if sealed.len() < 6 + CRC_BYTES {
        return Err(PersistenceError::Truncated);
    }
    if sealed[0..4] != JOURNAL_MAGIC {
        return Err(PersistenceError::InvalidMagicOrVersion);
    }

    if sealed[4] == JOURNAL_VERSION && sealed[5] == JOURNAL_KIND_TUNING {
        let entries = decode_tuning_journal(sealed)?;
        let tx_state = if entries.is_empty() {
            TransactionState::Idle
        } else {
            TransactionState::Committed
        };
        return Ok(UnifiedRecoveryJournal {
            generation: 1,
            tx_state,
            tuning_entries: entries,
            ..UnifiedRecoveryJournal::default()
        });
    }

    if sealed[4] != JOURNAL_VERSION_V2 || sealed[5] != JOURNAL_KIND_UNIFIED {
        return Err(PersistenceError::InvalidMagicOrVersion);
    }
    if sealed.len() < V2_HEADER_BYTES + CRC_BYTES {
        return Err(PersistenceError::Truncated);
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
    let flags = read_u16_le(&sealed[..body_end], &mut cursor)?;
    if flags & !VALID_V2_FLAGS_MASK != 0 {
        return Err(PersistenceError::InvalidField);
    }
    let generation = read_u64_le(&sealed[..body_end], &mut cursor)?;
    let tx_state = TransactionState::from_u8(read_u8(&sealed[..body_end], &mut cursor)?)
        .ok_or(PersistenceError::InvalidField)?;
    let reserved = read_u8(&sealed[..body_end], &mut cursor)?;
    if reserved != 0 {
        return Err(PersistenceError::InvalidMagicOrVersion);
    }

    let raw_pkg = read_len_str(&sealed[..body_end], &mut cursor, MAX_PACKAGE_BYTES)?;
    let raw_channel = read_len_str(&sealed[..body_end], &mut cursor, MAX_CHANNEL_BYTES)?;
    let session_package = if flags & FLAG_HAS_SESSION_PACKAGE != 0 {
        if raw_pkg.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        Some(raw_pkg)
    } else if raw_pkg.is_empty() {
        None
    } else {
        return Err(PersistenceError::InvalidField);
    };
    let session_channel = if flags & FLAG_HAS_SESSION_CHANNEL != 0 {
        if raw_channel.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        Some(raw_channel)
    } else if raw_channel.is_empty() {
        None
    } else {
        return Err(PersistenceError::InvalidField);
    };

    let tuning_entries = decode_tuning_v2(&sealed[..body_end], &mut cursor)?;
    let ext_count = usize::from(read_u16_le(&sealed[..body_end], &mut cursor)?);
    if ext_count > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    let extended_entries =
        decode_extended_entries_from_cursor(&sealed[..body_end], &mut cursor, ext_count)?;
    let kernel_node_entries = decode_kernel_nodes(&sealed[..body_end], &mut cursor)?;

    if cursor != body_end {
        return Err(PersistenceError::TrailingBytes);
    }

    Ok(UnifiedRecoveryJournal {
        generation,
        tx_state,
        session_package,
        session_channel,
        tuning_entries,
        extended_entries,
        kernel_node_entries,
    })
}

/// Encodes standalone kernel-node backups into `GBRJ` v2 (`kind=4`) + CRC32 (for `gb_masterd`).
pub fn encode_kernel_node_journal(
    entries: &[KernelNodeBackupEntry],
) -> Result<Vec<u8>, PersistenceError> {
    let mut out = Vec::with_capacity(V2_HEADER_BYTES + entries.len() * 64 + CRC_BYTES);
    out.extend_from_slice(&JOURNAL_MAGIC);
    out.push(JOURNAL_VERSION_V2);
    out.push(JOURNAL_KIND_KERNEL_NODES);
    out.extend_from_slice(&0u16.to_le_bytes());
    out.extend_from_slice(&0u64.to_le_bytes());
    out.push(0u8);
    out.push(0u8);
    encode_kernel_nodes(entries, &mut out)?;
    if out.len() + CRC_BYTES > MAX_JOURNAL_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    let crc = crc32fast::hash(&out);
    out.extend_from_slice(&crc.to_le_bytes());
    Ok(out)
}

/// Decodes standalone `GBRJ` v2 (`kind=4`) kernel-node backups with CRC32 verification.
pub fn decode_kernel_node_journal(
    sealed: &[u8],
) -> Result<Vec<KernelNodeBackupEntry>, PersistenceError> {
    if sealed.len() > MAX_JOURNAL_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    if sealed.len() < V2_HEADER_BYTES + CRC_BYTES {
        return Err(PersistenceError::Truncated);
    }
    if sealed[0..4] != JOURNAL_MAGIC
        || sealed[4] != JOURNAL_VERSION_V2
        || sealed[5] != JOURNAL_KIND_KERNEL_NODES
    {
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
    let mut cursor = V2_HEADER_BYTES;
    let entries = decode_kernel_nodes(&sealed[..body_end], &mut cursor)?;
    if cursor != body_end {
        return Err(PersistenceError::TrailingBytes);
    }
    Ok(entries)
}

pub(crate) fn load_journal_unlocked(path: &Path) -> Result<UnifiedRecoveryJournal, PersistenceError> {
    let Some(sealed) = read_existing_or_bak(path, MAX_JOURNAL_BYTES)? else {
        return Ok(UnifiedRecoveryJournal::default());
    };
    decode_unified_journal(&sealed)
}

pub(crate) fn persist_journal_unlocked(
    path: &Path,
    journal: &mut UnifiedRecoveryJournal,
) -> Result<(), PersistenceError> {
    if journal.is_completely_empty() {
        let _ = remove_with_backup(path)?;
        return Ok(());
    }
    journal.generation = journal.generation.saturating_add(1).max(1);
    let sealed = encode_unified_journal(journal)?;
    write_atomic_verified(path, &sealed)
}

pub fn load_journal(path: &Path) -> Result<UnifiedRecoveryJournal, PersistenceError> {
    let _guard = lock_journal();
    load_journal_unlocked(path)
}

pub fn has_pending_recovery(path: &Path) -> Result<bool, PersistenceError> {
    let _guard = lock_journal();
    let journal = load_journal_unlocked(path)?;
    Ok(journal.has_pending_recovery())
}

pub fn set_session_metadata(
    path: &Path,
    package: Option<&str>,
    channel: Option<&str>,
) -> Result<(), PersistenceError> {
    validate_optional_meta(package, MAX_PACKAGE_BYTES)?;
    validate_optional_meta(channel, MAX_CHANNEL_BYTES)?;
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    journal.session_package = package.map(str::to_string);
    journal.session_channel = channel.map(str::to_string);
    persist_journal_unlocked(path, &mut journal)
}

pub fn replace_tuning_entries(
    path: &Path,
    entries: Vec<TuningJournalEntry>,
    tx_state: TransactionState,
) -> Result<u64, PersistenceError> {
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    journal.tuning_entries = entries;
    journal.tx_state = if journal.tuning_entries.is_empty()
        && journal.extended_entries.is_empty()
        && tx_state != TransactionState::Corrupted
    {
        TransactionState::Idle
    } else {
        tx_state
    };
    persist_journal_unlocked(path, &mut journal)?;
    Ok(journal.generation)
}

/// Records one or more extended recovery entries atomically.
/// Returns `Ok(false)` (without mutating disk) if any key is already owned by a different `owner_action_number`.
pub fn record_extended_entries(
    path: &Path,
    entries: &[ExtendedRecoveryEntry],
) -> Result<bool, PersistenceError> {
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    let mut additions = Vec::new();
    for entry in entries {
        if entry.key.is_empty() || entry.kind.is_empty() {
            return Err(PersistenceError::InvalidField);
        }
        if let Some(existing) = journal
            .extended_entries
            .iter()
            .find(|e| e.key == entry.key)
        {
            if existing.owner_action_number != entry.owner_action_number {
                return Ok(false);
            }
            continue;
        }
        if let Some(pending) = additions
            .iter()
            .find(|e: &&ExtendedRecoveryEntry| e.key == entry.key)
        {
            if pending.owner_action_number != entry.owner_action_number {
                return Ok(false);
            }
            continue;
        }
        additions.push(entry.clone());
    }
    if journal.extended_entries.len() + additions.len() > MAX_JOURNAL_ENTRIES {
        return Err(PersistenceError::LimitExceeded);
    }
    journal.extended_entries.extend(additions);
    if !journal.extended_entries.is_empty() && journal.tx_state == TransactionState::Idle {
        journal.tx_state = TransactionState::Committed;
    }
    persist_journal_unlocked(path, &mut journal)?;
    Ok(true)
}

pub fn remove_extended_entry(path: &Path, key: &str) -> Result<bool, PersistenceError> {
    if key.is_empty() {
        return Err(PersistenceError::InvalidField);
    }
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    let before = journal.extended_entries.len();
    journal.extended_entries.retain(|e| e.key != key);
    if journal.extended_entries.len() == before {
        return Ok(false);
    }
    if journal.tuning_entries.is_empty()
        && journal.extended_entries.is_empty()
        && journal.kernel_node_entries.is_empty()
    {
        journal.tx_state = TransactionState::Idle;
    }
    persist_journal_unlocked(path, &mut journal)?;
    Ok(true)
}

#[allow(dead_code)]
pub fn load_kernel_node_journal(path: &Path) -> Result<Vec<KernelNodeBackupEntry>, PersistenceError> {
    let _guard = lock_journal();
    let Some(sealed) = read_existing_or_bak(path, MAX_JOURNAL_BYTES)? else {
        return Ok(Vec::new());
    };
    decode_kernel_node_journal(&sealed)
}

#[allow(dead_code)]
pub fn save_kernel_node_journal(
    path: &Path,
    entries: &[KernelNodeBackupEntry],
) -> Result<(), PersistenceError> {
    let _guard = lock_journal();
    if entries.is_empty() {
        let _ = remove_with_backup(path)?;
        return Ok(());
    }
    let sealed = encode_kernel_node_journal(entries)?;
    write_atomic_verified(path, &sealed)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::persistence::journal_codec::encode_tuning_journal;
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicU64, Ordering};

    static JOURNAL_TEST_SEQ: AtomicU64 = AtomicU64::new(1);

    fn temp_journal_path(label: &str) -> (PathBuf, PathBuf) {
        let seq = JOURNAL_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_journal_store_{label}_{}_{seq}",
            std::process::id()
        ));
        fs::create_dir_all(&dir).expect("mkdir");
        let path = dir.join("tuning-recovery.v1");
        (dir, path)
    }

    #[test]
    fn unified_v2_roundtrip_and_v1_migration() {
        let (dir, path) = temp_journal_path("v1_to_v2");
        let v1_entries = vec![TuningJournalEntry {
            key: "window_animation_scale".to_string(),
            before: "1.0".to_string(),
            requested: "0.5".to_string(),
            boot: 4,
            owner_action_number: Some(7),
        }];
        let v1_bytes = encode_tuning_journal(&v1_entries).expect("encode v1");
        fs::write(&path, &v1_bytes).expect("seed v1");

        let loaded = load_journal(&path).expect("load migrated v1");
        assert_eq!(loaded.tuning_entries, v1_entries);
        assert_eq!(loaded.tx_state, TransactionState::Committed);

        set_session_metadata(&path, Some("com.example.game"), Some("SHELL_TLS")).expect("meta");
        let after = load_journal(&path).expect("reload v2");
        assert_eq!(after.session_package.as_deref(), Some("com.example.game"));
        assert_eq!(after.session_channel.as_deref(), Some("SHELL_TLS"));
        assert!(after.generation >= 2);

        let raw_v2 = fs::read(&path).expect("read v2 raw");
        assert_eq!(&raw_v2[0..4], b"GBRJ");
        assert_eq!(raw_v2[4], JOURNAL_VERSION_V2);
        assert_eq!(raw_v2[5], JOURNAL_KIND_UNIFIED);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn extended_entries_enforce_owner_conflict_and_cleanup() {
        let (dir, path) = temp_journal_path("extended");
        let e1 = ExtendedRecoveryEntry {
            key: "net:10123".to_string(),
            kind: "netpolicy".to_string(),
            previous_value: "false".to_string(),
            extra: String::new(),
            owner_action_number: Some(10),
        };
        assert!(record_extended_entries(&path, &[e1.clone()]).expect("record e1"));

        let conflict = ExtendedRecoveryEntry {
            owner_action_number: Some(99),
            ..e1.clone()
        };
        assert!(!record_extended_entries(&path, &[conflict]).expect("conflict returns false"));
        assert!(has_pending_recovery(&path).expect("pending"));

        assert!(remove_extended_entry(&path, "net:10123").expect("remove"));
        assert!(!has_pending_recovery(&path).expect("not pending"));
        assert!(!path.exists());

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn kernel_node_journal_roundtrip_and_crc_verification() {
        let (dir, path) = temp_journal_path("kernel");
        let entries = vec![KernelNodeBackupEntry {
            path: "/proc/sys/vm/swappiness".to_string(),
            canonical_path: "/proc/sys/vm/swappiness".to_string(),
            original: "60".to_string(),
            applied: "10".to_string(),
        }];
        save_kernel_node_journal(&path, &entries).expect("save kernel");
        assert_eq!(load_kernel_node_journal(&path).expect("load kernel"), entries);

        let mut tampered = fs::read(&path).expect("read");
        tampered[V2_HEADER_BYTES + 2] ^= 0x01;
        fs::write(&path, &tampered).expect("write tampered");
        assert_eq!(
            load_kernel_node_journal(&path),
            Err(PersistenceError::ChecksumMismatch)
        );

        let _ = fs::remove_dir_all(&dir);
    }
}
