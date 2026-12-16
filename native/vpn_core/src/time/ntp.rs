use crate::time::clock::{boottime_millis, global_clock, is_plausible_epoch_ms};
use ring::constant_time::verify_slices_are_equal;
use ring::rand::{SecureRandom, SystemRandom};
use std::net::{SocketAddr, ToSocketAddrs, UdpSocket};
use std::time::Duration;

pub const NTP_PORT: u16 = 123;
pub const NTP_PACKET_SIZE: usize = 48;
pub const NTP_MAX_REPLY_BYTES: usize = 512;
pub const NTP_CLIENT_HEADER: u8 = 0x23; // LI=0, VN=4, Mode=3 (client)

pub const DEFAULT_TIMEOUT_MS: u64 = 2_500;
pub const MIN_TIMEOUT_MS: u64 = 500;
pub const MAX_TIMEOUT_MS: u64 = 8_000;

pub const MAX_ROUND_TRIP_MS: i64 = 8_000;
pub const MAX_SERVER_PROCESSING_MS: i64 = 1_000;
pub const MAX_CONSENSUS_SPREAD_MS: i64 = 2_000;
pub const MAX_SERVERS_PER_SYNC: usize = 5;

const EPOCH_OFFSET_SECS: u64 = 2_208_988_800; // Seconds between 1900-01-01 and 1970-01-01
const NTP_FRACTION_SCALE: u128 = 0x1_0000_0000;

const ORIGIN_TIMESTAMP_OFFSET: usize = 24;
const RECEIVE_TIMESTAMP_OFFSET: usize = 32;
const TRANSMIT_TIMESTAMP_OFFSET: usize = 40;

