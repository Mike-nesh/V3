use std::sync::{Mutex, OnceLock};

pub const MAX_ALLOWED_DRIFT_MS: i64 = 5 * 60 * 1_000;
pub const MAX_ANCHOR_AGE_MS: i64 = 365 * 24 * 3_600 * 1_000;
pub const MIN_PLAUSIBLE_EPOCH_MS: i64 = 1_704_067_200_000; // 2024-01-01T00:00:00Z
pub const MAX_PLAUSIBLE_EPOCH_MS: i64 = 4_102_444_800_000; // 2100-01-01T00:00:00Z

pub const FLAG_CLOCK_TAMPERED: i64 = 1 << 0;
pub const FLAG_IS_TRUSTED: i64 = 1 << 1;
pub const FLAG_IS_NTP_SYNCED: i64 = 1 << 2;

#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AnchorSource {
    SystemUnverified = 0,
    ReceiptAnchored = 1,
    NtpAnchored = 2,
}

impl AnchorSource {
    #[inline]
    pub const fn as_u8(self) -> u8 {
        self as u8
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TimeAnchor {
    pub base_network_ms: i64,
    pub base_boottime_ms: i64,
    pub boot_id: String,
    pub source: AnchorSource,
    #[allow(dead_code)]
    pub server_host: String,
    #[allow(dead_code)]
    pub round_trip_ms: i64,
    #[allow(dead_code)]
    pub consensus_count: u8,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct TrustedTimeReading {
    pub time_ms: i64,
    pub boottime_ms: i64,
    pub source: AnchorSource,
    pub system_clock_drift_ms: i64,
    pub is_clock_tampered: bool,
    pub is_trusted: bool,
    pub is_ntp_synchronized: bool,
}

impl TrustedTimeReading {
    pub const fn flags_bitmask(&self) -> i64 {
        let mut flags = 0i64;
        if self.is_clock_tampered {
            flags |= FLAG_CLOCK_TAMPERED;
        }
        if self.is_trusted {
            flags |= FLAG_IS_TRUSTED;
        }
        if self.is_ntp_synchronized {
            flags |= FLAG_IS_NTP_SYNCED;
        }
        flags
    }
}

#[derive(Debug, Default)]
struct ClockState {
    anchor: Option<TimeAnchor>,
    high_water_boottime_ms: i64,
    high_water_trusted_ms: i64,
}

#[derive(Debug, Default)]
pub struct ClockEngine {
    state: Mutex<ClockState>,
}

static GLOBAL_CLOCK: OnceLock<ClockEngine> = OnceLock::new();
static KERNEL_BOOT_ID: OnceLock<String> = OnceLock::new();

#[cfg(not(any(target_os = "linux", target_os = "android")))]
static HOST_EPOCH: OnceLock<std::time::Instant> = OnceLock::new();

pub fn global_clock() -> &'static ClockEngine {
    GLOBAL_CLOCK.get_or_init(ClockEngine::default)
}

#[inline]
pub const fn is_plausible_epoch_ms(ms: i64) -> bool {
    ms >= MIN_PLAUSIBLE_EPOCH_MS && ms <= MAX_PLAUSIBLE_EPOCH_MS
}

/// Reads monotonic time including suspend (`CLOCK_BOOTTIME`) in milliseconds directly from the kernel.
pub fn boottime_millis() -> i64 {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let mut ts = libc::timespec {
            tv_sec: 0,
            tv_nsec: 0,
        };
        // SAFETY: `ts` is a valid writable `libc::timespec`.
        let rc = unsafe { libc::clock_gettime(libc::CLOCK_BOOTTIME, &mut ts) };
        if rc == 0 && ts.tv_sec >= 0 && ts.tv_nsec >= 0 {
            let secs_ms = (ts.tv_sec as i64).saturating_mul(1_000);
            let nsec_ms = (ts.tv_nsec as i64) / 1_000_000;
            return secs_ms.saturating_add(nsec_ms);
        }
        // Fallback to CLOCK_MONOTONIC if CLOCK_BOOTTIME is ever unavailable.
        // SAFETY: `ts` is a valid writable `libc::timespec`.
        let fallback_rc = unsafe { libc::clock_gettime(libc::CLOCK_MONOTONIC, &mut ts) };
        if fallback_rc == 0 && ts.tv_sec >= 0 && ts.tv_nsec >= 0 {
            let secs_ms = (ts.tv_sec as i64).saturating_mul(1_000);
            let nsec_ms = (ts.tv_nsec as i64) / 1_000_000;
            return secs_ms.saturating_add(nsec_ms);
        }
        0
    }

    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        let start = HOST_EPOCH.get_or_init(std::time::Instant::now);
        i64::try_from(start.elapsed().as_millis()).unwrap_or(i64::MAX)
    }
}

