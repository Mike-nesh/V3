use crate::persistence::guard_registry::drain_expired_tickets;
use crate::persistence::journal_codec::KernelNodeBackupEntry;
use crate::persistence::journal_store::{
    decode_kernel_node_journal, encode_kernel_node_journal,
};
use crate::persistence::profile_store::get_profile;
use crate::persistence::transaction::{
    begin_rollback_plan, complete_rollback_transaction, is_root_key,
};
use std::path::Path;

#[cxx::bridge(namespace = "gb::persistence::rs")]
pub(crate) mod ffi {
    #[derive(Clone, Debug, Default, PartialEq, Eq)]
    struct KernelNodeBackupData {
        path: String,
        canonical_path: String,
        original: String,
        applied: String,
    }

    #[derive(Clone, Debug, Default, PartialEq, Eq)]
    struct KernelNodeLoadResult {
        ok: bool,
        entries: Vec<KernelNodeBackupData>,
    }

    #[derive(Clone, Debug, Default, PartialEq)]
    struct NativeGameProfileData {
        ok: bool,
        found: bool,
        package_name: String,
        display_name: String,
        has_target_fps: bool,
        target_fps: u16,
        has_refresh_rate: bool,
        refresh_rate_hz: f32,
        preferred_resolution: String,
        thermal_mode: u8,
        preferred_dns: String,
        dnd_enabled: bool,
        game_mode: u8,
    }

    #[derive(Clone, Debug, Default, PartialEq, Eq)]
    struct EmergencyRollbackStepData {
        step_kind: u8,
        is_root: bool,
        key: String,
        before: String,
        requested: String,
        boot: i32,
    }

    #[derive(Clone, Debug, Default, PartialEq, Eq)]
    struct EmergencyRollbackPlanData {
        ok: bool,
        generation: u64,
        tx_state: u8,
        steps: Vec<EmergencyRollbackStepData>,
    }

    #[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
    struct GuardExpirySummary {
        ok: bool,
        expired_count: usize,
        remaining_count: usize,
    }

    extern "Rust" {
        fn encode_kernel_node_journal_bytes(entries: &[KernelNodeBackupData]) -> Vec<u8>;
        fn decode_kernel_node_journal_bytes(raw: &[u8]) -> KernelNodeLoadResult;
        fn read_profile_for_package(
            store_path: &str,
            package_name: &str,
        ) -> NativeGameProfileData;
        fn load_emergency_rollback_plan(
            journal_path: &str,
            current_boot: i32,
        ) -> EmergencyRollbackPlanData;
        fn complete_emergency_rollback(
            journal_path: &str,
            resolved_keys: &[String],
        ) -> bool;
        fn check_expired_guard_tickets(
            guard_path: &str,
            now_mono_ms: i64,
            current_boot: i32,
        ) -> GuardExpirySummary;
    }
}

fn encode_kernel_node_journal_bytes(entries: &[ffi::KernelNodeBackupData]) -> Vec<u8> {
    let owned: Vec<KernelNodeBackupEntry> = entries
        .iter()
        .map(|e| KernelNodeBackupEntry {
            path: e.path.clone(),
            canonical_path: e.canonical_path.clone(),
            original: e.original.clone(),
            applied: e.applied.clone(),
        })
        .collect();
    encode_kernel_node_journal(&owned).unwrap_or_default()
}

fn decode_kernel_node_journal_bytes(raw: &[u8]) -> ffi::KernelNodeLoadResult {
    let Ok(entries) = decode_kernel_node_journal(raw) else {
        return ffi::KernelNodeLoadResult::default();
    };
    ffi::KernelNodeLoadResult {
        ok: true,
        entries: entries
            .into_iter()
            .map(|e| ffi::KernelNodeBackupData {
                path: e.path,
                canonical_path: e.canonical_path,
                original: e.original,
                applied: e.applied,
            })
            .collect(),
    }
}