pub const DEFAULT_NTP_SERVERS: &[&str] = &[
    "time.google.com",
    "time.cloudflare.com",
    "pool.ntp.org",
    "time.apple.com",
];

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NtpSample {
    pub server_host: String,
    pub network_time_ms: i64,
    pub boottime_ms: i64,
    pub round_trip_ms: i64,
    pub consensus_count: u8,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NtpError {
    InvalidInput,
    Unreachable,
    ConsensusMismatch,
    InvalidPacket,
    CryptoFailure,
}

impl NtpError {
    #[inline]
    pub const fn code(self) -> i32 {
        match self {
            Self::InvalidInput => -1,
            Self::Unreachable => -2,
            Self::ConsensusMismatch => -3,
            Self::InvalidPacket => -4,
            Self::CryptoFailure => -5,
        }
    }
}

/// Decodes a 64-bit NTP timestamp (32-bit seconds since 1900 + 32-bit fraction) into UTC millis.
pub fn decode_ntp_timestamp_ms(buf: &[u8], offset: usize) -> Result<i64, NtpError> {
    if offset + 8 > buf.len() {
        return Err(NtpError::InvalidPacket);
    }
    let seconds = u32::from_be_bytes([
        buf[offset],
        buf[offset + 1],
        buf[offset + 2],
        buf[offset + 3],
    ]) as u64;
    let fraction = u32::from_be_bytes([
        buf[offset + 4],
        buf[offset + 5],
        buf[offset + 6],
        buf[offset + 7],
    ]) as u128;

    if seconds == 0 && fraction == 0 {
        return Err(NtpError::InvalidPacket);
    }
    if seconds < EPOCH_OFFSET_SECS {
        return Err(NtpError::InvalidPacket);
    }

    let unix_secs = seconds - EPOCH_OFFSET_SECS;
    let frac_ms = ((fraction * 1_000) / NTP_FRACTION_SCALE) as u64;
    let total_ms = unix_secs
        .checked_mul(1_000)
        .and_then(|s| s.checked_add(frac_ms))
        .ok_or(NtpError::InvalidPacket)?;
    let signed_ms = i64::try_from(total_ms).map_err(|_| NtpError::InvalidPacket)?;
    if !is_plausible_epoch_ms(signed_ms) {
        return Err(NtpError::InvalidPacket);
    }
    Ok(signed_ms)
}

/// Validates an SNTP server reply completely independently of the device's system wall clock.
/// Uses the full 64-bit CSPRNG cookie in Originate Timestamp (bytes 24..32) and `CLOCK_BOOTTIME` RTT.
pub fn validate_and_extract_time_ms(
    response: &[u8],
    expected_cookie: &[u8; 8],
    round_trip_ms: i64,
) -> Result<i64, NtpError> {
    if response.len() < NTP_PACKET_SIZE || response.len() > NTP_MAX_REPLY_BYTES {
        return Err(NtpError::InvalidPacket);
    }
    if !(0..=MAX_ROUND_TRIP_MS).contains(&round_trip_ms) {
        return Err(NtpError::InvalidPacket);
    }

    let header = response[0];
    let leap_indicator = header >> 6;
    let version = (header >> 3) & 0x07;
    let mode = header & 0x07;
    let stratum = response[1];

    if leap_indicator == 3 {
        return Err(NtpError::InvalidPacket);
    }
    if !(3..=4).contains(&version) || mode != 4 {
        return Err(NtpError::InvalidPacket);
    }
    if !(1..=15).contains(&stratum) {
        return Err(NtpError::InvalidPacket);
    }

    let origin_slice = &response[ORIGIN_TIMESTAMP_OFFSET..ORIGIN_TIMESTAMP_OFFSET + 8];
    if verify_slices_are_equal(origin_slice, expected_cookie).is_err() {
        return Err(NtpError::InvalidPacket);
    }

    let t2_receive_ms = decode_ntp_timestamp_ms(response, RECEIVE_TIMESTAMP_OFFSET)?;
    let t3_transmit_ms = decode_ntp_timestamp_ms(response, TRANSMIT_TIMESTAMP_OFFSET)?;

    let server_processing_ms = t3_transmit_ms
        .checked_sub(t2_receive_ms)
        .ok_or(NtpError::InvalidPacket)?;
    if server_processing_ms < 0
        || server_processing_ms > round_trip_ms.saturating_add(MAX_SERVER_PROCESSING_MS)
    {
        return Err(NtpError::InvalidPacket);
    }

    // Estimate true UTC time at packet reception (`t4_boot`):
    // `one_way = max(0, rtt - server_processing) / 2`, `now = T3 + one_way`.
    // Does not read or trust the device's wall clock at all.
    let one_way_ms = round_trip_ms
        .saturating_sub(server_processing_ms)
        .max(0)
        / 2;
    let estimated_utc_ms = t3_transmit_ms
        .checked_add(one_way_ms)
        .ok_or(NtpError::InvalidPacket)?;
    if !is_plausible_epoch_ms(estimated_utc_ms) {
        return Err(NtpError::InvalidPacket);
    }
    Ok(estimated_utc_ms)
}

/// Evaluates consensus across collected samples projected to a common `CLOCK_BOOTTIME` instant.
/// - If >= 2 samples agree within `MAX_CONSENSUS_SPREAD_MS`, returns the best agreeing sample with `consensus_count >= 2`.
/// - If >= 2 samples were collected from independent servers and NONE agree, returns `ConsensusMismatch` (active spoof/MITM).
/// - If only 1 sample was reachable (other servers timed out/unreachable), returns it with `consensus_count = 1`.
pub fn select_consensus_sample(samples: &[NtpSample]) -> Result<NtpSample, NtpError> {
    if samples.is_empty() {
        return Err(NtpError::Unreachable);
    }
    if samples.len() == 1 {
        let mut single = samples[0].clone();
        single.consensus_count = 1;
        return Ok(single);
    }

    let ref_boot = samples
        .iter()
        .map(|s| s.boottime_ms)
        .max()
        .unwrap_or(samples[0].boottime_ms);

    let projected: Vec<i64> = samples
        .iter()
        .map(|s| {
            let delta = ref_boot.saturating_sub(s.boottime_ms);
            s.network_time_ms.saturating_add(delta)
        })
        .collect();

    let mut best_cluster: Vec<usize> = Vec::new();
    for i in 0..samples.len() {
        let mut cluster = Vec::new();
        for j in 0..samples.len() {
            if projected[i].saturating_sub(projected[j]).abs() <= MAX_CONSENSUS_SPREAD_MS {
                cluster.push(j);
            }
        }
        if cluster.len() > best_cluster.len() {
            best_cluster = cluster;
        }
    }

    if best_cluster.len() < 2 {
        return Err(NtpError::ConsensusMismatch);
    }

    // Pick the lowest-RTT sample inside the largest agreeing cluster, and set time to the cluster median projected to ref_boot.
    let mut cluster_times: Vec<i64> = best_cluster.iter().map(|&idx| projected[idx]).collect();
    cluster_times.sort_unstable();
    let median_time = if cluster_times.len() % 2 == 1 {
        cluster_times[cluster_times.len() / 2]
    } else {
        let mid = cluster_times.len() / 2;
        cluster_times[mid - 1]
            + (cluster_times[mid].saturating_sub(cluster_times[mid - 1])) / 2
    };

    let best_idx = best_cluster
        .iter()
        .copied()
        .min_by_key(|&idx| samples[idx].round_trip_ms)
        .unwrap_or(best_cluster[0]);

    Ok(NtpSample {
        server_host: samples[best_idx].server_host.clone(),
        network_time_ms: median_time,
        boottime_ms: ref_boot,
        round_trip_ms: samples[best_idx].round_trip_ms,
        consensus_count: u8::try_from(best_cluster.len()).unwrap_or(u8::MAX),
    })
}

fn is_valid_hostname(host: &str) -> bool {
    !host.is_empty()
        && host.len() <= 253
        && host
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'-' | b':'))
}

