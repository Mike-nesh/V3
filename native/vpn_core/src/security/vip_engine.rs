use crate::security::build_secrets;
use crate::security::receipt::{
    decode_spki_b64, verify_signed_receipt, ReceiptError, VerifiedReceipt,
};
use crate::security::vault::{
    load_clock_record, load_receipt_record, save_clock_record, save_receipt_record,
    PersistedClockRecord, PersistedReceiptRecord, VaultError, VAULT_KEK_LEN,
};
use crate::time::clock::{
    boottime_millis, global_clock, kernel_boot_id, TrustedTimeReading,
};
use std::path::PathBuf;
use std::sync::{Mutex, OnceLock};
use zeroize::Zeroizing;

pub const REWARD_INCREMENT_MS: i64 = 2 * 60 * 60 * 1_000; // 2 hours
pub const MAX_STACKED_MS: i64 = 24 * 60 * 60 * 1_000; // 24 hours
pub const MIN_COOLDOWN_BETWEEN_ADS_MS: i64 = 30 * 1_000; // 30 seconds
pub const MAX_ADS_PER_DAY: i32 = 12;
pub const MILLIS_PER_DAY: i64 = 24 * 60 * 60 * 1_000;
pub const MAX_ANCHOR_AGE_MS: i64 = 365 * 24 * 3_600 * 1_000;
pub const CLOCK_PERSIST_INTERVAL_MS: i64 = 60_000;

pub const VIP_PROOF_WIRE_MAGIC: &[u8; 4] = b"GBVP";
pub const VIP_PROOF_WIRE_VERSION: u8 = 1;
pub const MAX_VIP_PROOF_WIRE_BYTES: usize = 8_192;

pub const VIP_STATUS_INACTIVE: i64 = 0;
pub const VIP_STATUS_ACTIVE: i64 = 1;
pub const VIP_STATUS_EXPIRED: i64 = 2;

pub const VIP_FLAG_UNLOCKED: i64 = 1 << 0;
pub const VIP_FLAG_CLOCK_TRUSTED: i64 = 1 << 1;
pub const VIP_FLAG_HAS_RECORD: i64 = 1 << 2;
pub const VIP_FLAG_ANCHOR_VALID: i64 = 1 << 3;
pub const VIP_FLAG_CLOCK_TAMPERED: i64 = 1 << 4;

pub const VIP_MSG_CONNECT_TO_CHECK: i64 = 0;
pub const VIP_MSG_PENDING_CONFIRMATION: i64 = 1;
pub const VIP_MSG_REBOOT_RESYNC_REQUIRED: i64 = 2;
pub const VIP_MSG_ACTIVE: i64 = 3;
pub const VIP_MSG_EXPIRED: i64 = 4;
pub const VIP_MSG_INACTIVE: i64 = 5;
pub const VIP_MSG_CLOCK_TAMPERED: i64 = 6;

pub const GRANT_ALLOWED: i64 = 0;
pub const GRANT_DENIED_MAX_REACHED: i64 = 1;
pub const GRANT_DENIED_COOLDOWN: i64 = 2;
pub const GRANT_DENIED_DAILY_LIMIT: i64 = 3;
pub const GRANT_DENIED_UNTRUSTED_CLOCK: i64 = 4;
pub const GRANT_DENIED_GAME_SESSION_ACTIVE: i64 = 5;
pub const GRANT_DENIED_PENDING_REWARD: i64 = 6;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VipEngineError {
    NotInitialized,
    InvalidInput,
    MissingPublicKey,
    InvalidReceipt(ReceiptError),
    Vault(VaultError),
    LockPoisoned,
}

impl VipEngineError {
    pub const fn code(self) -> i32 {
        match self {
            Self::InvalidInput => -1,
            Self::NotInitialized => -2,
            Self::MissingPublicKey => -3,
            Self::InvalidReceipt(ReceiptError::InvalidSignature) => -4,
            Self::InvalidReceipt(ReceiptError::IdentityMismatch) => -5,
            Self::InvalidReceipt(ReceiptError::ResponseTimeout) => -6,
            Self::InvalidReceipt(ReceiptError::PolicyViolation) => -7,
            Self::InvalidReceipt(ReceiptError::InvalidEncoding) => -8,
            Self::InvalidReceipt(ReceiptError::MalformedJson) => -9,
            Self::InvalidReceipt(_) => -10,
            Self::Vault(VaultError::CryptoFailure) => -11,
            Self::Vault(VaultError::Corrupt) => -12,
            Self::Vault(_) => -13,
            Self::LockPoisoned => -14,
        }
    }
}