fn read_profile_for_package(
    store_path: &str,
    package_name: &str,
) -> ffi::NativeGameProfileData {
    if store_path.is_empty() || package_name.is_empty() {
        return ffi::NativeGameProfileData::default();
    }
    match get_profile(Path::new(store_path), package_name) {
        Ok(Some(profile)) => ffi::NativeGameProfileData {
            ok: true,
            found: true,
            package_name: profile.package_name,
            display_name: profile.display_name,
            has_target_fps: profile.target_fps.is_some(),
            target_fps: profile.target_fps.unwrap_or(0),
            has_refresh_rate: profile.preferred_refresh_rate_hz.is_some(),
            refresh_rate_hz: profile.preferred_refresh_rate_hz.unwrap_or(0.0),
            preferred_resolution: profile.preferred_resolution.unwrap_or_default(),
            thermal_mode: profile.thermal_mode as u8,
            preferred_dns: profile.preferred_dns.unwrap_or_default(),
            dnd_enabled: profile.do_not_disturb_enabled,
            game_mode: profile.game_mode as u8,
        },
        Ok(None) => ffi::NativeGameProfileData {
            ok: true,
            found: false,
            ..ffi::NativeGameProfileData::default()
        },
        Err(_) => ffi::NativeGameProfileData::default(),
    }
}

fn load_emergency_rollback_plan(
    journal_path: &str,
    current_boot: i32,
) -> ffi::EmergencyRollbackPlanData {
    if journal_path.is_empty() {
        return ffi::EmergencyRollbackPlanData::default();
    }
    let Ok(plan) = begin_rollback_plan(Path::new(journal_path), current_boot, None) else {
        return ffi::EmergencyRollbackPlanData::default();
    };
    ffi::EmergencyRollbackPlanData {
        ok: true,
        generation: plan.generation,
        tx_state: plan.tx_state as u8,
        steps: plan
            .steps
            .into_iter()
            .map(|step| ffi::EmergencyRollbackStepData {
                step_kind: step.kind as u8,
                is_root: is_root_key(&step.entry.key),
                key: step.entry.key,
                before: step.entry.before,
                requested: step.entry.requested,
                boot: step.entry.boot,
            })
            .collect(),
    }
}

fn complete_emergency_rollback(journal_path: &str, resolved_keys: &[String]) -> bool {
    if journal_path.is_empty() {
        return false;
    }
    let refs: Vec<&str> = resolved_keys.iter().map(String::as_str).collect();
    complete_rollback_transaction(Path::new(journal_path), &refs, None).is_ok()
}

fn check_expired_guard_tickets(
    guard_path: &str,
    now_mono_ms: i64,
    current_boot: i32,
) -> ffi::GuardExpirySummary {
    if guard_path.is_empty() {
        return ffi::GuardExpirySummary::default();
    }
    let Ok((expired, remaining)) =
        drain_expired_tickets(Path::new(guard_path), now_mono_ms, current_boot)
    else {
        return ffi::GuardExpirySummary::default();
    };
    ffi::GuardExpirySummary {
        ok: true,
        expired_count: expired.len(),
        remaining_count: remaining.len(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cxx_kernel_node_journal_bytes_roundtrip_and_crc_reject() {
        let entries = vec![ffi::KernelNodeBackupData {
            path: "/proc/sys/vm/swappiness".to_string(),
            canonical_path: "/proc/sys/vm/swappiness".to_string(),
            original: "60".to_string(),
            applied: "10".to_string(),
        }];
        let mut encoded = encode_kernel_node_journal_bytes(&entries);
        assert!(!encoded.is_empty());

        let decoded = decode_kernel_node_journal_bytes(&encoded);
        assert!(decoded.ok);
        assert_eq!(decoded.entries, entries);

        encoded[8] ^= 0xFF;
        let bad = decode_kernel_node_journal_bytes(&encoded);
        assert!(!bad.ok);
        assert!(bad.entries.is_empty());
    }
}
