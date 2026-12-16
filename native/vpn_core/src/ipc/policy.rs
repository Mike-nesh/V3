use crate::ipc::protocol::{
    GBMD_REQUEST_FLAG, MAX_DEFAULT_PAYLOAD_BYTES, MAX_SUBSYSTEM_ID, MAX_VIP_PROOF_PAYLOAD_BYTES,
    MAX_VPN_METRICS_PAYLOAD_BYTES, MIN_SUBSYSTEM_ID, ROOT_UID, SHELL_UID,
};

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NativePrivilege {
    Unprivileged = 0,
    AdbShell = 1,
    Root = 2,
}

impl NativePrivilege {
    #[inline]
    pub const fn from_effective_uid(uid: u32) -> Self {
        match uid {
            ROOT_UID => Self::Root,
            SHELL_UID => Self::AdbShell,
            _ => Self::Unprivileged,
        }
    }

    #[inline]
    pub const fn from_u8(value: u8) -> Self {
        match value {
            1 => Self::AdbShell,
            2 => Self::Root,
            _ => Self::Unprivileged,
        }
    }
}

#[repr(u16)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubsystemId {
    Cpu = 1,
    Io = 2,
    Power = 3,
    Memory = 4,
    VirtualMemory = 5,
    Freezer = 6,
    Input = 7,
    Graphics = 8,
    Network = 9,
    Audio = 10,
    Telemetry = 11,
    Adaptive = 12,
    Isolation = 13,
    Kernel = 14,
    Modem = 15,
    TrustedExecution = 16,
    Hypervisor = 17,
}

impl SubsystemId {
    #[inline]
    pub const fn from_u16(value: u16) -> Option<Self> {
        match value {
            1 => Some(Self::Cpu),
            2 => Some(Self::Io),
            3 => Some(Self::Power),
            4 => Some(Self::Memory),
            5 => Some(Self::VirtualMemory),
            6 => Some(Self::Freezer),
            7 => Some(Self::Input),
            8 => Some(Self::Graphics),
            9 => Some(Self::Network),
            10 => Some(Self::Audio),
            11 => Some(Self::Telemetry),
            12 => Some(Self::Adaptive),
            13 => Some(Self::Isolation),
            14 => Some(Self::Kernel),
            15 => Some(Self::Modem),
            16 => Some(Self::TrustedExecution),
            17 => Some(Self::Hypervisor),
            _ => None,
        }
    }

    #[inline]
    pub const fn as_u16(self) -> u16 {
        self as u16
    }
}

#[repr(u16)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubsystemOpcode {
    ReadDiagnostics = 1,
    ApplyTuning = 2,
    RestoreTuning = 3,
    SessionStart = 4,
    SessionStop = 5,
    Query = 6,
    Control = 7,
    PublishVpnMetrics = 8,
    SyncVipProof = 9,
}

impl SubsystemOpcode {
    #[inline]
    pub const fn from_u16(value: u16) -> Option<Self> {
        match value {
            1 => Some(Self::ReadDiagnostics),
            2 => Some(Self::ApplyTuning),
            3 => Some(Self::RestoreTuning),
            4 => Some(Self::SessionStart),
            5 => Some(Self::SessionStop),
            6 => Some(Self::Query),
            7 => Some(Self::Control),
            8 => Some(Self::PublishVpnMetrics),
            9 => Some(Self::SyncVipProof),
            _ => None,
        }
    }

    #[inline]
    pub const fn as_u16(self) -> u16 {
        self as u16
    }
}

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubsystemCommandStatus {
    Ok = 0,
    InvalidRequest = 1,
    UnknownSubsystem = 2,
    UnknownOperation = 3,
    InsufficientPrivilege = 4,
    CapabilityUnavailable = 5,
    InternalFailure = 6,
    VipRequired = 7,
}

impl SubsystemCommandStatus {
    #[inline]
    pub const fn as_u8(self) -> u8 {
        self as u8
    }

