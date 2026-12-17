use crate::adb::error::AdbError;
use crate::adb::session::AdbSession;
use crate::ipc::client::{
    clear_loopback_endpoint, probe_master_daemon, set_loopback_endpoint, DaemonProbeOwner,
};
use crate::ipc::loopback_auth::{encode_token_hex, generate_session_token};
use std::net::TcpListener;
use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

const SUPPORTED_DAEMON_ABIS: &[&str] = &["arm64-v8a", "armeabi-v7a", "x86_64", "x86"];
const READY_POLL_ATTEMPTS: usize = 12;
const READY_POLL_INTERVAL: Duration = Duration::from_millis(250);

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum DaemonOwnerState {
    Absent,
    Shell(String),
    Root(String),
    AccessDenied,
    Unverified,
}

/// Probes `@gamebooster_master_v1_<client_uid>` directly via Rust `ipc::client` (`SO_PEERCRED` + framing).
pub(crate) fn probe_daemon_status(client_uid: u32) -> DaemonOwnerState {
    let outcome = probe_master_daemon(client_uid);
    match outcome.owner {
        DaemonProbeOwner::Absent => DaemonOwnerState::Absent,
        DaemonProbeOwner::Shell => DaemonOwnerState::Shell(outcome.status),
        DaemonProbeOwner::Root => DaemonOwnerState::Root(outcome.status),
        DaemonProbeOwner::AccessDenied => DaemonOwnerState::AccessDenied,
        DaemonProbeOwner::Unverified => DaemonOwnerState::Unverified,
    }
}

/// Deploys (when needed), verifies SHA-256, launches detached as `UID 2000`, and confirms
/// readiness of `gb_masterd` over the already-authenticated persistent ADB session.
pub(crate) async fn deploy_and_start_daemon_via_adb(
    session: &Arc<AdbSession>,
    local_binary: &Path,
    abi: &str,
    expected_sha256: &str,
    in_native_lib_dir: bool,
    client_uid: u32,
) -> Result<String, AdbError> {
    if client_uid < 10_000 {
        return Err(AdbError::InvalidInput("invalid Android application UID"));
    }
    if !SUPPORTED_DAEMON_ABIS.contains(&abi) {
        return Err(AdbError::InvalidInput("unsupported daemon ABI"));
    }
    if expected_sha256.len() != 64 || !expected_sha256.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(AdbError::InvalidInput("invalid daemon SHA-256 digest"));
    }

    match probe_daemon_status(client_uid) {
        DaemonOwnerState::Shell(status) => return Ok(status),
        DaemonOwnerState::Root(_) => {
            return Err(AdbError::DaemonError(
                "existing daemon runs as ROOT; refusing ADB shell takeover".to_string(),
            ));
        }
        DaemonOwnerState::Absent
        | DaemonOwnerState::AccessDenied
        | DaemonOwnerState::Unverified => {}
    }

    let id_res = session
        .exec_shell_v2("id -u", Duration::from_secs(5), 256)
        .await?;
    if id_res.exit_code != 0 || id_res.stdout.trim() != "2000" {
        return Err(AdbError::AuthRejected);
    }

    let native_candidate = if in_native_lib_dir {
        local_binary.to_str()
    } else {
        None
    };

    let launch_target = if let Some(candidate) = native_candidate {
        let check_cmd = format!("sha256sum {}", shell_quote(candidate));
        let check = session
            .exec_shell_v2(&check_cmd, Duration::from_secs(10), 4_096)
            .await?;
        if check.exit_code == 0 && matches_sha256_output(&check.stdout, expected_sha256, candidate) {
            candidate.to_string()
        } else {
            stage_and_verify_via_sync(session, local_binary, abi, expected_sha256, client_uid)
                .await?
        }
    } else {
        stage_and_verify_via_sync(session, local_binary, abi, expected_sha256, client_uid).await?
    };

    if let Some(status) = check_existing_shell_daemon_or_cleanup(
        session,
        client_uid,
        expected_sha256,
    )
    .await?
    {
        return Ok(status);
    }

    let loopback_port = reserve_ephemeral_loopback_port()?;
    let token = generate_session_token()
        .map_err(|_| AdbError::DaemonError("could not generate IPC session token".to_string()))?;
    let token_hex = encode_token_hex(&token);
    set_loopback_endpoint(client_uid, loopback_port, token);

    let quoted_target = shell_quote(&launch_target);
    let quoted_token = shell_quote(&token_hex);
    let launch_cmd = format!(
        "if command -v setsid >/dev/null 2>&1; then \
         GB_IPC_TOKEN={quoted_token} setsid {quoted_target} --client-uid {client_uid} --ipc-port {loopback_port} </dev/null >/dev/null 2>&1 & \
         elif command -v nohup >/dev/null 2>&1; then \
         GB_IPC_TOKEN={quoted_token} nohup {quoted_target} --client-uid {client_uid} --ipc-port {loopback_port} </dev/null >/dev/null 2>&1 & \
         else \
         GB_IPC_TOKEN={quoted_token} {quoted_target} --client-uid {client_uid} --ipc-port {loopback_port} </dev/null >/dev/null 2>&1 & \
         fi; exit 0"
    );
    let started = session
        .exec_shell_v2(&launch_cmd, Duration::from_secs(10), 4_096)
        .await?;
    if started.exit_code != 0 {
        clear_loopback_endpoint();
        return Err(AdbError::DaemonError(
            "shell did not launch gb_masterd".to_string(),
        ));
    }

    for _ in 0..READY_POLL_ATTEMPTS {
        tokio::time::sleep(READY_POLL_INTERVAL).await;
        match probe_daemon_status(client_uid) {
            DaemonOwnerState::Shell(status) => return Ok(status),
            DaemonOwnerState::Absent => continue,
            DaemonOwnerState::Root(_) => {
                return Err(AdbError::DaemonError(
                    "existing daemon reports ROOT instead of shell 2000".to_string(),
                ));
            }
            DaemonOwnerState::AccessDenied => {
                return Err(AdbError::DaemonError(
                    "SELinux/Android denied access to daemon socket".to_string(),
                ));
            }
            DaemonOwnerState::Unverified => {
                return Err(AdbError::DaemonError(
                    "daemon responded with unverified identity".to_string(),
                ));
            }
        }
    }

    Err(AdbError::DaemonError(
        "ADB daemon did not confirm its identity on the authorized socket".to_string(),
    ))
}