#[derive(Debug, Clone)]
pub struct ActiveVipRecord {
    pub receipt: VerifiedReceipt,
    pub anchor_boottime_ms: i64,
    pub boot_id: String,
    pub sub_sha256: String,
    pub nonce: String,
    pub raw_payload_b64: String,
    pub raw_signature_b64: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct VipStateEvaluation {
    pub status_code: i64,
    pub expires_at_ms: i64,
    pub remaining_ms: i64,
    pub total_ads: i32,
    pub ads_today: i32,
    pub max_ads_per_day: i32,
    pub cooldown_remaining_secs: i32,
    pub flags: i64,
    pub message_code: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct VipGrantDecision {
    pub verdict_code: i64,
    pub primary_value_ms: i64,
    pub added_ms: i64,
    pub updated_ads_today: i32,
    pub current_day_index: i64,
    pub max_ads_per_day: i32,
}

#[derive(Default)]
struct VipEngineState {
    vault_dir: Option<PathBuf>,
    vault_kek: Option<Zeroizing<[u8; VAULT_KEK_LEN]>>,
    debug_spki_override: Option<Zeroizing<Vec<u8>>>,
    active: Option<ActiveVipRecord>,
    last_known_now_ms: i64,
    last_persisted_now_ms: i64,
}

#[derive(Default)]
pub struct VipEngine {
    state: Mutex<VipEngineState>,
}

static GLOBAL_VIP: OnceLock<VipEngine> = OnceLock::new();

pub fn global_vip() -> &'static VipEngine {
    GLOBAL_VIP.get_or_init(VipEngine::default)
}

fn push_u16_lp(out: &mut Vec<u8>, bytes: &[u8], max_len: usize) -> Result<(), VipEngineError> {
    if bytes.is_empty() || bytes.len() > max_len {
        return Err(VipEngineError::InvalidInput);
    }
    let len = u16::try_from(bytes.len()).map_err(|_| VipEngineError::InvalidInput)?;
    out.extend_from_slice(&len.to_le_bytes());
    out.extend_from_slice(bytes);
    Ok(())
}

fn take_u16_lp<'a>(
    data: &'a [u8],
    cursor: &mut usize,
    max_len: usize,
) -> Result<&'a str, VipEngineError> {
    if *cursor + 2 > data.len() {
        return Err(VipEngineError::InvalidInput);
    }
    let len = u16::from_le_bytes([data[*cursor], data[*cursor + 1]]) as usize;
    *cursor += 2;
    if len == 0 || len > max_len {
        return Err(VipEngineError::InvalidInput);
    }
    let end = cursor
        .checked_add(len)
        .ok_or(VipEngineError::InvalidInput)?;
    if end > data.len() {
        return Err(VipEngineError::InvalidInput);
    }
    let slice = &data[*cursor..end];
    *cursor = end;
    std::str::from_utf8(slice).map_err(|_| VipEngineError::InvalidInput)
}

pub fn encode_vip_proof_wire(record: &ActiveVipRecord) -> Result<Vec<u8>, VipEngineError> {
    if record.anchor_boottime_ms < 0 {
        return Err(VipEngineError::InvalidInput);
    }
    let mut wire = Vec::with_capacity(
        4 + 1
            + 8
            + 2
            + record.boot_id.len()
            + 2
            + record.sub_sha256.len()
            + 2
            + record.nonce.len()
            + 2
            + record.raw_payload_b64.len()
            + 2
            + record.raw_signature_b64.len(),
    );
    wire.extend_from_slice(VIP_PROOF_WIRE_MAGIC);
    wire.push(VIP_PROOF_WIRE_VERSION);
    wire.extend_from_slice(&record.anchor_boottime_ms.to_le_bytes());
    push_u16_lp(&mut wire, record.boot_id.as_bytes(), 128)?;
    push_u16_lp(&mut wire, record.sub_sha256.as_bytes(), 128)?;
    push_u16_lp(&mut wire, record.nonce.as_bytes(), 128)?;
    push_u16_lp(&mut wire, record.raw_payload_b64.as_bytes(), 4_096)?;
    push_u16_lp(&mut wire, record.raw_signature_b64.as_bytes(), 2_048)?;
    if wire.len() > MAX_VIP_PROOF_WIRE_BYTES {
        return Err(VipEngineError::InvalidInput);
    }
    Ok(wire)
}

impl VipEngine {
    #[allow(dead_code)]
    pub fn new() -> Self {
        Self::default()
    }