/// Reads kernel wall-clock UTC time (`CLOCK_REALTIME`) in milliseconds.
pub fn wall_clock_millis() -> i64 {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        let mut ts = libc::timespec {
            tv_sec: 0,
            tv_nsec: 0,
        };
        // SAFETY: `ts` is a valid writable `libc::timespec`.
        let rc = unsafe { libc::clock_gettime(libc::CLOCK_REALTIME, &mut ts) };
        if rc == 0 && ts.tv_nsec >= 0 {
            let secs_ms = (ts.tv_sec as i64).saturating_mul(1_000);
            let nsec_ms = (ts.tv_nsec as i64) / 1_000_000;
            return secs_ms.saturating_add(nsec_ms);
        }
        0
    }

    #[cfg(not(any(target_os = "linux", target_os = "android")))]
    {
        match std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH) {
            Ok(d) => i64::try_from(d.as_millis()).unwrap_or(i64::MAX),
            Err(_) => 0,
        }
    }
}

/// Returns the immutable Linux kernel boot UUID (`/proc/sys/kernel/random/boot_id`).
pub fn kernel_boot_id() -> &'static str {
    KERNEL_BOOT_ID
        .get_or_init(read_kernel_boot_id_uncached)
        .as_str()
}

fn read_kernel_boot_id_uncached() -> String {
    #[cfg(any(target_os = "linux", target_os = "android"))]
    {
        if let Ok(raw) = std::fs::read_to_string("/proc/sys/kernel/random/boot_id") {
            let trimmed = raw.trim();
            if (8..=64).contains(&trimmed.len())
                && trimmed
                    .bytes()
                    .all(|b| b.is_ascii_hexdigit() || b == b'-')
            {
                return trimmed.to_ascii_lowercase();
            }
        }
    }
    format!("host-boot-{}", std::process::id())
}

impl ClockEngine {
    #[allow(dead_code)]
    pub fn new() -> Self {
        Self::default()
    }

    /// Anchors the engine from a verified SNTP sample.
    pub fn anchor_from_ntp(
        &self,
        network_time_ms: i64,
        anchor_boottime_ms: i64,
        round_trip_ms: i64,
        server_host: String,
        consensus_count: u8,
    ) -> bool {
        self.anchor_from_ntp_with_boot(
            network_time_ms,
            anchor_boottime_ms,
            round_trip_ms,
            server_host,
            consensus_count,
            kernel_boot_id(),
        )
    }

    pub fn anchor_from_ntp_with_boot(
        &self,
        network_time_ms: i64,
        anchor_boottime_ms: i64,
        round_trip_ms: i64,
        server_host: String,
        consensus_count: u8,
        boot_id: &str,
    ) -> bool {
        if !is_plausible_epoch_ms(network_time_ms)
            || anchor_boottime_ms < 0
            || round_trip_ms < 0
            || boot_id.is_empty()
        {
            return false;
        }
        let Ok(mut guard) = self.state.lock() else {
            return false;
        };
        guard.high_water_boottime_ms = guard.high_water_boottime_ms.max(anchor_boottime_ms);
        guard.high_water_trusted_ms = guard.high_water_trusted_ms.max(network_time_ms);
        guard.anchor = Some(TimeAnchor {
            base_network_ms: network_time_ms,
            base_boottime_ms: anchor_boottime_ms,
            boot_id: boot_id.to_string(),
            source: AnchorSource::NtpAnchored,
            server_host,
            round_trip_ms,
            consensus_count,
        });
        true
    }

    /// Records an anchor derived from a cryptographically verified backend receipt.
    /// Never downgrades an active, valid `NtpAnchored` anchor in the same boot.
    pub fn anchor_from_receipt(
        &self,
        issued_at_ms: i64,
        anchor_boottime_ms: i64,
    ) -> bool {
        self.anchor_from_receipt_with_boot(issued_at_ms, anchor_boottime_ms, kernel_boot_id())
    }

    pub fn anchor_from_receipt_with_boot(
        &self,
        issued_at_ms: i64,
        anchor_boottime_ms: i64,
        boot_id: &str,
    ) -> bool {
        if !is_plausible_epoch_ms(issued_at_ms) || anchor_boottime_ms < 0 || boot_id.is_empty() {
            return false;
        }
        let Ok(mut guard) = self.state.lock() else {
            return false;
        };
        guard.high_water_boottime_ms = guard.high_water_boottime_ms.max(anchor_boottime_ms);
        guard.high_water_trusted_ms = guard.high_water_trusted_ms.max(issued_at_ms);

        let keep_existing_ntp = guard.anchor.as_ref().is_some_and(|existing| {
            existing.source == AnchorSource::NtpAnchored && existing.boot_id == boot_id
        });
        if !keep_existing_ntp {
            guard.anchor = Some(TimeAnchor {
                base_network_ms: issued_at_ms,
                base_boottime_ms: anchor_boottime_ms,
                boot_id: boot_id.to_string(),
                source: AnchorSource::ReceiptAnchored,
                server_host: "reward-receipt".to_string(),
                round_trip_ms: 0,
                consensus_count: 0,
            });
        }
        true
    }