async fn stage_and_verify_via_sync(
    session: &Arc<AdbSession>,
    local_binary: &Path,
    abi: &str,
    expected_sha256: &str,
    client_uid: u32,
) -> Result<String, AdbError> {
    let dir = format!("/data/local/tmp/gamebooster_adb_{client_uid}");
    let executable = format!("{dir}/gb_masterd_{abi}");
    let pending = format!("{dir}/.gb_masterd_{}.pending", &expected_sha256[..16]);

    let quoted_dir = shell_quote(&dir);
    let prep_cmd = format!(
        "umask 077 && test ! -L {quoted_dir} && mkdir -p {quoted_dir} && chmod 700 {quoted_dir}"
    );
    let prepared = session
        .exec_shell_v2(&prep_cmd, Duration::from_secs(10), 4_096)
        .await?;
    if prepared.exit_code != 0 {
        return Err(AdbError::DaemonError(
            "shell could not prepare private staging directory".to_string(),
        ));
    }

    session
        .sync_push_file(local_binary, &pending, Duration::from_secs(30))
        .await?;

    let quoted_pending = shell_quote(&pending);
    let stage_cmd = format!("chmod 700 {quoted_pending} && sha256sum {quoted_pending}");
    let staged = session
        .exec_shell_v2(&stage_cmd, Duration::from_secs(10), 4_096)
        .await?;
    if staged.exit_code != 0 || !matches_sha256_output(&staged.stdout, expected_sha256, &pending) {
        return Err(AdbError::DaemonError(
            "ADB sync transfer failed SHA-256 verification".to_string(),
        ));
    }

    let quoted_exec = shell_quote(&executable);
    let install_cmd = format!(
        "mv -f {quoted_pending} {quoted_exec} && chmod 700 {quoted_exec} && sha256sum {quoted_exec}"
    );
    let installed = session
        .exec_shell_v2(&install_cmd, Duration::from_secs(10), 4_096)
        .await?;
    if installed.exit_code != 0
        || !matches_sha256_output(&installed.stdout, expected_sha256, &executable)
    {
        return Err(AdbError::DaemonError(
            "could not verify installed daemon binary".to_string(),
        ));
    }

    Ok(executable)
}

fn reserve_ephemeral_loopback_port() -> Result<u16, AdbError> {
    let listener = TcpListener::bind("127.0.0.1:0")
        .map_err(|err| AdbError::DaemonError(format!("cannot allocate loopback port: {err}")))?;
    let port = listener
        .local_addr()
        .map_err(|err| AdbError::DaemonError(format!("cannot read loopback port: {err}")))?
        .port();
    drop(listener);
    if port < 1024 {
        return Err(AdbError::DaemonError("allocated invalid loopback port".to_string()));
    }
    Ok(port)
}