    pub fn initialize(
        &self,
        vault_dir: PathBuf,
        kek: [u8; VAULT_KEK_LEN],
        debug_spki_b64: Option<&str>,
    ) -> Result<(), VipEngineError> {
        let mut guard = self
            .state
            .lock()
            .map_err(|_| VipEngineError::LockPoisoned)?;

        let persisted_now = load_clock_record(&vault_dir, &kek)
            .ok()
            .flatten()
            .map(|c| c.last_known_now_ms)
            .unwrap_or(0);

        if persisted_now > 0 {
            guard.last_known_now_ms = guard.last_known_now_ms.max(persisted_now);
            guard.last_persisted_now_ms = guard.last_known_now_ms;
            global_clock().seed_high_water_ms(guard.last_known_now_ms);
        }

        // In release builds, runtime SPKI override is strictly forbidden.
        if !build_secrets::is_release_build() {
            if let Some(raw_b64) = debug_spki_b64.filter(|s| !s.trim().is_empty()) {
                if let Ok(der) = decode_spki_b64(raw_b64) {
                    guard.debug_spki_override = Some(Zeroizing::new(der));
                }
            }
        }

        guard.vault_dir = Some(vault_dir);
        guard.vault_kek = Some(Zeroizing::new(kek));
        Ok(())
    }

    fn resolve_spki_der(guard: &VipEngineState) -> Result<Zeroizing<Vec<u8>>, VipEngineError> {
        if let Some(embedded) = build_secrets::rewards_public_key_spki_der() {
            return Ok(embedded);
        }
        if !build_secrets::is_release_build() {
            if let Some(ref debug_der) = guard.debug_spki_override {
                return Ok(debug_der.clone());
            }
        }
        Err(VipEngineError::MissingPublicKey)
    }

    /// Encodes the currently verified RSA-2048 receipt proof for Rust-to-Rust handover to `gb_masterd`.
    pub fn encode_active_proof_wire(&self) -> Option<Vec<u8>> {
        let guard = self.state.lock().ok()?;
        let active = guard.active.as_ref()?;
        encode_vip_proof_wire(active).ok()
    }

    /// Independently verifies an RSA-2048 signed VIP proof wire frame inside `gb_masterd`
    /// using only the daemon's own compiled-in public key, kernel `CLOCK_BOOTTIME`, and `boot_id`.
    pub fn ingest_daemon_proof_wire(&self, wire: &[u8]) -> Result<bool, VipEngineError> {
        let spki_der = {
            let guard = self
                .state
                .lock()
                .map_err(|_| VipEngineError::LockPoisoned)?;
            Self::resolve_spki_der(&guard)?
        };
        self.ingest_daemon_proof_wire_with_spki(wire, &spki_der, boottime_millis(), kernel_boot_id())
    }

    pub fn ingest_daemon_proof_wire_with_spki(
        &self,
        wire: &[u8],
        spki_der: &[u8],
        now_boot_ms: i64,
        current_boot_id: &str,
    ) -> Result<bool, VipEngineError> {
        if wire.len() < 13 || wire.len() > MAX_VIP_PROOF_WIRE_BYTES {
            return Err(VipEngineError::InvalidInput);
        }
        if &wire[0..4] != VIP_PROOF_WIRE_MAGIC || wire[4] != VIP_PROOF_WIRE_VERSION {
            return Err(VipEngineError::InvalidInput);
        }
        let anchor_boottime_ms = i64::from_le_bytes([
            wire[5], wire[6], wire[7], wire[8], wire[9], wire[10], wire[11], wire[12],
        ]);
        if anchor_boottime_ms < 0 {
            return Err(VipEngineError::InvalidInput);
        }

        let mut cursor = 13usize;
        let boot_id = take_u16_lp(wire, &mut cursor, 128)?;
        let sub_sha256 = take_u16_lp(wire, &mut cursor, 128)?;
        let nonce = take_u16_lp(wire, &mut cursor, 128)?;
        let payload_b64 = take_u16_lp(wire, &mut cursor, 4_096)?;
        let signature_b64 = take_u16_lp(wire, &mut cursor, 2_048)?;
        if cursor != wire.len() {
            return Err(VipEngineError::InvalidInput);
        }

        // Daemon and app share the exact same Linux kernel boot_id and CLOCK_BOOTTIME.
        let same_boot = !current_boot_id.is_empty() && boot_id == current_boot_id;
        if !same_boot {
            return Err(VipEngineError::InvalidReceipt(ReceiptError::ResponseTimeout));
        }

        let verified = verify_signed_receipt(
            spki_der,
            payload_b64,
            signature_b64,
            sub_sha256,
            nonce,
            anchor_boottime_ms,
            now_boot_ms,
            true,
            false,
        )
        .map_err(VipEngineError::InvalidReceipt)?;

        let elapsed = now_boot_ms
            .checked_sub(anchor_boottime_ms)
            .filter(|&e| (0..MAX_ANCHOR_AGE_MS).contains(&e))
            .ok_or(VipEngineError::InvalidReceipt(ReceiptError::ResponseTimeout))?;
        let approx_now = verified
            .issued_at_ms
            .checked_add(elapsed)
            .ok_or(VipEngineError::InvalidReceipt(ReceiptError::PolicyViolation))?;

        global_clock().anchor_from_receipt_with_boot(
            verified.issued_at_ms,
            anchor_boottime_ms,
            current_boot_id,
        );

        let record = ActiveVipRecord {
            receipt: verified,
            anchor_boottime_ms,
            boot_id: boot_id.to_string(),
            sub_sha256: sub_sha256.to_string(),
            nonce: nonce.to_string(),
            raw_payload_b64: payload_b64.to_string(),
            raw_signature_b64: signature_b64.to_string(),
        };

        let mut guard = self
            .state
            .lock()
            .map_err(|_| VipEngineError::LockPoisoned)?;
        let is_active = record.receipt.expires_at_ms > approx_now.max(guard.last_known_now_ms);
        guard.last_known_now_ms = guard.last_known_now_ms.max(approx_now);
        guard.active = Some(record);
        Ok(is_active)
    }