    /// Raises the monotonic trusted-time high-water mark (e.g. from persisted encrypted clock state).
    pub fn seed_high_water_ms(&self, persisted_ms: i64) {
        if !is_plausible_epoch_ms(persisted_ms) {
            return;
        }
        if let Ok(mut guard) = self.state.lock() {
            guard.high_water_trusted_ms = guard.high_water_trusted_ms.max(persisted_ms);
        }
    }

    pub fn read_now(&self) -> TrustedTimeReading {
        self.read_now_with(boottime_millis(), wall_clock_millis(), kernel_boot_id())
    }

    pub fn read_now_with(
        &self,
        boottime_ms: i64,
        wall_ms: i64,
        current_boot_id: &str,
    ) -> TrustedTimeReading {
        let Ok(mut guard) = self.state.lock() else {
            return TrustedTimeReading {
                time_ms: wall_ms,
                boottime_ms,
                source: AnchorSource::SystemUnverified,
                system_clock_drift_ms: 0,
                is_clock_tampered: true,
                is_trusted: false,
                is_ntp_synchronized: false,
            };
        };

        let mono_regressed = boottime_ms < 0 || boottime_ms < guard.high_water_boottime_ms;
        if boottime_ms > guard.high_water_boottime_ms {
            guard.high_water_boottime_ms = boottime_ms;
        }

        if let Some(anchor) = guard.anchor.as_ref() {
            let same_boot = !current_boot_id.is_empty() && anchor.boot_id == current_boot_id;
            let delta = boottime_ms.checked_sub(anchor.base_boottime_ms);
            let anchor_source = anchor.source;
            if same_boot {
                if let Some(elapsed) = delta {
                    if (0..MAX_ANCHOR_AGE_MS).contains(&elapsed) {
                        if let Some(anchored_now) = anchor.base_network_ms.checked_add(elapsed) {
                            let trusted_regressed = anchored_now < guard.high_water_trusted_ms;
                            if anchored_now > guard.high_water_trusted_ms {
                                guard.high_water_trusted_ms = anchored_now;
                            }
                            let drift = wall_ms.saturating_sub(anchored_now);
                            let wall_tampered = drift.abs() > MAX_ALLOWED_DRIFT_MS;
                            let tampered = mono_regressed || trusted_regressed || wall_tampered;
                            let is_ntp = anchor_source == AnchorSource::NtpAnchored;
                            return TrustedTimeReading {
                                time_ms: anchored_now,
                                boottime_ms,
                                source: anchor_source,
                                system_clock_drift_ms: drift,
                                is_clock_tampered: tampered,
                                is_trusted: !tampered,
                                is_ntp_synchronized: is_ntp && !mono_regressed && !trusted_regressed,
                            };
                        }
                    }
                }
            }
        }

        TrustedTimeReading {
            time_ms: wall_ms,
            boottime_ms,
            source: AnchorSource::SystemUnverified,
            system_clock_drift_ms: 0,
            is_clock_tampered: mono_regressed,
            is_trusted: false,
            is_ntp_synchronized: false,
        }
    }

    pub fn is_synchronized(&self) -> bool {
        let current_boot = kernel_boot_id();
        let now_boot = boottime_millis();
        self.is_synchronized_with(now_boot, current_boot)
    }

    pub fn is_synchronized_with(&self, boottime_ms: i64, current_boot_id: &str) -> bool {
        let Ok(guard) = self.state.lock() else {
            return false;
        };
        guard.anchor.as_ref().is_some_and(|anchor| {
            anchor.boot_id == current_boot_id
                && boottime_ms
                    .checked_sub(anchor.base_boottime_ms)
                    .is_some_and(|delta| (0..MAX_ANCHOR_AGE_MS).contains(&delta))
        })
    }

    pub fn is_ntp_synchronized(&self) -> bool {
        let current_boot = kernel_boot_id();
        let now_boot = boottime_millis();
        self.is_ntp_synchronized_with(now_boot, current_boot)
    }

