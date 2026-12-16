use crate::ipc::peercred::{is_daemon_authorized, PeerCredentials};
use crate::ipc::protocol::MIN_AUTHORIZED_APP_UID;
use ring::hmac;
use ring::rand::{SecureRandom, SystemRandom};
#[cfg(any(target_os = "linux", target_os = "android"))]
use crate::ipc::framing::SocketFdStream;
#[cfg(any(target_os = "linux", target_os = "android"))]
use std::io::{Read, Write};

pub const LOOPBACK_TOKEN_LEN: usize = 32;
pub const LOOPBACK_CLIENT_MAGIC: [u8; 4] = *b"GBA1";
pub const LOOPBACK_SERVER_MAGIC: [u8; 4] = *b"GBS1";
const CLIENT_DOMAIN_SEP: &[u8] = b"GB_CLIENT_AUTH_V1";
const SERVER_DOMAIN_SEP: &[u8] = b"GB_SERVER_AUTH_V1";
pub const CLIENT_HANDSHAKE_LEN: usize = 4 + 32;
pub const SERVER_HANDSHAKE_LEN: usize = 4 + 4 + 4 + 32;

pub fn generate_session_token() -> Result<[u8; LOOPBACK_TOKEN_LEN], ()> {
    let rng = SystemRandom::new();
    let mut token = [0u8; LOOPBACK_TOKEN_LEN];
    rng.fill(&mut token).map_err(|_| ())?;
    Ok(token)
}