    pub fn restore_cached(
        &self,
        expected_sub_sha256: &str,
    ) -> Result<Option<ActiveVipRecord>, VipEngineError> {
        if expected_sub_sha256.is_empty() {
            return Err(VipEngineError::InvalidInput);
        }
        let (result, proof_wire) = {
            let mut guard = self
                .state
                .lock()
                .map_err(|_| VipEngineError::LockPoisoned)?;
            let Some(ref dir) = guard.vault_dir else {
                return Err(VipEngineError::NotInitialized);
            };
            let Some(ref kek) = guard.vault_kek else {
                return Err(VipEngineError::NotInitialized);
            };
            let spki_der = Self::resolve_spki_der(&guard)?;

            let Some(persisted) = load_receipt_record(dir, kek).map_err(VipEngineError::Vault)?
            else {
                return Ok(None);
            };

            let current_boot = kernel_boot_id();
            let now_boot = boottime_millis();
            let same_boot = !current_boot.is_empty() && persisted.boot_id == current_boot;

            let verified = verify_signed_receipt(
                &spki_der,
                &persisted.payload_b64,
                &persisted.signature_b64,
                expected_sub_sha256,
                &persisted.nonce,
                persisted.anchor_boottime_ms,
                now_boot,
                same_boot,
                false,
            )
            .map_err(VipEngineError::InvalidReceipt)?;

            if same_boot {
                global_clock()
                    .anchor_from_receipt(verified.issued_at_ms, persisted.anchor_boottime_ms);
            }

            let record = ActiveVipRecord {
                receipt: verified,
                anchor_boottime_ms: persisted.anchor_boottime_ms,
                boot_id: persisted.boot_id,
                sub_sha256: expected_sub_sha256.to_string(),
                nonce: persisted.nonce,
                raw_payload_b64: persisted.payload_b64,
                raw_signature_b64: persisted.signature_b64,
            };
            guard.last_known_now_ms = guard.last_known_now_ms.max(record.receipt.issued_at_ms);
            if guard.active.is_none() {
                guard.active = Some(record);
            }
            let active_clone = guard.active.clone();
            let wire = if same_boot {
                active_clone.as_ref().and_then(|r| encode_vip_proof_wire(r).ok())
            } else {
                None
            };
            (active_clone, wire)
        };

        if let Some(wire) = proof_wire {
            let _ = crate::ipc::client::sync_vip_proof_best_effort(&wire);
        }
        Ok(result)
    }