    pub fn is_ntp_synchronized_with(&self, boottime_ms: i64, current_boot_id: &str) -> bool {
        let Ok(guard) = self.state.lock() else {
            return false;
        };
        guard.anchor.as_ref().is_some_and(|anchor| {
            anchor.source == AnchorSource::NtpAnchored
                && anchor.boot_id == current_boot_id
                && boottime_ms
                    .checked_sub(anchor.base_boottime_ms)
                    .is_some_and(|delta| (0..MAX_ANCHOR_AGE_MS).contains(&delta))
        })
    }

    #[cfg(test)]
    pub fn clear(&self) {
        if let Ok(mut guard) = self.state.lock() {
            guard.anchor = None;
            guard.high_water_boottime_ms = 0;
            guard.high_water_trusted_ms = 0;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const BASE_EPOCH: i64 = 1_750_000_000_000; // 2025-06-15

    #[test]
    fn ntp_anchor_advances_monotonically_and_detects_wall_clock_tampering() {
        let engine = ClockEngine::new();
        assert!(!engine.is_synchronized_with(10_000, "boot-a"));

        assert!(engine.anchor_from_ntp_with_boot(
            BASE_EPOCH,
            10_000,
            42,
            "time.google.com".to_string(),
            2,
            "boot-a"
        ));
        assert!(engine.is_synchronized_with(15_000, "boot-a"));
        assert!(engine.is_ntp_synchronized_with(15_000, "boot-a"));

        // Normal wall clock (within 1s)
        let ok = engine.read_now_with(15_000, BASE_EPOCH + 5_500, "boot-a");
        assert_eq!(ok.source, AnchorSource::NtpAnchored);
        assert_eq!(ok.time_ms, BASE_EPOCH + 5_000);
        assert_eq!(ok.system_clock_drift_ms, 500);
        assert!(!ok.is_clock_tampered);
        assert!(ok.is_trusted);
        assert!(ok.is_ntp_synchronized);

        // User rewinds system clock by 2 hours
        let tampered = engine.read_now_with(20_000, BASE_EPOCH - 7_200_000, "boot-a");
        assert_eq!(tampered.source, AnchorSource::NtpAnchored);
        assert_eq!(tampered.time_ms, BASE_EPOCH + 10_000);
        assert!(tampered.is_clock_tampered);
        assert!(!tampered.is_trusted);
    }

    #[test]
    fn receipt_anchor_never_pretends_to_be_ntp_and_never_downgrades_ntp() {
        let engine = ClockEngine::new();
        assert!(engine.anchor_from_receipt_with_boot(BASE_EPOCH, 5_000, "boot-a"));
        let r = engine.read_now_with(6_000, BASE_EPOCH + 1_000, "boot-a");
        assert_eq!(r.source, AnchorSource::ReceiptAnchored);
        assert!(r.is_trusted);
        assert!(!r.is_ntp_synchronized);

        // Upgrading to real NTP replaces ReceiptAnchored
        assert!(engine.anchor_from_ntp_with_boot(
            BASE_EPOCH + 2_000,
            7_000,
            30,
            "time.cloudflare.com".to_string(),
            2,
            "boot-a"
        ));
        // Subsequent receipt does NOT downgrade NtpAnchored
        assert!(engine.anchor_from_receipt_with_boot(BASE_EPOCH + 3_000, 8_000, "boot-a"));
        let after = engine.read_now_with(9_000, BASE_EPOCH + 4_000, "boot-a");
        assert_eq!(after.source, AnchorSource::NtpAnchored);
        assert!(after.is_ntp_synchronized);
    }

    #[test]
    fn boot_id_change_or_boottime_regression_invalidates_anchor() {
        let engine = ClockEngine::new();
        assert!(engine.anchor_from_ntp_with_boot(
            BASE_EPOCH,
            50_000,
            25,
            "time.google.com".to_string(),
            2,
            "boot-1"
        ));

        // Reboot changes kernel boot_id -> falls back to SystemUnverified (untrusted)
        let rebooted = engine.read_now_with(51_000, BASE_EPOCH + 1_000, "boot-2");
        assert_eq!(rebooted.source, AnchorSource::SystemUnverified);
        assert!(!rebooted.is_trusted);
        assert!(!engine.is_synchronized_with(51_000, "boot-2"));

        // Monotonic regression marks tampered
        let regressed = engine.read_now_with(49_000, BASE_EPOCH + 2_000, "boot-1");
        assert!(regressed.is_clock_tampered);
        assert!(!regressed.is_trusted);
    }

    #[test]
    fn rejects_implausible_timestamps() {
        let engine = ClockEngine::new();
        assert!(!engine.anchor_from_ntp_with_boot(
            1000,
            10_000,
            10,
            "bad".to_string(),
            1,
            "boot-a"
        ));
        assert!(!engine.anchor_from_receipt_with_boot(MAX_PLAUSIBLE_EPOCH_MS + 1, 10_000, "boot-a"));
    }
}