pub fn encode_token_hex(token: &[u8; LOOPBACK_TOKEN_LEN]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(LOOPBACK_TOKEN_LEN * 2);
    for &b in token {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

pub fn decode_token_hex(hex: &str) -> Option<[u8; LOOPBACK_TOKEN_LEN]> {
    let trimmed = hex.trim();
    if trimmed.len() != LOOPBACK_TOKEN_LEN * 2 {
        return None;
    }
    let bytes = trimmed.as_bytes();
    let mut out = [0u8; LOOPBACK_TOKEN_LEN];
    for i in 0..LOOPBACK_TOKEN_LEN {
        let hi = hex_nibble(bytes[i * 2])?;
        let lo = hex_nibble(bytes[i * 2 + 1])?;
        out[i] = (hi << 4) | lo;
    }
    Some(out)
}

#[inline]
fn hex_nibble(byte: u8) -> Option<u8> {
    match byte {
        b'0'..=b'9' => Some(byte - b'0'),
        b'a'..=b'f' => Some(byte - b'a' + 10),
        b'A'..=b'F' => Some(byte - b'A' + 10),
        _ => None,
    }
}

pub fn compute_client_proof(token: &[u8; LOOPBACK_TOKEN_LEN], client_uid: u32) -> [u8; 32] {
    let key = hmac::Key::new(hmac::HMAC_SHA256, token);
    let mut ctx = hmac::Context::with_key(&key);
    ctx.update(CLIENT_DOMAIN_SEP);
    ctx.update(&client_uid.to_le_bytes());
    let tag = ctx.sign();
    let mut out = [0u8; 32];
    out.copy_from_slice(tag.as_ref());
    out
}

pub fn verify_client_proof(
    token: &[u8; LOOPBACK_TOKEN_LEN],
    client_uid: u32,
    proof: &[u8],
) -> bool {
    if proof.len() != 32 {
        return false;
    }
    let key = hmac::Key::new(hmac::HMAC_SHA256, token);
    let mut msg = [0u8; CLIENT_DOMAIN_SEP.len() + 4];
    msg[..CLIENT_DOMAIN_SEP.len()].copy_from_slice(CLIENT_DOMAIN_SEP);
    msg[CLIENT_DOMAIN_SEP.len()..].copy_from_slice(&client_uid.to_le_bytes());
    hmac::verify(&key, &msg, proof).is_ok()
}

pub fn compute_server_proof(
    token: &[u8; LOOPBACK_TOKEN_LEN],
    client_uid: u32,
    daemon_uid: u32,
    daemon_pid: i32,
) -> [u8; 32] {
    let key = hmac::Key::new(hmac::HMAC_SHA256, token);
    let mut ctx = hmac::Context::with_key(&key);
    ctx.update(SERVER_DOMAIN_SEP);
    ctx.update(&client_uid.to_le_bytes());
    ctx.update(&daemon_uid.to_le_bytes());
    ctx.update(&daemon_pid.to_le_bytes());
    let tag = ctx.sign();
    let mut out = [0u8; 32];
    out.copy_from_slice(tag.as_ref());
    out
}

pub fn verify_server_proof(
    token: &[u8; LOOPBACK_TOKEN_LEN],
    client_uid: u32,
    daemon_uid: u32,
    daemon_pid: i32,
    proof: &[u8],
) -> bool {
    if proof.len() != 32 {
        return false;
    }
    let key = hmac::Key::new(hmac::HMAC_SHA256, token);
    let mut msg = [0u8; SERVER_DOMAIN_SEP.len() + 12];
    let mut offset = 0usize;
    msg[offset..offset + SERVER_DOMAIN_SEP.len()].copy_from_slice(SERVER_DOMAIN_SEP);
    offset += SERVER_DOMAIN_SEP.len();
    msg[offset..offset + 4].copy_from_slice(&client_uid.to_le_bytes());
    offset += 4;
    msg[offset..offset + 4].copy_from_slice(&daemon_uid.to_le_bytes());
    offset += 4;
    msg[offset..offset + 4].copy_from_slice(&daemon_pid.to_le_bytes());
    hmac::verify(&key, &msg, proof).is_ok()
}

/// Runs server-side mutual HMAC authentication on an accepted loopback TCP socket.
#[cfg(any(target_os = "linux", target_os = "android"))]
pub fn server_authenticate_loopback_fd(
    fd: libc::c_int,
    token: &[u8; LOOPBACK_TOKEN_LEN],
    expected_client_uid: u32,
    daemon_uid: u32,
    daemon_pid: i32,
) -> bool {
    if fd < 0 || expected_client_uid < MIN_AUTHORIZED_APP_UID || daemon_pid <= 0 {
        return false;
    }
    let mut stream = SocketFdStream::new(fd);
    let mut req = [0u8; CLIENT_HANDSHAKE_LEN];
    if stream.read_exact(&mut req).is_err() {
        return false;
    }
    if req[0..4] != LOOPBACK_CLIENT_MAGIC {
        return false;
    }
    if !verify_client_proof(token, expected_client_uid, &req[4..]) {
        return false;
    }

    let server_proof = compute_server_proof(token, expected_client_uid, daemon_uid, daemon_pid);
    let mut reply = [0u8; SERVER_HANDSHAKE_LEN];
    reply[0..4].copy_from_slice(&LOOPBACK_SERVER_MAGIC);
    reply[4..8].copy_from_slice(&daemon_uid.to_le_bytes());
    reply[8..12].copy_from_slice(&daemon_pid.to_le_bytes());
    reply[12..44].copy_from_slice(&server_proof);
    stream.write_all(&reply).is_ok()
}

/// Runs client-side mutual HMAC authentication on a connected loopback TCP socket.
#[cfg(any(target_os = "linux", target_os = "android"))]
pub fn client_authenticate_loopback_fd(
    fd: libc::c_int,
    token: &[u8; LOOPBACK_TOKEN_LEN],
    client_uid: u32,
) -> Result<PeerCredentials, ()> {
    if fd < 0 || client_uid < MIN_AUTHORIZED_APP_UID {
        return Err(());
    }
    let mut stream = SocketFdStream::new(fd);
    let client_proof = compute_client_proof(token, client_uid);
    let mut req = [0u8; CLIENT_HANDSHAKE_LEN];
    req[0..4].copy_from_slice(&LOOPBACK_CLIENT_MAGIC);
    req[4..36].copy_from_slice(&client_proof);
    stream.write_all(&req).map_err(|_| ())?;

    let mut reply = [0u8; SERVER_HANDSHAKE_LEN];
    stream.read_exact(&mut reply).map_err(|_| ())?;
    if reply[0..4] != LOOPBACK_SERVER_MAGIC {
        return Err(());
    }
    let daemon_uid = u32::from_le_bytes([reply[4], reply[5], reply[6], reply[7]]);
    let daemon_pid = i32::from_le_bytes([reply[8], reply[9], reply[10], reply[11]]);
    if !verify_server_proof(token, client_uid, daemon_uid, daemon_pid, &reply[12..44]) {
        return Err(());
    }
    let peer = PeerCredentials {
        pid: daemon_pid,
        uid: daemon_uid,
        gid: daemon_uid,
    };
    if !is_daemon_authorized(peer) {
        return Err(());
    }
    Ok(peer)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn token_hex_roundtrip_and_mutual_hmac_verification() {
        let token = generate_session_token().expect("random token");
        let hex = encode_token_hex(&token);
        assert_eq!(hex.len(), 64);
        assert_eq!(decode_token_hex(&hex), Some(token));
        assert_eq!(decode_token_hex("short"), None);

        let c_proof = compute_client_proof(&token, 10_454);
        assert!(verify_client_proof(&token, 10_454, &c_proof));
        assert!(!verify_client_proof(&token, 10_455, &c_proof));

        let s_proof = compute_server_proof(&token, 10_454, 2_000, 12_345);
        assert!(verify_server_proof(&token, 10_454, 2_000, 12_345, &s_proof));
        assert!(!verify_server_proof(&token, 10_454, 0, 12_345, &s_proof));
        assert!(!verify_server_proof(&token, 10_454, 2_000, 12_346, &s_proof));
    }
}
