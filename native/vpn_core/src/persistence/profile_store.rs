use crate::persistence::atomic_fs::{
    quarantine_and_reset, read_existing_or_bak, write_atomic_verified,
};
use crate::persistence::profile_codec::{
    decode_profile, decode_snapshot, encode_profile, encode_snapshot, is_valid_package_name,
    validate_profile, GameProfileRecord, PersistenceError, ProfileSnapshotRecord,
    MAX_PROFILES, MAX_SNAPSHOT_BYTES,
};
use base64::engine::general_purpose::STANDARD_NO_PAD;
use base64::Engine as _;
use std::path::Path;
use std::sync::Mutex;

static STORE_IO_LOCK: Mutex<()> = Mutex::new(());

fn lock_store() -> std::sync::MutexGuard<'static, ()> {
    STORE_IO_LOCK.lock().unwrap_or_else(|poisoned| poisoned.into_inner())
}

fn canonicalize_snapshot(snapshot: &mut ProfileSnapshotRecord) {
    snapshot
        .profiles
        .sort_by(|a, b| a.package_name.cmp(&b.package_name));
}

fn load_snapshot_unlocked(path: &Path) -> Result<ProfileSnapshotRecord, PersistenceError> {
    let Some(sealed) = read_existing_or_bak(path, MAX_SNAPSHOT_BYTES)? else {
        return Ok(ProfileSnapshotRecord {
            selected_package: None,
            profiles: Vec::new(),
        });
    };
    let mut snapshot = decode_snapshot(&sealed)?;
    canonicalize_snapshot(&mut snapshot);
    Ok(snapshot)
}

fn save_snapshot_unlocked(
    path: &Path,
    snapshot: &mut ProfileSnapshotRecord,
) -> Result<(), PersistenceError> {
    canonicalize_snapshot(snapshot);
    let sealed = encode_snapshot(snapshot)?;
    write_atomic_verified(path, &sealed)
}

/// Loads and verifies the canonical `GBPS` snapshot from disk (or empty snapshot when absent).
pub fn load_snapshot(path: &Path) -> Result<ProfileSnapshotRecord, PersistenceError> {
    let _guard = lock_store();
    load_snapshot_unlocked(path)
}

/// Validates, canonicalizes, seals with CRC32, and atomically writes the snapshot to disk.
#[allow(dead_code)]
pub fn save_snapshot(
    path: &Path,
    snapshot: &ProfileSnapshotRecord,
) -> Result<(), PersistenceError> {
    let _guard = lock_store();
    let mut owned = snapshot.clone();
    save_snapshot_unlocked(path, &mut owned)
}

/// Reads a single profile by `package_name` from disk without exposing raw binary framing.
pub fn get_profile(
    path: &Path,
    package_name: &str,
) -> Result<Option<GameProfileRecord>, PersistenceError> {
    if !is_valid_package_name(package_name) {
        return Err(PersistenceError::InvalidPackageName);
    }
    let _guard = lock_store();
    let snapshot = load_snapshot_unlocked(path)?;
    Ok(snapshot
        .profiles
        .into_iter()
        .find(|p| p.package_name == package_name))
}

/// Validates and atomically upserts `profile` in the snapshot file, optionally selecting it.
pub fn upsert_profile(
    path: &Path,
    profile: GameProfileRecord,
    select: bool,
) -> Result<ProfileSnapshotRecord, PersistenceError> {
    validate_profile(&profile)?;
    let _guard = lock_store();
    let mut snapshot = load_snapshot_unlocked(path)?;

    if let Some(existing) = snapshot
        .profiles
        .iter_mut()
        .find(|p| p.package_name == profile.package_name)
    {
        *existing = profile.clone();
    } else {
        if snapshot.profiles.len() >= MAX_PROFILES {
            return Err(PersistenceError::LimitExceeded);
        }
        snapshot.profiles.push(profile.clone());
    }

    if select {
        snapshot.selected_package = Some(profile.package_name);
    }

    save_snapshot_unlocked(path, &mut snapshot)?;
    Ok(snapshot)
}

/// Atomically removes `package_name` from the snapshot file. Returns `(removed, updated_snapshot)`.
pub fn remove_profile(
    path: &Path,
    package_name: &str,
) -> Result<(bool, ProfileSnapshotRecord), PersistenceError> {
    let _guard = lock_store();
    let mut snapshot = load_snapshot_unlocked(path)?;
    let before_len = snapshot.profiles.len();
    snapshot.profiles.retain(|p| p.package_name != package_name);
    let removed = snapshot.profiles.len() != before_len;
    if !removed {
        return Ok((false, snapshot));
    }
    if snapshot.selected_package.as_deref() == Some(package_name) {
        snapshot.selected_package = None;
    }
    save_snapshot_unlocked(path, &mut snapshot)?;
    Ok((true, snapshot))
}

/// Quarantines a corrupted profile store file (`<name>.corrupt-<timestamp_ms>`) and resets the store.
pub fn quarantine_corrupt_store(
    path: &Path,
    timestamp_ms: u64,
) -> Result<String, PersistenceError> {
    let _guard = lock_store();
    quarantine_and_reset(path, timestamp_ms, MAX_SNAPSHOT_BYTES)
}

