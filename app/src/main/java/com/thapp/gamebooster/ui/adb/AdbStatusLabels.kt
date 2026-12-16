package com.thapp.gamebooster.ui.adb

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbConnectionTransport
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbNotificationPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelState
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.PillTone

internal fun adbCenterLabel(status: ConnectionCenterStatus): Int = when (status) {
    ConnectionCenterStatus.DISCONNECTED -> R.string.adb_ui_center_disconnected
    ConnectionCenterStatus.NEEDS_ACTIVATION -> R.string.adb_ui_center_needs_activation
    ConnectionCenterStatus.PAIRING -> R.string.adb_ui_center_pairing
    ConnectionCenterStatus.CONNECTING -> R.string.adb_ui_center_connecting
    ConnectionCenterStatus.PAIRED_NEEDS_CONNECTION -> R.string.adb_ui_center_paired_needs_conn
    ConnectionCenterStatus.CONNECTED_VERIFIED -> R.string.adb_ui_center_connected_verified
    ConnectionCenterStatus.ADB_VERIFIED_TUNNEL_INACTIVE -> R.string.adb_ui_center_adb_verified_inactive
    ConnectionCenterStatus.PERMISSION_REVOKED -> R.string.adb_ui_center_permission_revoked
    ConnectionCenterStatus.ERROR -> R.string.adb_ui_center_error
    ConnectionCenterStatus.NOT_COMPATIBLE -> R.string.adb_ui_center_not_compatible
}

internal fun adbCenterTone(status: ConnectionCenterStatus): PillTone = when (status) {
    ConnectionCenterStatus.CONNECTED_VERIFIED -> PillTone.Emerald
    ConnectionCenterStatus.PERMISSION_REVOKED,
    ConnectionCenterStatus.ERROR,
    -> PillTone.Crimson
    ConnectionCenterStatus.NEEDS_ACTIVATION,
    ConnectionCenterStatus.DISCONNECTED,
    ConnectionCenterStatus.NOT_COMPATIBLE,
    -> PillTone.Amber
    ConnectionCenterStatus.PAIRING,
    ConnectionCenterStatus.CONNECTING,
    ConnectionCenterStatus.PAIRED_NEEDS_CONNECTION,
    ConnectionCenterStatus.ADB_VERIFIED_TUNNEL_INACTIVE,
    -> PillTone.Sky
}

internal fun adbMessageBannerTone(state: AdbSetupStepsState): BannerTone = when {
    state.tunnelActive -> BannerTone.Success
    state.center == ConnectionCenterStatus.ERROR ||
        state.center == ConnectionCenterStatus.PERMISSION_REVOKED -> BannerTone.Danger
    state.center == ConnectionCenterStatus.NOT_COMPATIBLE -> BannerTone.Caution
    else -> BannerTone.Info
}

@Composable
internal fun adbPairingLabel(pairing: AdbPairingState): String = when (pairing) {
    is AdbPairingState.Connected -> when (pairing.transport) {
        AdbConnectionTransport.LEGACY_RSA -> stringResource(R.string.adb_ui_pairing_connected_rsa, pairing.port)
        AdbConnectionTransport.TLS -> stringResource(R.string.adb_ui_pairing_connected_tls, pairing.port)
    }
    AdbPairingState.Pairing -> stringResource(R.string.adb_ui_pairing_in_progress)
    AdbPairingState.Connecting -> stringResource(R.string.adb_ui_pairing_connecting)
    AdbPairingState.PairedAwaitingConnection -> stringResource(R.string.adb_ui_pairing_saved_unverified)
    is AdbPairingState.AuthorizationRevoked -> stringResource(R.string.adb_ui_pairing_revoked)
    else -> stringResource(R.string.adb_ui_pairing_unverified)
}

internal fun adbPairingTone(pairing: AdbPairingState, verified: Boolean): PillTone = when {
    verified -> PillTone.Emerald
    pairing is AdbPairingState.AuthorizationRevoked || pairing is AdbPairingState.Failure -> PillTone.Crimson
    pairing == AdbPairingState.Pairing || pairing == AdbPairingState.Connecting -> PillTone.Sky
    else -> PillTone.Amber
}

@Composable
internal fun adbTunnelLabel(tunnel: AdbTunnelState): String = when (tunnel) {
    AdbTunnelState.Inactive -> stringResource(R.string.adb_ui_tunnel_inactive)
    AdbTunnelState.VipRequired -> stringResource(R.string.adb_ui_tunnel_vip_required)
    AdbTunnelState.PairingRequired -> stringResource(R.string.adb_ui_tunnel_pairing_required)
    is AdbTunnelState.Starting -> stringResource(R.string.adb_ui_tunnel_starting, tunnel.port)
    is AdbTunnelState.Ready -> stringResource(R.string.adb_ui_tunnel_ready, tunnel.capabilities.size)
    is AdbTunnelState.VipGrace -> stringResource(R.string.adb_ui_tunnel_vip_grace)
    is AdbTunnelState.Recovering -> stringResource(R.string.adb_ui_tunnel_recovering, tunnel.attempt)
    is AdbTunnelState.RestorationPending -> stringResource(R.string.adb_ui_tunnel_restoration_pending)
    is AdbTunnelState.Failed -> stringResource(R.string.adb_ui_tunnel_failed, tunnel.reason)
}

internal fun adbTunnelTone(tunnel: AdbTunnelState, active: Boolean): PillTone = when {
    active -> PillTone.Emerald
    tunnel is AdbTunnelState.Failed -> PillTone.Crimson
    tunnel is AdbTunnelState.Starting || tunnel is AdbTunnelState.Recovering -> PillTone.Sky
    else -> PillTone.Amber
}

@Composable
internal fun adbNotificationLabel(state: AdbNotificationPairingState): String = when (state) {
    AdbNotificationPairingState.Inactive -> stringResource(R.string.adb_ui_notif_state_inactive)
    AdbNotificationPairingState.Searching -> stringResource(R.string.adb_ui_notif_state_searching)
    is AdbNotificationPairingState.Ready -> stringResource(R.string.adb_ui_notif_state_ready, state.port)
    AdbNotificationPairingState.Pairing -> stringResource(R.string.adb_ui_notif_state_pairing)
    AdbNotificationPairingState.Successful -> stringResource(R.string.adb_ui_notif_state_success)
    is AdbNotificationPairingState.Failed -> state.message
}

internal fun adbNotificationTone(state: AdbNotificationPairingState): PillTone = when (state) {
    AdbNotificationPairingState.Successful -> PillTone.Emerald
    is AdbNotificationPairingState.Failed -> PillTone.Crimson
    AdbNotificationPairingState.Inactive -> PillTone.Neutral
    AdbNotificationPairingState.Searching,
    is AdbNotificationPairingState.Ready,
    AdbNotificationPairingState.Pairing,
    -> PillTone.Sky
}
