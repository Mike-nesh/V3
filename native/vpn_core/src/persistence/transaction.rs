use crate::persistence::journal_codec::{
    validate_transaction_keys, TuningJournalEntry, ANGLE_PKGS_KEY, ANGLE_VALUES_KEY,
};
use crate::persistence::journal_store::{
    load_journal_unlocked, lock_journal, persist_journal_unlocked, TransactionState,
};
use crate::persistence::profile_codec::PersistenceError;
use std::collections::HashSet;
use std::path::Path;

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RollbackStepKind {
    RestoreStandard = 0,
    RestoreAngle = 1,
    SkipDifferentBoot = 2,
    ErrorUnknownBoot = 3,
    ErrorIncompleteAnglePair = 4,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RollbackStep {
    pub kind: RollbackStepKind,
    pub entry: TuningJournalEntry,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RollbackPlan {
    pub generation: u64,
    pub tx_state: TransactionState,
    pub steps: Vec<RollbackStep>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RollbackCompletion {
    pub generation: u64,
    pub tx_state: TransactionState,
    pub remaining_for_filter: usize,
    pub total_remaining: usize,
}

#[inline]
pub fn is_root_key(key: &str) -> bool {
    key.starts_with("/sys/")
        || key.starts_with("/proc/")
        || key == "/dev/cpuctl/top-app/cpu.uclamp.min"
}

#[inline]
pub fn is_angle_key(key: &str) -> bool {
    key == ANGLE_PKGS_KEY || key == ANGLE_VALUES_KEY
}

/// Validates legal transitions of the persistent `TuningTransaction` state machine.
pub const fn can_transition(from: TransactionState, to: TransactionState) -> bool {
    match (from, to) {
        (TransactionState::Corrupted, _) => false,
        (TransactionState::Idle, TransactionState::Preparing)
        | (TransactionState::Idle, TransactionState::Applying)
        | (TransactionState::Idle, TransactionState::Committed)
        | (TransactionState::Idle, TransactionState::Idle) => true,
        (TransactionState::Preparing, TransactionState::Prepared)
        | (TransactionState::Preparing, TransactionState::Applying)
        | (TransactionState::Preparing, TransactionState::Idle) => true,
        (TransactionState::Prepared, TransactionState::Applying)
        | (TransactionState::Prepared, TransactionState::Idle) => true,
        (TransactionState::Applying, TransactionState::Committed)
        | (TransactionState::Applying, TransactionState::RollingBack)
        | (TransactionState::Applying, TransactionState::RollbackPending) => true,
        (TransactionState::Committed, TransactionState::Applying)
        | (TransactionState::Committed, TransactionState::RollingBack)
        | (TransactionState::Committed, TransactionState::Committed)
        | (TransactionState::Committed, TransactionState::Idle) => true,
        (TransactionState::RollingBack, TransactionState::Idle)
        | (TransactionState::RollingBack, TransactionState::Committed)
        | (TransactionState::RollingBack, TransactionState::RollbackPending)
        | (TransactionState::RollingBack, TransactionState::RollingBack) => true,
        (TransactionState::RollbackPending, TransactionState::RollingBack)
        | (TransactionState::RollbackPending, TransactionState::Applying)
        | (TransactionState::RollbackPending, TransactionState::Idle)
        | (TransactionState::RollbackPending, TransactionState::Committed) => true,
        _ => false,
    }
}

/// Write-ahead transaction begin:
/// 1. Loads and verifies the current unified journal on disk (refusing corrupted stores).
/// 2. Validates uniqueness, non-overlap, capacity, and atomic ANGLE paired-key invariants.
/// 3. Persists `saved + new_entries` in `TransactionState::Applying` via crash-safe `fsync + rename + fsync(parent)`.
/// Returns the new monotonic `generation`.
pub fn begin_apply_transaction(
    path: &Path,
    new_entries: Vec<TuningJournalEntry>,
) -> Result<u64, PersistenceError> {
    if new_entries.is_empty() {
        return Err(PersistenceError::InvalidField);
    }
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    if !can_transition(journal.tx_state, TransactionState::Applying) {
        return Err(PersistenceError::InvalidField);
    }

    let existing_keys: Vec<&str> = journal
        .tuning_entries
        .iter()
        .map(|e| e.key.as_str())
        .collect();
    let new_keys: Vec<&str> = new_entries.iter().map(|e| e.key.as_str()).collect();
    validate_transaction_keys(&existing_keys, &new_keys)?;

    journal.tuning_entries.extend(new_entries);
    journal.tx_state = TransactionState::Applying;
    persist_journal_unlocked(path, &mut journal)?;
    Ok(journal.generation)
}

/// Commits an active `Applying` transaction atomically on disk (`TransactionState::Committed`).
pub fn commit_apply_transaction(path: &Path) -> Result<u64, PersistenceError> {
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    let target = if journal.tuning_entries.is_empty()
        && journal.extended_entries.is_empty()
        && journal.kernel_node_entries.is_empty()
    {
        TransactionState::Idle
    } else {
        TransactionState::Committed
    };
    if !can_transition(journal.tx_state, target) {
        return Err(PersistenceError::InvalidField);
    }
    journal.tx_state = target;
    persist_journal_unlocked(path, &mut journal)?;
    Ok(journal.generation)
}

/// Pure deterministic rollback planner from an in-memory entry slice (usable by both JNI and C++ `cxx`).
pub fn build_rollback_steps(
    entries: &[TuningJournalEntry],
    current_boot: i32,
    filter_keys: Option<&HashSet<&str>>,
) -> Vec<RollbackStep> {
    let mut steps = Vec::with_capacity(entries.len());

    let angle_entries: Vec<&TuningJournalEntry> =
        entries.iter().filter(|e| is_angle_key(&e.key)).collect();
    let include_angle = !angle_entries.is_empty()
        && match filter_keys {
            None => true,
            Some(filter) => filter.contains(ANGLE_PKGS_KEY) || filter.contains(ANGLE_VALUES_KEY),
        };

    if include_angle {
        let has_pkgs = angle_entries.iter().any(|e| e.key == ANGLE_PKGS_KEY);
        let has_vals = angle_entries.iter().any(|e| e.key == ANGLE_VALUES_KEY);
        if !(has_pkgs && has_vals) {
            if let Some(first) = angle_entries.first() {
                steps.push(RollbackStep {
                    kind: RollbackStepKind::ErrorIncompleteAnglePair,
                    entry: (*first).clone(),
                });
            }
        } else {
            for entry in angle_entries.into_iter().rev() {
                steps.push(RollbackStep {
                    kind: RollbackStepKind::RestoreAngle,
                    entry: entry.clone(),
                });
            }
        }
    }

    for entry in entries.iter().rev() {
        if is_angle_key(&entry.key) {
            continue;
        }
        if let Some(filter) = filter_keys {
            if !filter.contains(entry.key.as_str()) {
                continue;
            }
        }
        let kind = if is_root_key(&entry.key) {
            if entry.boot < 0 || current_boot < 0 {
                RollbackStepKind::ErrorUnknownBoot
            } else if entry.boot != current_boot {
                RollbackStepKind::SkipDifferentBoot
            } else {
                RollbackStepKind::RestoreStandard
            }
        } else {
            RollbackStepKind::RestoreStandard
        };
        steps.push(RollbackStep {
            kind,
            entry: entry.clone(),
        });
    }

    steps
}

/// Begins a rollback transaction:
/// - Verifies journal integrity.
/// - Transitions `tx_state` to `RollingBack` atomically on disk when steps exist.
/// - Returns the deterministic ordered `RollbackPlan`.
pub fn begin_rollback_plan(
    path: &Path,
    current_boot: i32,
    filter_keys: Option<&[&str]>,
) -> Result<RollbackPlan, PersistenceError> {
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    let filter_set: Option<HashSet<&str>> =
        filter_keys.map(|keys| keys.iter().copied().collect());
    let steps = build_rollback_steps(&journal.tuning_entries, current_boot, filter_set.as_ref());

    if !steps.is_empty() && can_transition(journal.tx_state, TransactionState::RollingBack) {
        journal.tx_state = TransactionState::RollingBack;
        persist_journal_unlocked(path, &mut journal)?;
    }

    Ok(RollbackPlan {
        generation: journal.generation,
        tx_state: journal.tx_state,
        steps,
    })
}

/// Atomically removes all `resolved_keys` from the unified journal in ONE crash-safe write
/// (eliminating O(N^2) per-entry saves during rollback) and transitions `tx_state`.
pub fn complete_rollback_transaction(
    path: &Path,
    resolved_keys: &[&str],
    filter_keys: Option<&[&str]>,
) -> Result<RollbackCompletion, PersistenceError> {
    let _guard = lock_journal();
    let mut journal = load_journal_unlocked(path)?;
    if !resolved_keys.is_empty() {
        let resolved_set: HashSet<&str> = resolved_keys.iter().copied().collect();
        journal
            .tuning_entries
            .retain(|e| !resolved_set.contains(e.key.as_str()));
    }

    let filter_set: Option<HashSet<&str>> =
        filter_keys.map(|keys| keys.iter().copied().collect());
    let remaining_for_filter = match &filter_set {
        None => journal.tuning_entries.len(),
        Some(filter) => journal
            .tuning_entries
            .iter()
            .filter(|e| filter.contains(e.key.as_str()))
            .count(),
    };

    let total_remaining = journal.tuning_entries.len();
    journal.tx_state = if total_remaining == 0
        && journal.extended_entries.is_empty()
        && journal.kernel_node_entries.is_empty()
    {
        TransactionState::Idle
    } else if remaining_for_filter > 0 {
        TransactionState::RollbackPending
    } else {
        TransactionState::Committed
    };

    persist_journal_unlocked(path, &mut journal)?;
    Ok(RollbackCompletion {
        generation: journal.generation,
        tx_state: journal.tx_state,
        remaining_for_filter,
        total_remaining,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::persistence::journal_store::load_journal;
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicU64, Ordering};

    static TX_TEST_SEQ: AtomicU64 = AtomicU64::new(1);

    fn temp_tx_path(label: &str) -> (PathBuf, PathBuf) {
        let seq = TX_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_tx_test_{label}_{}_{seq}",
            std::process::id()
        ));
        fs::create_dir_all(&dir).expect("mkdir");
        let path = dir.join("tuning-recovery.v1");
        (dir, path)
    }

    fn entry(key: &str, before: &str, requested: &str, boot: i32) -> TuningJournalEntry {
        TuningJournalEntry {
            key: key.to_string(),
            before: before.to_string(),
            requested: requested.to_string(),
            boot,
            owner_action_number: Some(12),
        }
    }

    #[test]
    fn full_transaction_lifecycle_and_single_write_rollback() {
        let (dir, path) = temp_tx_path("lifecycle");
        let gen1 = begin_apply_transaction(
            &path,
            vec![
                entry("window_animation_scale", "1.0", "0.5", 7),
                entry(ANGLE_PKGS_KEY, "null", "com.example.game", 7),
                entry(ANGLE_VALUES_KEY, "null", "angle", 7),
                entry("/proc/sys/vm/swappiness", "60", "10", 6),
            ],
        )
        .expect("begin");
        assert_eq!(gen1, 1);
        assert_eq!(
            load_journal(&path).expect("load").tx_state,
            TransactionState::Applying
        );

        let gen2 = commit_apply_transaction(&path).expect("commit");
        assert_eq!(gen2, 2);
        assert_eq!(
            load_journal(&path).expect("load").tx_state,
            TransactionState::Committed
        );

        // Duplicate key rejected before mutating journal.
        assert_eq!(
            begin_apply_transaction(&path, vec![entry("window_animation_scale", "0.5", "0.0", 7)]),
            Err(PersistenceError::DuplicateKey)
        );

        let plan = begin_rollback_plan(&path, 7, None).expect("plan");
        assert_eq!(plan.tx_state, TransactionState::RollingBack);
        assert_eq!(plan.steps.len(), 4);
        // ANGLE pair comes first in reverse order.
        assert_eq!(plan.steps[0].kind, RollbackStepKind::RestoreAngle);
        assert_eq!(plan.steps[0].entry.key, ANGLE_VALUES_KEY);
        assert_eq!(plan.steps[1].kind, RollbackStepKind::RestoreAngle);
        assert_eq!(plan.steps[1].entry.key, ANGLE_PKGS_KEY);
        // Remaining entries in reverse order; root key from boot 6 skipped on boot 7.
        assert_eq!(plan.steps[2].kind, RollbackStepKind::SkipDifferentBoot);
        assert_eq!(plan.steps[2].entry.key, "/proc/sys/vm/swappiness");
        assert_eq!(plan.steps[3].kind, RollbackStepKind::RestoreStandard);
        assert_eq!(plan.steps[3].entry.key, "window_animation_scale");

        let partial = complete_rollback_transaction(
            &path,
            &[ANGLE_PKGS_KEY, ANGLE_VALUES_KEY, "/proc/sys/vm/swappiness"],
            None,
        )
        .expect("partial complete");
        assert_eq!(partial.remaining_for_filter, 1);
        assert_eq!(partial.tx_state, TransactionState::RollbackPending);

        let done = complete_rollback_transaction(&path, &["window_animation_scale"], None)
            .expect("final complete");
        assert_eq!(done.remaining_for_filter, 0);
        assert_eq!(done.total_remaining, 0);
        assert_eq!(done.tx_state, TransactionState::Idle);
        assert!(!path.exists());

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn rejects_unpaired_angle_keys_on_begin() {
        let (dir, path) = temp_tx_path("angle_pair");
        assert_eq!(
            begin_apply_transaction(&path, vec![entry(ANGLE_PKGS_KEY, "null", "com.a.b", 1)]),
            Err(PersistenceError::InvalidField)
        );
        assert!(!path.exists());
        let _ = fs::remove_dir_all(&dir);
    }
}