async fn check_existing_shell_daemon_or_cleanup(
    session: &Arc<AdbSession>,
    client_uid: u32,
    expected_sha256: &str,
) -> Result<Option<String>, AdbError> {
    match probe_daemon_status(client_uid) {
        DaemonOwnerState::Absent => Ok(None),
        DaemonOwnerState::Shell(status) => Ok(Some(status)),
        DaemonOwnerState::Root(_) => Err(AdbError::DaemonError(
            "existing daemon runs as ROOT; ADB shell cleanup will not touch it".to_string(),
        )),
        DaemonOwnerState::AccessDenied | DaemonOwnerState::Unverified => {
            terminate_exact_shell_daemon(session, client_uid, expected_sha256).await?;
            for _ in 0..10 {
                tokio::time::sleep(Duration::from_millis(100)).await;
                match probe_daemon_status(client_uid) {
                    DaemonOwnerState::Absent => return Ok(None),
                    DaemonOwnerState::Shell(status) => return Ok(Some(status)),
                    DaemonOwnerState::Root(_) => {
                        return Err(AdbError::DaemonError(
                            "ROOT daemon detected; refusing ADB shell takeover".to_string(),
                        ));
                    }
                    DaemonOwnerState::AccessDenied | DaemonOwnerState::Unverified => continue,
                }
            }
            Err(AdbError::DaemonError(
                "old daemon remains unverified after exact UID/hash cleanup; refusing duplicate launch".to_string(),
            ))
        }
    }
}

async fn terminate_exact_shell_daemon(
    session: &Arc<AdbSession>,
    client_uid: u32,
    expected_sha256: &str,
) -> Result<(), AdbError> {
    // Fail closed. A candidate must be UID 2000, carry this exact client UID in argv,
    // have the expected daemon executable name, and match the package-provided SHA-256.
    // The checks are repeated immediately before SIGTERM to reduce PID-reuse risk.
    const CLEANUP_SCRIPT: &str = r#"
expected_client_uid='@CLIENT_UID@'
expected_hash='@EXPECTED_HASH@'
matches_daemon() {
    proc_dir="$1"
    [ -r "$proc_dir/status" ] && [ -r "$proc_dir/cmdline" ] || return 1
    awk '$1 == "Uid:" { if ($2 == "2000" && $3 == "2000" && $4 == "2000" && $5 == "2000") ok=1 } END { exit !ok }' "$proc_dir/status" 2>/dev/null || return 1
    cmdline=$(tr '\000' ' ' < "$proc_dir/cmdline" 2>/dev/null) || return 1
    case "$cmdline" in
        *"/gb_masterd_"*" --client-uid $expected_client_uid "*) ;;
        *"/libgb_masterd.so"*" --client-uid $expected_client_uid "*) ;;
        *) return 1 ;;
    esac
    digest_line=$(sha256sum "$proc_dir/exe" 2>/dev/null) || return 1
    digest=${digest_line%% *}
    [ "$digest" = "$expected_hash" ]
}
found=0
for proc_dir in /proc/[0-9]*; do
    matches_daemon "$proc_dir" || continue
    pid=${proc_dir##*/}
    matches_daemon "$proc_dir" || continue
    kill -TERM "$pid" 2>/dev/null || continue
    found=1
done
[ "$found" = "1" ] || exit 41
sleep 0.2
for proc_dir in /proc/[0-9]*; do
    matches_daemon "$proc_dir" && exit 42
done
exit 0
"#;
    let script = CLEANUP_SCRIPT
        .replace("@CLIENT_UID@", &client_uid.to_string())
        .replace("@EXPECTED_HASH@", &expected_sha256.to_ascii_lowercase());
    let result = session
        .exec_shell_v2(&script, Duration::from_secs(5), 512)
        .await?;
    if result.exit_code != 0 {
        return Err(AdbError::DaemonError(match result.exit_code {
            41 => "no stale daemon matched the exact UID, client UID, and SHA-256; refusing broad process termination".to_string(),
            42 => "verified old daemon did not stop after SIGTERM".to_string(),
            _ => "could not safely verify or stop the old shell daemon".to_string(),
        }));
    }
    Ok(())
}

pub(crate) fn matches_sha256_output(output: &str, expected_hex: &str, path: &str) -> bool {
    let Some(line) = output.trim().lines().last().map(str::trim) else {
        return false;
    };
    if line.len() < 65 {
        return false;
    }
    let (digest, rest) = line.split_at(64);
    let clean_path = rest.trim_start().strip_prefix('*').unwrap_or(rest.trim_start());
    digest.eq_ignore_ascii_case(expected_hex) && clean_path == path
}

pub(crate) fn shell_quote(value: &str) -> String {
    let mut quoted = String::with_capacity(value.len() + 2);
    quoted.push('\'');
    for ch in value.chars() {
        if ch == '\'' {
            quoted.push_str("'\\''");
        } else {
            quoted.push(ch);
        }
    }
    quoted.push('\'');
    quoted
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_sha256sum_output_and_quoting() {
        let hex = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        let path = "/data/local/tmp/gamebooster_adb_10123/gb_masterd_arm64-v8a";
        assert!(matches_sha256_output(&format!("{hex}  {path}\n"), hex, path));
        assert!(matches_sha256_output(&format!("{hex} *{path}\n"), hex, path));
        assert!(!matches_sha256_output(&format!("{hex}  /tmp/other\n"), hex, path));
        assert_eq!(shell_quote("a'b"), "'a'\\''b'");
    }
}