    pub fn ingest_signed_receipt(
        &self,
        payload_b64: &str,
        signature_b64: &str,
        expected_sub_sha256: &str,
        expected_nonce: &str,
        started_boottime_ms: i64,
    ) -> Result<ActiveVipRecord, VipEngineError> {
        let (record, proof_wire) = {
            let mut guard = self
                .state
                .lock()
                .map_err(|_| VipEngineError::LockPoisoned)?;
            let spki_der = Self::resolve_spki_der(&guard)?;
            let current_boot = kernel_boot_id().to_string();
            let now_boot = boottime_millis();

            let verified = verify_signed_receipt(
                &spki_der,
                payload_b64,
                signature_b64,
                expected_sub_sha256,
                expected_nonce,
                started_boottime_ms,
                now_boot,
                true,
                true,
            )
            .map_err(VipEngineError::InvalidReceipt)?;

            global_clock().anchor_from_receipt(verified.issued_at_ms, started_boottime_ms);

            let record = ActiveVipRecord {
                receipt: verified,
                anchor_boottime_ms: started_boottime_ms,
                boot_id: current_boot.clone(),
                sub_sha256: expected_sub_sha256.to_string(),
                nonce: expected_nonce.to_string(),
                raw_payload_b64: payload_b64.to_string(),
                raw_signature_b64: signature_b64.to_string(),
            };

            if let (Some(ref dir), Some(ref kek)) = (&guard.vault_dir, &guard.vault_kek) {
                let persisted = PersistedReceiptRecord {
                    boot_id: current_boot,
                    anchor_boottime_ms: started_boottime_ms,
                    nonce: expected_nonce.to_string(),
                    payload_b64: payload_b64.to_string(),
                    signature_b64: signature_b64.to_string(),
                };
                let _ = save_receipt_record(dir, kek, &persisted);
            }

            let wire = encode_vip_proof_wire(&record).ok();
            guard.last_known_now_ms = guard.last_known_now_ms.max(record.receipt.issued_at_ms);
            guard.active = Some(record.clone());
            (record, wire)
        };

        if let Some(wire) = proof_wire {
            let _ = crate::ipc::client::sync_vip_proof_best_effort(&wire);
        }
        Ok(record)
    }

    pub fn evaluate_state(&self, backend_configured: bool) -> VipStateEvaluation {
        let clock = global_clock();
        let reading = clock.read_now();
        self.evaluate_state_with(
            backend_configured,
            reading,
            clock.is_synchronized(),
            boottime_millis(),
            kernel_boot_id(),
            true,
        )
    }

    pub fn evaluate_state_with(
        &self,
        backend_configured: bool,
        reading: TrustedTimeReading,
        clock_synchronized: bool,
        now_boot_ms: i64,
        current_boot_id: &str,
        allow_clock_persist: bool,
    ) -> VipStateEvaluation {
        let Ok(mut guard) = self.state.lock() else {
            return Self::empty_evaluation();
        };

        let Some(record) = guard.active.clone() else {
            return Self::empty_evaluation();
        };

        let elapsed = now_boot_ms.checked_sub(record.anchor_boottime_ms);
        let same_boot = !current_boot_id.is_empty() && record.boot_id == current_boot_id;
        let anchor_valid = same_boot
            && elapsed.is_some_and(|e| (0..MAX_ANCHOR_AGE_MS).contains(&e))
            && !reading.is_clock_tampered;

        let trusted_now_opt: Option<i64> = if same_boot {
            elapsed
                .filter(|&e| (0..MAX_ANCHOR_AGE_MS).contains(&e))
                .and_then(|e| record.receipt.issued_at_ms.checked_add(e))
                .map(|anchored| anchored.max(guard.last_known_now_ms))
        } else if reading.is_trusted && reading.is_ntp_synchronized {
            Some(reading.time_ms.max(guard.last_known_now_ms))
        } else {
            None
        };

        let Some(now) = trusted_now_opt else {
            let status_code = if record.receipt.expires_at_ms > 0 {
                VIP_STATUS_EXPIRED
            } else {
                VIP_STATUS_INACTIVE
            };
            let mut flags = VIP_FLAG_HAS_RECORD;
            if reading.is_clock_tampered {
                flags |= VIP_FLAG_CLOCK_TAMPERED;
            }
            return VipStateEvaluation {
                status_code,
                expires_at_ms: record.receipt.expires_at_ms,
                remaining_ms: 0,
                total_ads: record.receipt.total_ads,
                ads_today: 0,
                max_ads_per_day: MAX_ADS_PER_DAY,
                cooldown_remaining_secs: 0,
                flags,
                message_code: if reading.is_clock_tampered {
                    VIP_MSG_CLOCK_TAMPERED
                } else {
                    VIP_MSG_REBOOT_RESYNC_REQUIRED
                },
            };
        };

        guard.last_known_now_ms = guard.last_known_now_ms.max(now);
        let known_now = guard.last_known_now_ms;
        if allow_clock_persist
            && known_now.saturating_sub(guard.last_persisted_now_ms) >= CLOCK_PERSIST_INTERVAL_MS
        {
            if let (Some(ref dir), Some(ref kek)) = (&guard.vault_dir, &guard.vault_kek) {
                if save_clock_record(
                    dir,
                    kek,
                    PersistedClockRecord {
                        last_known_now_ms: known_now,
                    },
                )
                .is_ok()
                {
                    guard.last_persisted_now_ms = known_now;
                }
            }
        }

        let remaining_ms = record.receipt.expires_at_ms.saturating_sub(now).max(0);
        let today = if now / MILLIS_PER_DAY == record.receipt.day {
            record.receipt.ads_today
        } else {
            0
        };
        let cooldown_ms = record
            .receipt
            .last_grant_ms
            .saturating_add(MIN_COOLDOWN_BETWEEN_ADS_MS)
            .saturating_sub(now)
            .max(0);
        let cooldown_secs = i32::try_from((cooldown_ms + 999) / 1_000).unwrap_or(0);

        let is_clock_trusted =
            anchor_valid && backend_configured && clock_synchronized && reading.is_trusted;
        let is_unlocked = remaining_ms > 0;
        let status_code = if is_unlocked {
            VIP_STATUS_ACTIVE
        } else if record.receipt.expires_at_ms > 0 {
            VIP_STATUS_EXPIRED
        } else {
            VIP_STATUS_INACTIVE
        };

        let message_code = if record.receipt.pending_intent_id.is_some()
            && now <= record.receipt.pending_until_ms
        {
            VIP_MSG_PENDING_CONFIRMATION
        } else if reading.is_clock_tampered {
            VIP_MSG_CLOCK_TAMPERED
        } else if !same_boot && !reading.is_ntp_synchronized {
            VIP_MSG_REBOOT_RESYNC_REQUIRED
        } else if is_unlocked {
            VIP_MSG_ACTIVE
        } else if record.receipt.expires_at_ms > 0 {
            VIP_MSG_EXPIRED
        } else {
            VIP_MSG_INACTIVE
        };

        let mut flags = VIP_FLAG_HAS_RECORD;
        if is_unlocked {
            flags |= VIP_FLAG_UNLOCKED;
        }
        if is_clock_trusted {
            flags |= VIP_FLAG_CLOCK_TRUSTED;
        }
        if same_boot && elapsed.is_some_and(|e| (0..MAX_ANCHOR_AGE_MS).contains(&e)) {
            flags |= VIP_FLAG_ANCHOR_VALID;
        }
        if reading.is_clock_tampered {
            flags |= VIP_FLAG_CLOCK_TAMPERED;
        }

        VipStateEvaluation {
            status_code,
            expires_at_ms: record.receipt.expires_at_ms,
            remaining_ms,
            total_ads: record.receipt.total_ads,
            ads_today: today,
            max_ads_per_day: MAX_ADS_PER_DAY,
            cooldown_remaining_secs: cooldown_secs,
            flags,
            message_code,
        }
    }

