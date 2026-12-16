use crate::ipc::policy::requires_vip_for_command;
use crate::security::vip_engine::global_vip;

#[cxx::bridge(namespace = "gb::security::rs")]
pub(crate) mod ffi {
    extern "Rust" {
        fn ingest_vip_proof_envelope(wire: &[u8]) -> bool;
        fn is_vip_active_now() -> bool;
        fn vip_remaining_millis_now() -> i64;
        fn requires_vip_for_subsystem_command(subsystem_id: u16, opcode: u16) -> bool;
    }
}

fn ingest_vip_proof_envelope(wire: &[u8]) -> bool {
    global_vip().ingest_daemon_proof_wire(wire).unwrap_or(false)
}

fn is_vip_active_now() -> bool {
    global_vip().is_vip_unlocked_now()
}

fn vip_remaining_millis_now() -> i64 {
    global_vip().vip_remaining_millis_now()
}

fn requires_vip_for_subsystem_command(subsystem_id: u16, opcode: u16) -> bool {
    requires_vip_for_command(subsystem_id, opcode)
}