fn query_single_server(host: &str, timeout: Duration) -> Result<NtpSample, NtpError> {
    if !is_valid_hostname(host) {
        return Err(NtpError::InvalidInput);
    }

    let addrs: Vec<SocketAddr> = (host, NTP_PORT)
        .to_socket_addrs()
        .map_err(|_| NtpError::Unreachable)?
        .take(2)
        .collect();
    if addrs.is_empty() {
        return Err(NtpError::Unreachable);
    }

    let rng = SystemRandom::new();
    let mut last_err = NtpError::Unreachable;

    for addr in addrs {
        let bind_addr = match addr {
            SocketAddr::V4(_) => "0.0.0.0:0",
            SocketAddr::V6(_) => "[::]:0",
        };
        let Ok(socket) = UdpSocket::bind(bind_addr) else {
            last_err = NtpError::Unreachable;
            continue;
        };
        if socket.set_read_timeout(Some(timeout)).is_err()
            || socket.set_write_timeout(Some(timeout)).is_err()
            || socket.connect(addr).is_err()
        {
            last_err = NtpError::Unreachable;
            continue;
        }

        let mut cookie = [0u8; 8];
        rng.fill(&mut cookie).map_err(|_| NtpError::CryptoFailure)?;

        let mut request = [0u8; NTP_PACKET_SIZE];
        request[0] = NTP_CLIENT_HEADER;
        request[TRANSMIT_TIMESTAMP_OFFSET..TRANSMIT_TIMESTAMP_OFFSET + 8]
            .copy_from_slice(&cookie);

        let request_boot_ms = boottime_millis();
        if socket.send(&request).is_err() {
            last_err = NtpError::Unreachable;
            continue;
        }

        let mut response = [0u8; NTP_MAX_REPLY_BYTES];
        let received_len = match socket.recv(&mut response) {
            Ok(len) => len,
            Err(_) => {
                last_err = NtpError::Unreachable;
                continue;
            }
        };
        let response_boot_ms = boottime_millis();
        let round_trip_ms = response_boot_ms.saturating_sub(request_boot_ms);

        match validate_and_extract_time_ms(&response[..received_len], &cookie, round_trip_ms) {
            Ok(network_time_ms) => {
                return Ok(NtpSample {
                    server_host: host.to_string(),
                    network_time_ms,
                    boottime_ms: response_boot_ms,
                    round_trip_ms,
                    consensus_count: 1,
                });
            }
            Err(err) => {
                last_err = err;
            }
        }
    }

    Err(last_err)
}