/// Encodes a single validated `GameProfileRecord` into canonical `GBP1` + CRC32 + Base64 (no pad).
pub fn encode_profile_base64(profile: &GameProfileRecord) -> Result<String, PersistenceError> {
    let sealed = encode_profile(profile)?;
    Ok(STANDARD_NO_PAD.encode(sealed))
}

/// Decodes and verifies a Base64-encoded `GBP1` + CRC32 profile record.
pub fn decode_profile_base64(encoded: &str) -> Result<GameProfileRecord, PersistenceError> {
    if encoded.len() > MAX_SNAPSHOT_BYTES {
        return Err(PersistenceError::LimitExceeded);
    }
    let sealed = STANDARD_NO_PAD
        .decode(encoded.as_bytes())
        .map_err(|_| PersistenceError::InvalidBase64)?;
    decode_profile(&sealed)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::persistence::profile_codec::{GameMode, ThermalMode};
    use std::fs;
    use std::path::PathBuf;
    use std::sync::atomic::{AtomicU64, Ordering};

    static TEST_DIR_SEQ: AtomicU64 = AtomicU64::new(1);

    fn temp_store_path(label: &str) -> (PathBuf, PathBuf) {
        let seq = TEST_DIR_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_profile_store_test_{label}_{}_{seq}",
            std::process::id()
        ));
        fs::create_dir_all(&dir).expect("create dir");
        let file = dir.join("game_profiles.v1");
        (dir, file)
    }

    fn make_profile(pkg: &str, name: &str) -> GameProfileRecord {
        GameProfileRecord {
            package_name: pkg.to_string(),
            display_name: name.to_string(),
            target_fps: Some(120),
            preferred_refresh_rate_hz: Some(120.0),
            preferred_resolution: Some("85%".to_string()),
            thermal_mode: ThermalMode::Performance,
            preferred_dns: Some("1.1.1.1".to_string()),
            do_not_disturb_enabled: true,
            game_mode: GameMode::Performance,
        }
    }

    #[test]
    fn upsert_get_remove_and_deterministic_ordering() {
        let (dir, path) = temp_store_path("crud");
        let empty = load_snapshot(&path).expect("load empty");
        assert!(empty.profiles.is_empty());
        assert_eq!(empty.selected_package, None);

        let z = make_profile("com.zeta.game", "Zeta");
        let a = make_profile("com.alpha.game", "Alpha");
        upsert_profile(&path, z.clone(), true).expect("upsert z");
        let snap = upsert_profile(&path, a.clone(), true).expect("upsert a");

        assert_eq!(snap.selected_package.as_deref(), Some("com.alpha.game"));
        assert_eq!(snap.profiles.len(), 2);
        assert_eq!(snap.profiles[0].package_name, "com.alpha.game");
        assert_eq!(snap.profiles[1].package_name, "com.zeta.game");

        let loaded_a = get_profile(&path, "com.alpha.game").expect("get a");
        assert_eq!(loaded_a, Some(a));

        let (removed, after) = remove_profile(&path, "com.alpha.game").expect("remove a");
        assert!(removed);
        assert_eq!(after.selected_package, None);
        assert_eq!(after.profiles, vec![z]);

        let (removed_again, _) = remove_profile(&path, "com.alpha.game").expect("remove missing");
        assert!(!removed_again);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn corrupt_store_is_detected_and_quarantined() {
        let (dir, path) = temp_store_path("corrupt");
        let p = make_profile("com.example.game", "Game");
        upsert_profile(&path, p, true).expect("upsert");

        let mut bytes = fs::read(&path).expect("read raw");
        bytes[6] ^= 0xFF;
        fs::write(&path, &bytes).expect("tamper");

        assert_eq!(load_snapshot(&path), Err(PersistenceError::ChecksumMismatch));
        let archived = quarantine_corrupt_store(&path, 1700000123456).expect("quarantine");
        assert_eq!(archived, "game_profiles.v1.corrupt-1700000123456");
        assert!(dir.join(archived).is_file());

        let recovered = load_snapshot(&path).expect("empty after reset");
        assert!(recovered.profiles.is_empty());

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn base64_profile_roundtrip_and_granular_validation_errors() {
        let mut p = make_profile("com.example.b64", "Base64 Game");
        let b64 = encode_profile_base64(&p).expect("encode b64");
        let decoded = decode_profile_base64(&b64).expect("decode b64");
        assert_eq!(decoded, p);

        p.target_fps = Some(15);
        assert_eq!(
            encode_profile_base64(&p),
            Err(PersistenceError::InvalidTargetFps)
        );

        p.target_fps = Some(60);
        p.preferred_refresh_rate_hz = Some(500.0);
        assert_eq!(
            encode_profile_base64(&p),
            Err(PersistenceError::InvalidRefreshRate)
        );

        p.preferred_refresh_rate_hz = Some(90.0);
        p.display_name = "   ".to_string();
        assert_eq!(
            encode_profile_base64(&p),
            Err(PersistenceError::InvalidDisplayName)
        );

        p.display_name = "Valid".to_string();
        p.package_name = "badpkg".to_string();
        assert_eq!(
            encode_profile_base64(&p),
            Err(PersistenceError::InvalidPackageName)
        );
    }
}