    #[inline]
    #[allow(dead_code)]
    pub const fn label(self) -> &'static str {
        match self {
            Self::Ok => "ok",
            Self::InvalidRequest => "invalid-request",
            Self::UnknownSubsystem => "unknown-subsystem",
            Self::UnknownOperation => "unknown-operation",
            Self::InsufficientPrivilege => "insufficient-privilege",
            Self::CapabilityUnavailable => "capability-unavailable",
            Self::InternalFailure => "internal-failure",
            Self::VipRequired => "vip-required",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SubsystemCommandContext {
    pub daemon_privilege: NativePrivilege,
    pub subsystem_id: u16,
    pub opcode: u16,
    pub flags: u8,
    pub payload_bytes: usize,
    pub registered: bool,
    pub initialized: bool,
    pub supported: bool,
    pub vip_active: bool,
}

#[inline]
pub const fn max_payload_bytes_for_opcode(opcode: u16) -> usize {
    if opcode == SubsystemOpcode::PublishVpnMetrics as u16 {
        MAX_VPN_METRICS_PAYLOAD_BYTES
    } else if opcode == SubsystemOpcode::SyncVipProof as u16 {
        MAX_VIP_PROOF_PAYLOAD_BYTES
    } else {
        MAX_DEFAULT_PAYLOAD_BYTES
    }
}

#[inline]
pub const fn may_inspect_from_adb(subsystem: SubsystemId) -> bool {
    !matches!(
        subsystem,
        SubsystemId::TrustedExecution | SubsystemId::Hypervisor
    )
}

/// Defines which commands across the 17 subsystems require an active, Rust-verified VIP lease.
/// Emergency rollback (`RestoreTuning`), `SessionStop`, diagnostics (`ReadDiagnostics`, `Query`),
/// VPN telemetry (`PublishVpnMetrics`), and proof handover (`SyncVipProof`) are NEVER VIP-blocked.
#[inline]
pub const fn requires_vip_for_command(subsystem_id: u16, opcode: u16) -> bool {
    match SubsystemOpcode::from_u16(opcode) {
        Some(SubsystemOpcode::SessionStart) => subsystem_id == 0,
        Some(SubsystemOpcode::ApplyTuning) | Some(SubsystemOpcode::Control) => {
            subsystem_id >= MIN_SUBSYSTEM_ID && subsystem_id <= MAX_SUBSYSTEM_ID
        }
        _ => false,
    }
}

/// Validates request envelope, daemon privilege, and Rust VIP gate before acquiring subsystem locks.
pub const fn validate_request_envelope(
    daemon_privilege: NativePrivilege,
    subsystem_id: u16,
    opcode: u16,
    flags: u8,
    payload_bytes: usize,
    vip_active: bool,
) -> SubsystemCommandStatus {
    let max_payload = max_payload_bytes_for_opcode(opcode);
    if flags != GBMD_REQUEST_FLAG || payload_bytes > max_payload {
        return SubsystemCommandStatus::InvalidRequest;
    }

    if !matches!(
        daemon_privilege,
        NativePrivilege::Root | NativePrivilege::AdbShell
    ) {
        return SubsystemCommandStatus::InsufficientPrivilege;
    }

    match SubsystemOpcode::from_u16(opcode) {
        Some(SubsystemOpcode::SessionStart) => {
            if subsystem_id != 0 || payload_bytes == 0 {
                SubsystemCommandStatus::InvalidRequest
            } else if !vip_active {
                SubsystemCommandStatus::VipRequired
            } else {
                SubsystemCommandStatus::Ok
            }
        }
        Some(SubsystemOpcode::SessionStop) => {
            if subsystem_id != 0 || payload_bytes != 0 {
                SubsystemCommandStatus::InvalidRequest
            } else {
                SubsystemCommandStatus::Ok
            }
        }
        Some(SubsystemOpcode::SyncVipProof) => {
            if subsystem_id != 0 || payload_bytes == 0 {
                SubsystemCommandStatus::InvalidRequest
            } else {
                SubsystemCommandStatus::Ok
            }
        }
        other_op => {
            if subsystem_id < MIN_SUBSYSTEM_ID || subsystem_id > MAX_SUBSYSTEM_ID {
                return SubsystemCommandStatus::UnknownSubsystem;
            }
            let Some(subsystem) = SubsystemId::from_u16(subsystem_id) else {
                return SubsystemCommandStatus::UnknownSubsystem;
            };
            let Some(op) = other_op else {
                return SubsystemCommandStatus::UnknownOperation;
            };
            match op {
                SubsystemOpcode::PublishVpnMetrics => {
                    if matches!(subsystem, SubsystemId::Network) && payload_bytes > 0 {
                        SubsystemCommandStatus::Ok
                    } else {
                        SubsystemCommandStatus::InvalidRequest
                    }
                }
                SubsystemOpcode::ReadDiagnostics => {
                    if payload_bytes != 0 {
                        SubsystemCommandStatus::InvalidRequest
                    } else if matches!(daemon_privilege, NativePrivilege::AdbShell)
                        && !may_inspect_from_adb(subsystem)
                    {
                        SubsystemCommandStatus::InsufficientPrivilege
                    } else {
                        SubsystemCommandStatus::Ok
                    }
                }
                SubsystemOpcode::ApplyTuning => {
                    if payload_bytes == 0 {
                        SubsystemCommandStatus::InvalidRequest
                    } else if !matches!(daemon_privilege, NativePrivilege::Root)
                        && !matches!(subsystem, SubsystemId::Adaptive)
                    {
                        SubsystemCommandStatus::InsufficientPrivilege
                    } else if !vip_active {
                        SubsystemCommandStatus::VipRequired
                    } else {
                        SubsystemCommandStatus::Ok
                    }
                }
                SubsystemOpcode::RestoreTuning => {
                    if payload_bytes != 0 {
                        SubsystemCommandStatus::InvalidRequest
                    } else if !matches!(daemon_privilege, NativePrivilege::Root)
                        && !matches!(subsystem, SubsystemId::Adaptive)
                    {
                        SubsystemCommandStatus::InsufficientPrivilege
                    } else {
                        SubsystemCommandStatus::Ok
                    }
                }
                SubsystemOpcode::Query => {
                    if !matches!(daemon_privilege, NativePrivilege::Root)
                        && !may_inspect_from_adb(subsystem)
                    {
                        SubsystemCommandStatus::InsufficientPrivilege
                    } else {
                        SubsystemCommandStatus::Ok
                    }
                }
                SubsystemOpcode::Control => {
                    if payload_bytes == 0 {
                        SubsystemCommandStatus::InvalidRequest
                    } else if !matches!(daemon_privilege, NativePrivilege::Root) {
                        SubsystemCommandStatus::InsufficientPrivilege
                    } else if !vip_active {
                        SubsystemCommandStatus::VipRequired
                    } else {
                        SubsystemCommandStatus::Ok
                    }
                }
                SubsystemOpcode::SessionStart
                | SubsystemOpcode::SessionStop
                | SubsystemOpcode::SyncVipProof => SubsystemCommandStatus::Ok,
            }
        }
    }
}

/// Complete command policy evaluation including VIP status and target subsystem readiness.
pub const fn evaluate_command(ctx: SubsystemCommandContext) -> SubsystemCommandStatus {
    let precheck = validate_request_envelope(
        ctx.daemon_privilege,
        ctx.subsystem_id,
        ctx.opcode,
        ctx.flags,
        ctx.payload_bytes,
        ctx.vip_active,
    );
    if !matches!(precheck, SubsystemCommandStatus::Ok) {
        return precheck;
    }
    if ctx.opcode == SubsystemOpcode::SessionStart as u16
        || ctx.opcode == SubsystemOpcode::SessionStop as u16
        || ctx.opcode == SubsystemOpcode::SyncVipProof as u16
    {
        return SubsystemCommandStatus::Ok;
    }
    if !ctx.registered || !ctx.initialized || !ctx.supported {
        return SubsystemCommandStatus::CapabilityUnavailable;
    }
    SubsystemCommandStatus::Ok
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn adb_cannot_inspect_tee_or_hypervisor_or_run_root_tuning() {
        let base = SubsystemCommandContext {
            daemon_privilege: NativePrivilege::AdbShell,
            subsystem_id: SubsystemId::TrustedExecution.as_u16(),
            opcode: SubsystemOpcode::ReadDiagnostics.as_u16(),
            flags: 0,
            payload_bytes: 0,
            registered: true,
            initialized: true,
            supported: true,
            vip_active: true,
        };
        assert_eq!(
            evaluate_command(base),
            SubsystemCommandStatus::InsufficientPrivilege
        );

        let adaptive_tune = SubsystemCommandContext {
            subsystem_id: SubsystemId::Adaptive.as_u16(),
            opcode: SubsystemOpcode::ApplyTuning.as_u16(),
            payload_bytes: 9,
            ..base
        };
        assert_eq!(evaluate_command(adaptive_tune), SubsystemCommandStatus::Ok);

        let adaptive_no_vip = SubsystemCommandContext {
            vip_active: false,
            ..adaptive_tune
        };
        assert_eq!(
            evaluate_command(adaptive_no_vip),
            SubsystemCommandStatus::VipRequired
        );

        let cpu_tune = SubsystemCommandContext {
            subsystem_id: SubsystemId::Cpu.as_u16(),
            ..adaptive_tune
        };
        assert_eq!(
            evaluate_command(cpu_tune),
            SubsystemCommandStatus::InsufficientPrivilege
        );
    }

    #[test]
    fn vip_gate_blocks_tuning_and_control_across_all_17_subsystems_while_allowing_restore() {
        for id in MIN_SUBSYSTEM_ID..=MAX_SUBSYSTEM_ID {
            let apply_no_vip = SubsystemCommandContext {
                daemon_privilege: NativePrivilege::Root,
                subsystem_id: id,
                opcode: SubsystemOpcode::ApplyTuning.as_u16(),
                flags: 0,
                payload_bytes: 12,
                registered: true,
                initialized: true,
                supported: true,
                vip_active: false,
            };
            assert_eq!(
                evaluate_command(apply_no_vip),
                SubsystemCommandStatus::VipRequired
            );

            let apply_with_vip = SubsystemCommandContext {
                vip_active: true,
                ..apply_no_vip
            };
            assert_eq!(evaluate_command(apply_with_vip), SubsystemCommandStatus::Ok);

            let control_no_vip = SubsystemCommandContext {
                opcode: SubsystemOpcode::Control.as_u16(),
                ..apply_no_vip
            };
            assert_eq!(
                evaluate_command(control_no_vip),
                SubsystemCommandStatus::VipRequired
            );

            // Rollback and diagnostics must ALWAYS succeed without VIP.
            let restore_no_vip = SubsystemCommandContext {
                opcode: SubsystemOpcode::RestoreTuning.as_u16(),
                payload_bytes: 0,
                ..apply_no_vip
            };
            assert_eq!(evaluate_command(restore_no_vip), SubsystemCommandStatus::Ok);

            let diag_no_vip = SubsystemCommandContext {
                opcode: SubsystemOpcode::ReadDiagnostics.as_u16(),
                payload_bytes: 0,
                ..apply_no_vip
            };
            assert_eq!(evaluate_command(diag_no_vip), SubsystemCommandStatus::Ok);
        }

        // SessionStart requires VIP; SessionStop and SyncVipProof do not.
        assert_eq!(
            validate_request_envelope(
                NativePrivilege::Root,
                0,
                SubsystemOpcode::SessionStart.as_u16(),
                0,
                16,
                false
            ),
            SubsystemCommandStatus::VipRequired
        );
        assert_eq!(
            validate_request_envelope(
                NativePrivilege::Root,
                0,
                SubsystemOpcode::SessionStop.as_u16(),
                0,
                0,
                false
            ),
            SubsystemCommandStatus::Ok
        );
        assert_eq!(
            validate_request_envelope(
                NativePrivilege::Root,
                0,
                SubsystemOpcode::SyncVipProof.as_u16(),
                0,
                128,
                false
            ),
            SubsystemCommandStatus::Ok
        );
    }

    #[test]
    fn vpn_metrics_allows_up_to_512_bytes_on_network_subsystem_only() {
        let ok = SubsystemCommandContext {
            daemon_privilege: NativePrivilege::AdbShell,
            subsystem_id: SubsystemId::Network.as_u16(),
            opcode: SubsystemOpcode::PublishVpnMetrics.as_u16(),
            flags: 0,
            payload_bytes: MAX_VPN_METRICS_PAYLOAD_BYTES,
            registered: true,
            initialized: true,
            supported: true,
            vip_active: false,
        };
        assert_eq!(evaluate_command(ok), SubsystemCommandStatus::Ok);

        let wrong_subsys = SubsystemCommandContext {
            subsystem_id: SubsystemId::Cpu.as_u16(),
            ..ok
        };
        assert_eq!(
            evaluate_command(wrong_subsys),
            SubsystemCommandStatus::InvalidRequest
        );

        let too_large = SubsystemCommandContext {
            payload_bytes: MAX_VPN_METRICS_PAYLOAD_BYTES + 1,
            ..ok
        };
        assert_eq!(
            evaluate_command(too_large),
            SubsystemCommandStatus::InvalidRequest
        );
    }

    #[test]
    fn unprivileged_daemon_is_always_denied() {
        let ctx = SubsystemCommandContext {
            daemon_privilege: NativePrivilege::Unprivileged,
            subsystem_id: SubsystemId::Telemetry.as_u16(),
            opcode: SubsystemOpcode::ReadDiagnostics.as_u16(),
            flags: 0,
            payload_bytes: 0,
            registered: true,
            initialized: true,
            supported: true,
            vip_active: true,
        };
        assert_eq!(
            evaluate_command(ctx),
            SubsystemCommandStatus::InsufficientPrivilege
        );
    }
}