/// Synchronizes the global `ClockEngine` against independent NTP servers with multi-server consensus.
pub fn synchronize_global_clock(
    servers_override: Option<&[&str]>,
    timeout_ms: u64,
) -> Result<NtpSample, NtpError> {
    let clamped_timeout = Duration::from_millis(timeout_ms.clamp(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS));
    let candidates: Vec<&str> = match servers_override {
        Some(list) if !list.is_empty() => list
            .iter()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .take(MAX_SERVERS_PER_SYNC)
            .collect(),
        _ => DEFAULT_NTP_SERVERS.to_vec(),
    };
    if candidates.is_empty() {
        return Err(NtpError::InvalidInput);
    }

    let mut collected: Vec<NtpSample> = Vec::with_capacity(candidates.len());
    let mut last_err = NtpError::Unreachable;

    for host in candidates {
        match query_single_server(host, clamped_timeout) {
            Ok(sample) => {
                collected.push(sample);
                // Early exit once we have 2 independent servers in consensus.
                if collected.len() >= 2 {
                    if let Ok(consensus) = select_consensus_sample(&collected) {
                        if consensus.consensus_count >= 2 {
                            let anchored = global_clock().anchor_from_ntp(
                                consensus.network_time_ms,
                                consensus.boottime_ms,
                                consensus.round_trip_ms,
                                consensus.server_host.clone(),
                                consensus.consensus_count,
                            );
                            if anchored {
                                return Ok(consensus);
                            }
                            return Err(NtpError::InvalidPacket);
                        }
                    }
                }
            }
            Err(err) => {
                last_err = err;
            }
        }
    }

    if collected.is_empty() {
        return Err(last_err);
    }

    let chosen = select_consensus_sample(&collected)?;
    if global_clock().anchor_from_ntp(
        chosen.network_time_ms,
        chosen.boottime_ms,
        chosen.round_trip_ms,
        chosen.server_host.clone(),
        chosen.consensus_count,
    ) {
        Ok(chosen)
    } else {
        Err(NtpError::InvalidPacket)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn encode_ntp_timestamp(utc_ms: i64) -> [u8; 8] {
        let unix_secs = (utc_ms / 1_000) as u64;
        let rem_ms = (utc_ms % 1_000) as u128;
        let ntp_secs = (unix_secs + EPOCH_OFFSET_SECS) as u32;
        let frac = ((rem_ms * NTP_FRACTION_SCALE) / 1_000) as u32;
        let mut out = [0u8; 8];
        out[0..4].copy_from_slice(&ntp_secs.to_be_bytes());
        out[4..8].copy_from_slice(&frac.to_be_bytes());
        out
    }

    fn build_valid_reply(cookie: [u8; 8], t2_ms: i64, t3_ms: i64) -> [u8; NTP_PACKET_SIZE] {
        let mut pkt = [0u8; NTP_PACKET_SIZE];
        pkt[0] = (0 << 6) | (4 << 3) | 4; // LI=0, VN=4, Mode=4 (server)
        pkt[1] = 2; // Stratum 2
        pkt[ORIGIN_TIMESTAMP_OFFSET..ORIGIN_TIMESTAMP_OFFSET + 8].copy_from_slice(&cookie);
        pkt[RECEIVE_TIMESTAMP_OFFSET..RECEIVE_TIMESTAMP_OFFSET + 8]
            .copy_from_slice(&encode_ntp_timestamp(t2_ms));
        pkt[TRANSMIT_TIMESTAMP_OFFSET..TRANSMIT_TIMESTAMP_OFFSET + 8]
            .copy_from_slice(&encode_ntp_timestamp(t3_ms));
        pkt
    }

    #[test]
    fn validates_sntp_reply_independently_of_local_wall_clock() {
        let cookie = [0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88];
        let t2 = 1_760_000_000_100;
        let t3 = 1_760_000_000_110;
        let reply = build_valid_reply(cookie, t2, t3);

        // RTT = 50ms, server_proc = 10ms -> one_way = 20ms -> estimated = T3 + 20ms
        let utc = validate_and_extract_time_ms(&reply, &cookie, 50).expect("valid reply");
        assert!((utc - (t3 + 20)).abs() <= 1);
    }

    #[test]
    fn rejects_wrong_cookie_unsync_leap_or_bad_stratum() {
        let cookie = [0xaa; 8];
        let mut wrong_cookie = cookie;
        wrong_cookie[7] ^= 1;
        let t = 1_760_000_000_000;
        let reply = build_valid_reply(cookie, t, t + 5);

        assert_eq!(
            validate_and_extract_time_ms(&reply, &wrong_cookie, 40),
            Err(NtpError::InvalidPacket)
        );

        let mut unsync = reply;
        unsync[0] = (3 << 6) | (4 << 3) | 4;
        assert_eq!(
            validate_and_extract_time_ms(&unsync, &cookie, 40),
            Err(NtpError::InvalidPacket)
        );

        let mut kiss_of_death = reply;
        kiss_of_death[1] = 0;
        assert_eq!(
            validate_and_extract_time_ms(&kiss_of_death, &cookie, 40),
            Err(NtpError::InvalidPacket)
        );
    }

    #[test]
    fn consensus_selects_agreeing_cluster_and_rejects_spoofed_disagreement() {
        let base = 1_760_000_000_000;
        let s1 = NtpSample {
            server_host: "time.google.com".to_string(),
            network_time_ms: base,
            boottime_ms: 10_000,
            round_trip_ms: 40,
            consensus_count: 1,
        };
        let s2 = NtpSample {
            server_host: "time.cloudflare.com".to_string(),
            network_time_ms: base + 120,
            boottime_ms: 10_100,
            round_trip_ms: 25,
            consensus_count: 1,
        };
        let agreed = select_consensus_sample(&[s1.clone(), s2.clone()]).expect("consensus");
        assert_eq!(agreed.consensus_count, 2);
        assert_eq!(agreed.server_host, "time.cloudflare.com");
        assert_eq!(agreed.boottime_ms, 10_100);
        // s1 projected to 10_100 is base+100, s2 is base+120 -> median = base+110
        assert_eq!(agreed.network_time_ms, base + 110);

        // Two disagreeing servers (e.g. one spoofed by 1 hour) -> ConsensusMismatch
        let spoofed = NtpSample {
            server_host: "evil.ntp".to_string(),
            network_time_ms: base - 3_600_000,
            boottime_ms: 10_100,
            round_trip_ms: 10,
            consensus_count: 1,
        };
        assert_eq!(
            select_consensus_sample(&[s1.clone(), spoofed.clone()]),
            Err(NtpError::ConsensusMismatch)
        );

        // 2 honest + 1 spoofed -> honest majority wins
        let majority = select_consensus_sample(&[spoofed, s1, s2]).expect("majority consensus");
        assert_eq!(majority.consensus_count, 2);
        assert_eq!(majority.network_time_ms, base + 110);
    }
}
