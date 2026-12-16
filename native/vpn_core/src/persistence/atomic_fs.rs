use crate::persistence::profile_codec::PersistenceError;
use std::ffi::OsStr;
use std::fs::{self, File, OpenOptions};
use std::io::{ErrorKind, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

#[cfg(unix)]
use std::ffi::CString;
#[cfg(unix)]
use std::os::unix::ffi::OsStrExt;
#[cfg(unix)]
use std::os::unix::fs::OpenOptionsExt;

const MAX_TEMP_ATTEMPTS: usize = 32;
const MAX_QUARANTINE_ATTEMPTS: usize = 64;

static TEMP_COUNTER: AtomicU64 = AtomicU64::new(1);

/// Returns the legacy `AtomicFile`-compatible backup sibling path (`<path>.bak`).
pub fn backup_path(path: &Path) -> PathBuf {
    let mut os = path.as_os_str().to_os_string();
    os.push(".bak");
    PathBuf::from(os)
}

fn validate_path(path: &Path) -> Result<(&Path, &OsStr), PersistenceError> {
    let raw = path.as_os_str();
    if raw.is_empty() {
        return Err(PersistenceError::InvalidField);
    }
    #[cfg(unix)]
    if raw.as_bytes().contains(&0) {
        return Err(PersistenceError::InvalidField);
    }
    let parent = path.parent().filter(|p| !p.as_os_str().is_empty()).ok_or(PersistenceError::InvalidField)?;
    let leaf = path.file_name().filter(|n| !n.is_empty()).ok_or(PersistenceError::InvalidField)?;
    Ok((parent, leaf))
}

#[cfg(unix)]
pub fn sync_parent_dir(parent: &Path) -> Result<(), PersistenceError> {
    let c_path = CString::new(parent.as_os_str().as_bytes()).map_err(|_| PersistenceError::InvalidField)?;
    let fd = loop {
        // SAFETY: `c_path` is a valid NUL-terminated path string.
        let opened = unsafe {
            libc::open(
                c_path.as_ptr(),
                libc::O_RDONLY | libc::O_DIRECTORY | libc::O_CLOEXEC,
            )
        };
        if opened >= 0 {
            break opened;
        }
        let err = std::io::Error::last_os_error();
        if err.kind() == ErrorKind::Interrupted {
            continue;
        }
        return Err(PersistenceError::Io);
    };

    let sync_result = loop {
        // SAFETY: `fd` is a valid open directory descriptor.
        let rc = unsafe { libc::fsync(fd) };
        if rc == 0 {
            break Ok(());
        }
        let err = std::io::Error::last_os_error();
        if err.kind() == ErrorKind::Interrupted {
            continue;
        }
        break Err(PersistenceError::Io);
    };

    // SAFETY: `fd` is owned exclusively by this function and closed once.
    let close_rc = unsafe { libc::close(fd) };
    sync_result?;
    if close_rc != 0 {
        return Err(PersistenceError::Io);
    }
    Ok(())
}

#[cfg(not(unix))]
pub fn sync_parent_dir(_parent: &Path) -> Result<(), PersistenceError> {
    Ok(())
}

fn open_exclusive_temp(parent: &Path, leaf: &OsStr) -> Result<(PathBuf, File), PersistenceError> {
    let pid = std::process::id();
    for _ in 0..MAX_TEMP_ATTEMPTS {
        let seq = TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
        let mut name = leaf.to_os_string();
        name.push(format!(".tmp.{pid}.{seq}"));
        let candidate = parent.join(name);

        let mut opts = OpenOptions::new();
        opts.write(true).create_new(true);
        #[cfg(unix)]
        {
            opts.mode(0o600);
            opts.custom_flags(libc::O_NOFOLLOW | libc::O_CLOEXEC);
        }

        match opts.open(&candidate) {
            Ok(file) => return Ok((candidate, file)),
            Err(err) if err.kind() == ErrorKind::AlreadyExists => continue,
            Err(_) => return Err(PersistenceError::Io),
        }
    }
    Err(PersistenceError::Io)
}

fn open_read_only(path: &Path) -> Result<File, PersistenceError> {
    let mut opts = OpenOptions::new();
    opts.read(true);
    #[cfg(unix)]
    {
        opts.custom_flags(libc::O_NOFOLLOW | libc::O_CLOEXEC);
    }
    opts.open(path).map_err(|err| {
        if err.kind() == ErrorKind::NotFound {
            PersistenceError::NotFound
        } else {
            PersistenceError::Io
        }
    })
}

/// Reads a regular file safely with an upper byte bound and `O_NOFOLLOW` on Unix/Android.
pub fn read_bounded(path: &Path, max_bytes: usize) -> Result<Vec<u8>, PersistenceError> {
    validate_path(path)?;
    let file = open_read_only(path)?;
    let meta = file.metadata().map_err(|_| PersistenceError::Io)?;
    if !meta.is_file() {
        return Err(PersistenceError::Io);
    }
    if meta.len() > max_bytes as u64 {
        return Err(PersistenceError::LimitExceeded);
    }
    let capacity = usize::try_from(meta.len()).unwrap_or(0).min(max_bytes);
    let mut buf = Vec::with_capacity(capacity);
    let limit = (max_bytes as u64).saturating_add(1);
    file.take(limit)
        .read_to_end(&mut buf)
        .map_err(|_| PersistenceError::Io)?;
    if buf.len() > max_bytes {
        return Err(PersistenceError::LimitExceeded);
    }
    Ok(buf)
}

/// Reads `path` if present, or falls back to `<path>.bak` ONLY when `path` is absent
/// (recovering safely from a pre-migration `AtomicFile` interruption without masking corruption).
pub fn read_existing_or_bak(
    path: &Path,
    max_bytes: usize,
) -> Result<Option<Vec<u8>>, PersistenceError> {
    match read_bounded(path, max_bytes) {
        Ok(bytes) => Ok(Some(bytes)),
        Err(PersistenceError::NotFound) => match read_bounded(&backup_path(path), max_bytes) {
            Ok(bytes) => Ok(Some(bytes)),
            Err(PersistenceError::NotFound) => Ok(None),
            Err(err) => Err(err),
        },
        Err(err) => Err(err),
    }
}

/// Crash-safe atomic persistence:
/// 1. Creates parent directory if missing.
/// 2. Opens an exclusive temporary file in the same directory (`O_CREAT|O_EXCL|O_NOFOLLOW`, `0600`).
/// 3. Writes all bytes and calls `fsync(tmp_fd)`.
/// 4. Closes `tmp_fd` and atomically renames over `path`.
/// 5. Calls `fsync(parent_dir)`.
/// 6. Removes any legacy `.bak` sibling and re-syncs `parent_dir` if removed.
/// 7. Verifies on-disk readback equals `bytes`.
pub fn write_atomic_verified(path: &Path, bytes: &[u8]) -> Result<(), PersistenceError> {
    let (parent, leaf) = validate_path(path)?;
    if !parent.exists() {
        fs::create_dir_all(parent).map_err(|_| PersistenceError::Io)?;
        if let Some(grandparent) = parent.parent().filter(|p| !p.as_os_str().is_empty()) {
            let _ = sync_parent_dir(grandparent);
        }
    }

    let (tmp_path, mut tmp_file) = open_exclusive_temp(parent, leaf)?;
    let write_and_sync = (|| -> Result<(), PersistenceError> {
        tmp_file.write_all(bytes).map_err(|_| PersistenceError::Io)?;
        tmp_file.sync_all().map_err(|_| PersistenceError::Io)?;
        Ok(())
    })();

    drop(tmp_file);
    if let Err(err) = write_and_sync {
        let _ = fs::remove_file(&tmp_path);
        return Err(err);
    }

    if fs::rename(&tmp_path, path).is_err() {
        let _ = fs::remove_file(&tmp_path);
        return Err(PersistenceError::Io);
    }
    sync_parent_dir(parent)?;

    let bak = backup_path(path);
    match fs::remove_file(&bak) {
        Ok(()) => sync_parent_dir(parent)?,
        Err(err) if err.kind() == ErrorKind::NotFound => {}
        Err(_) => return Err(PersistenceError::Io),
    }

    let readback = read_bounded(path, bytes.len())?;
    if readback.as_slice() != bytes {
        return Err(PersistenceError::Io);
    }
    Ok(())
}

/// Removes `path` and any `<path>.bak` sibling, syncing the parent directory if anything changed.
pub fn remove_with_backup(path: &Path) -> Result<bool, PersistenceError> {
    let (parent, _) = validate_path(path)?;
    let mut removed_any = false;
    for candidate in [path.to_path_buf(), backup_path(path)] {
        match fs::remove_file(&candidate) {
            Ok(()) => removed_any = true,
            Err(err) if err.kind() == ErrorKind::NotFound => {}
            Err(_) => return Err(PersistenceError::Io),
        }
    }
    if removed_any {
        sync_parent_dir(parent)?;
    }
    Ok(removed_any)
}

/// Atomically archives a damaged primary or `.bak` file to `<leaf>.corrupt-<timestamp_ms>`,
/// deletes the damaged originals, syncs the parent directory, and returns the archived basename.
pub fn quarantine_and_reset(
    path: &Path,
    timestamp_ms: u64,
    max_bytes: usize,
) -> Result<String, PersistenceError> {
    let (parent, leaf) = validate_path(path)?;
    let leaf_str = leaf.to_str().ok_or(PersistenceError::InvalidUtf8)?;
    let bak = backup_path(path);

    let raw = match read_bounded(path, max_bytes) {
        Ok(bytes) => bytes,
        Err(PersistenceError::NotFound) => read_bounded(&bak, max_bytes)?,
        Err(err) => return Err(err),
    };

    let mut chosen_name = None;
    let mut chosen_path = None;
    for suffix in 0..MAX_QUARANTINE_ATTEMPTS {
        let candidate_name = if suffix == 0 {
            format!("{leaf_str}.corrupt-{timestamp_ms}")
        } else {
            format!("{leaf_str}.corrupt-{timestamp_ms}-{suffix}")
        };
        let candidate_path = parent.join(&candidate_name);
        if !candidate_path.exists() {
            chosen_name = Some(candidate_name);
            chosen_path = Some(candidate_path);
            break;
        }
    }
    let archived_name = chosen_name.ok_or(PersistenceError::Io)?;
    let archived_path = chosen_path.ok_or(PersistenceError::Io)?;

    write_atomic_verified(&archived_path, &raw)?;
    remove_with_backup(path)?;
    Ok(archived_name)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_test_dir(label: &str) -> PathBuf {
        let seq = TEMP_COUNTER.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_atomic_fs_test_{label}_{}_{seq}",
            std::process::id()
        ));
        fs::create_dir_all(&dir).expect("create temp test dir");
        dir
    }

    #[test]
    fn write_atomic_verified_replaces_and_cleans_legacy_bak() {
        let dir = temp_test_dir("replace");
        let target = dir.join("game_profiles.v1");
        let bak = backup_path(&target);
        fs::write(&bak, b"legacy-bak").expect("seed bak");

        write_atomic_verified(&target, b"payload-v1").expect("write v1");
        assert!(!bak.exists());
        assert_eq!(
            read_existing_or_bak(&target, 1024).expect("read v1"),
            Some(b"payload-v1".to_vec())
        );

        write_atomic_verified(&target, b"payload-v2-longer").expect("write v2");
        assert_eq!(
            read_existing_or_bak(&target, 1024).expect("read v2"),
            Some(b"payload-v2-longer".to_vec())
        );

        let leftover_temps: Vec<_> = fs::read_dir(&dir)
            .expect("read dir")
            .filter_map(Result::ok)
            .filter(|e| e.file_name().to_string_lossy().contains(".tmp."))
            .collect();
        assert!(leftover_temps.is_empty());

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn read_existing_or_bak_recovers_bak_when_primary_missing() {
        let dir = temp_test_dir("bak_fallback");
        let target = dir.join("game_profiles.v1");
        assert_eq!(read_existing_or_bak(&target, 1024).expect("empty"), None);

        let bak = backup_path(&target);
        fs::write(&bak, b"from-bak").expect("write bak");
        assert_eq!(
            read_existing_or_bak(&target, 1024).expect("read bak"),
            Some(b"from-bak".to_vec())
        );

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn quarantine_archives_and_removes_damaged_files() {
        let dir = temp_test_dir("quarantine");
        let target = dir.join("game_profiles.v1");
        let bak = backup_path(&target);
        fs::write(&target, b"corrupt-bytes").expect("write corrupt");
        fs::write(&bak, b"old-bak").expect("write bak");

        let archived = quarantine_and_reset(&target, 1700000000000, 1024).expect("quarantine");
        assert_eq!(archived, "game_profiles.v1.corrupt-1700000000000");
        assert!(!target.exists());
        assert!(!bak.exists());
        assert_eq!(
            fs::read(dir.join(&archived)).expect("read archive"),
            b"corrupt-bytes"
        );
        assert_eq!(
            quarantine_and_reset(&target, 1700000000001, 1024),
            Err(PersistenceError::NotFound)
        );

        let _ = fs::remove_dir_all(&dir);
    }
}