    pub fn is_vip_unlocked_now(&self) -> bool {
        let eval = self.evaluate_state(true);
        (eval.flags & VIP_FLAG_UNLOCKED) != 0 && eval.remaining_ms > 0
    }

    pub fn vip_remaining_millis_now(&self) -> i64 {
        let eval = self.evaluate_state(true);
        if (eval.flags & VIP_FLAG_UNLOCKED) != 0 {
            eval.remaining_ms
        } else {
            0
        }
    }

    pub fn evaluate_grant(&self, is_game_session_active: bool) -> VipGrantDecision {
        if is_game_session_active {
            return VipGrantDecision {
                verdict_code: GRANT_DENIED_GAME_SESSION_ACTIVE,
                primary_value_ms: 0,
                added_ms: 0,
                updated_ads_today: 0,
                current_day_index: 0,
                max_ads_per_day: MAX_ADS_PER_DAY,
            };
        }

        let Ok(guard) = self.state.lock() else {
            return Self::denied_untrusted_clock();
        };
        let Some(ref active) = guard.active else {
            return Self::denied_untrusted_clock();
        };

        let r = &active.receipt;
        let trusted_now = r.issued_at_ms;
        if trusted_now <= 0 {
            return Self::denied_untrusted_clock();
        }

        if r.pending_intent_id.is_some() && trusted_now <= r.pending_until_ms {
            return VipGrantDecision {
                verdict_code: GRANT_DENIED_PENDING_REWARD,
                primary_value_ms: r.pending_until_ms.saturating_sub(trusted_now).max(0),
                added_ms: 0,
                updated_ads_today: r.ads_today,
                current_day_index: trusted_now / MILLIS_PER_DAY,
                max_ads_per_day: MAX_ADS_PER_DAY,
            };
        }

        if r.last_grant_ms > 0 && trusted_now >= r.last_grant_ms {
            let elapsed = trusted_now.saturating_sub(r.last_grant_ms);
            if elapsed < MIN_COOLDOWN_BETWEEN_ADS_MS {
                return VipGrantDecision {
                    verdict_code: GRANT_DENIED_COOLDOWN,
                    primary_value_ms: MIN_COOLDOWN_BETWEEN_ADS_MS - elapsed,
                    added_ms: 0,
                    updated_ads_today: r.ads_today,
                    current_day_index: trusted_now / MILLIS_PER_DAY,
                    max_ads_per_day: MAX_ADS_PER_DAY,
                };
            }
        }

        let current_day_index = trusted_now / MILLIS_PER_DAY;
        let effective_ads_today = if current_day_index == r.day {
            r.ads_today
        } else {
            0
        };
        if effective_ads_today >= MAX_ADS_PER_DAY {
            return VipGrantDecision {
                verdict_code: GRANT_DENIED_DAILY_LIMIT,
                primary_value_ms: 0,
                added_ms: 0,
                updated_ads_today: effective_ads_today,
                current_day_index,
                max_ads_per_day: MAX_ADS_PER_DAY,
            };
        }

        let effective_base = r.expires_at_ms.max(trusted_now);
        let current_remaining = effective_base.saturating_sub(trusted_now).max(0);
        if current_remaining > MAX_STACKED_MS - REWARD_INCREMENT_MS {
            return VipGrantDecision {
                verdict_code: GRANT_DENIED_MAX_REACHED,
                primary_value_ms: current_remaining,
                added_ms: 0,
                updated_ads_today: effective_ads_today,
                current_day_index,
                max_ads_per_day: MAX_ADS_PER_DAY,
            };
        }

        let final_expiration = effective_base.saturating_add(REWARD_INCREMENT_MS);
        let added = final_expiration.saturating_sub(effective_base).max(0);
        VipGrantDecision {
            verdict_code: GRANT_ALLOWED,
            primary_value_ms: final_expiration,
            added_ms: added,
            updated_ads_today: effective_ads_today + 1,
            current_day_index,
            max_ads_per_day: MAX_ADS_PER_DAY,
        }
    }

