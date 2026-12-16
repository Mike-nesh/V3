package com.thapp.gamebooster.ui.adb

import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbNotificationPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelState
import com.thapp.gamebooster.ui.navigation.AppRoute

data class AdbSetupStepsState(
    val tls: Boolean,
    val wirelessEnabled: Boolean,
    val center: ConnectionCenterStatus,
    val pairing: AdbPairingState,
    val notification: AdbNotificationPairingState,
    val tunnel: AdbTunnelState,
    val message: String,
    val connectionMessage: String,
    val connecting: Boolean,
    val localNetworkDenied: Boolean,
    val vipUnlocked: Boolean = false,
) : UiState {
    val tunnelActive: Boolean
        get() = tunnel is AdbTunnelState.Ready || tunnel is AdbTunnelState.VipGrace

    val verified: Boolean
        get() = center == ConnectionCenterStatus.CONNECTED_VERIFIED ||
            center == ConnectionCenterStatus.ADB_VERIFIED_TUNNEL_INACTIVE

    fun stepsDone(): List<Boolean> {
        if (!tls) return listOf(verified, verified)
        val paired = verified || pairing == AdbPairingState.PairedAwaitingConnection ||
            pairing == AdbPairingState.Connecting || notification is AdbNotificationPairingState.Successful
        return listOf(paired || wirelessEnabled, paired, verified)
    }
}

internal class AdbScreenActions(
    val openDeveloperSettings: () -> Unit,
    val openNotificationSettings: () -> Unit,
    val pairFromNotification: () -> Unit,
    val cancelNotification: () -> Unit,
    val pairManually: (String, CharArray) -> Unit,
    val connect: (String) -> Unit,
    val stopTunnel: () -> Unit,
    val onNavigate: (AppRoute) -> Unit,
)

sealed interface AdbSetupIntent : UiIntent {
    data object Refresh : AdbSetupIntent
    data object StopTunnel : AdbSetupIntent
    data object StopNotificationPairing : AdbSetupIntent
    data object NotificationPermissionDenied : AdbSetupIntent
    data class Pair(val port: String, val code: CharArray) : AdbSetupIntent
    data class Connect(val port: String) : AdbSetupIntent
}

sealed interface AdbSetupEffect : UiEffect