    const fn empty_evaluation() -> VipStateEvaluation {
        VipStateEvaluation {
            status_code: VIP_STATUS_INACTIVE,
            expires_at_ms: 0,
            remaining_ms: 0,
            total_ads: 0,
            ads_today: 0,
            max_ads_per_day: MAX_ADS_PER_DAY,
            cooldown_remaining_secs: 0,
            flags: 0,
            message_code: VIP_MSG_CONNECT_TO_CHECK,
        }
    }

    const fn denied_untrusted_clock() -> VipGrantDecision {
        VipGrantDecision {
            verdict_code: GRANT_DENIED_UNTRUSTED_CLOCK,
            primary_value_ms: 0,
            added_ms: 0,
            updated_ads_today: 0,
            current_day_index: 0,
            max_ads_per_day: MAX_ADS_PER_DAY,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::security::receipt::sha256_b64url;
    use base64::engine::general_purpose::{STANDARD as BASE64_STANDARD, URL_SAFE_NO_PAD};
    use base64::Engine;
    use rand_core::OsRng;
    use ring::digest::{digest, SHA256};
    use rsa::pkcs8::EncodePublicKey;
    use rsa::{Pkcs1v15Sign, RsaPrivateKey, RsaPublicKey};
    use std::sync::atomic::{AtomicU64, Ordering};

    static ENGINE_TEST_SEQ: AtomicU64 = AtomicU64::new(1);
    const SHA256_PREFIX: [u8; 19] = [
        0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01,
        0x05, 0x00, 0x04, 0x20,
    ];

    fn make_signed_envelope(
        priv_key: &RsaPrivateKey,
        sub: &str,
        nonce: &str,
        issued: i64,
        expires: i64,
        ads_today: i32,
        last_grant: i64,
    ) -> (String, String) {
        let day = issued / MILLIS_PER_DAY;
        let json = format!(
            "{{\"v\":1,\"sub\":\"{sub}\",\"nonce\":\"{nonce}\",\"issuedAtMs\":{issued},\"expiresAtMs\":{expires},\"totalAds\":{ads_today},\"adsToday\":{ads_today},\"day\":{day},\"lastGrantMs\":{last_grant},\"pendingIntentId\":\"\",\"pendingUntilMs\":0,\"intentState\":\"granted\",\"appVerified\":true,\"deviceOk\":true}}"
        );
        let payload_b64 = URL_SAFE_NO_PAD.encode(json.as_bytes());
        let hash = digest(&SHA256, payload_b64.as_bytes());
        let mut di = Vec::with_capacity(51);
        di.extend_from_slice(&SHA256_PREFIX);
        di.extend_from_slice(hash.as_ref());
        let sig = priv_key
            .sign(Pkcs1v15Sign::new_unprefixed(), &di)
            .expect("sign");
        (payload_b64, URL_SAFE_NO_PAD.encode(sig))
    }

    #[test]
    fn vip_engine_is_fail_closed_after_reboot_and_verifies_daemon_proof_independently() {
        let mut rng = OsRng;
        let priv_key = RsaPrivateKey::new(&mut rng, 2048).expect("gen key");
        let spki_doc = RsaPublicKey::from(&priv_key)
            .to_public_key_der()
            .expect("spki");
        let spki_der = spki_doc.as_bytes();
        let spki_b64 = BASE64_STANDARD.encode(spki_der);

        let seq = ENGINE_TEST_SEQ.fetch_add(1, Ordering::Relaxed);
        let dir = std::env::temp_dir().join(format!(
            "gb_vip_engine_test_{}_{seq}",
            std::process::id()
        ));
        std::fs::create_dir_all(&dir).expect("mkdir");
        let kek = [0x77u8; VAULT_KEK_LEN];

        let engine = VipEngine::new();
        engine
            .initialize(dir.clone(), kek, Some(&spki_b64))
            .expect("init");

        let sub = sha256_b64url(b"bearer-user-1");
        let issued = 1_760_000_000_000i64;
        let expires = issued + REWARD_INCREMENT_MS;
        let (p1, s1) =
            make_signed_envelope(&priv_key, &sub, "nonce-1", issued, expires, 1, issued - 60_000);
        let boot_now = boottime_millis();

        engine
            .ingest_signed_receipt(&p1, &s1, &sub, "nonce-1", boot_now)
            .expect("ingest");

        // Encode proof wire and verify independently inside a separate daemon VipEngine instance!
        let wire = engine.encode_active_proof_wire().expect("proof wire");
        let daemon_engine = VipEngine::new();
        assert!(!daemon_engine.is_vip_unlocked_now());
        let daemon_active = daemon_engine
            .ingest_daemon_proof_wire_with_spki(&wire, spki_der, boot_now + 5_000, kernel_boot_id())
            .expect("daemon verified proof");
        assert!(daemon_active);

        // Tampered wire fails RSA verification in daemon
        let mut tampered_wire = wire.clone();
        let last = tampered_wire.len() - 1;
        tampered_wire[last] ^= 0x01;
        assert!(daemon_engine
            .ingest_daemon_proof_wire_with_spki(
                &tampered_wire,
                spki_der,
                boot_now + 5_000,
                kernel_boot_id()
            )
            .is_err());

        // Same boot: VIP is ACTIVE
        let clock = crate::time::clock::ClockEngine::new();
        clock.anchor_from_receipt_with_boot(issued, boot_now, kernel_boot_id());
        let ok_reading = clock.read_now_with(boot_now + 10_000, issued + 10_000, kernel_boot_id());
        let active_eval = engine.evaluate_state_with(
            true,
            ok_reading,
            true,
            boot_now + 10_000,
            kernel_boot_id(),
            false,
        );
        assert_eq!(active_eval.status_code, VIP_STATUS_ACTIVE);
        assert_eq!(active_eval.remaining_ms, REWARD_INCREMENT_MS - 10_000);
        assert_ne!(active_eval.flags & VIP_FLAG_UNLOCKED, 0);

        // Reboot (different boot_id) without NTP -> MUST FAIL CLOSED
        let reboot_reading = clock.read_now_with(5_000, issued + 20_000, "different-boot-uuid");
        let reboot_eval = engine.evaluate_state_with(
            true,
            reboot_reading,
            false,
            5_000,
            "different-boot-uuid",
            false,
        );
        assert_eq!(reboot_eval.remaining_ms, 0);
        assert_eq!(reboot_eval.flags & VIP_FLAG_UNLOCKED, 0);
        assert_eq!(reboot_eval.message_code, VIP_MSG_REBOOT_RESYNC_REQUIRED);

        // 12 ads/day limit enforcement
        let (p12, s12) = make_signed_envelope(
            &priv_key,
            &sub,
            "nonce-12",
            issued,
            issued + 10 * REWARD_INCREMENT_MS,
            12,
            issued - 60_000,
        );
        engine
            .ingest_signed_receipt(&p12, &s12, &sub, "nonce-12", boottime_millis())
            .expect("ingest 12");
        assert_eq!(
            engine.evaluate_grant(false).verdict_code,
            GRANT_DENIED_DAILY_LIMIT
        );

        let _ = std::fs::remove_dir_all(&dir);
    }
}
