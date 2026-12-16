package com.thapp.gamebooster.ui.adb

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbDiscoveredService
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelState
import com.thapp.gamebooster.infrastructure.adb_wireless.MdnsAdbDiscovery
import com.thapp.gamebooster.infrastructure.adb_wireless.RemoteInputPairingService
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal const val API_LOCAL_NETWORK_PERMISSION = 37
internal const val ADB_RECONNECT_CHECK_MS = 18_000L
private const val ADB_DISCOVERY_WAIT_MS = 6_000L
internal const val ADB_PORT_DIGITS = 5
private const val MIN_ADB_PORT = 1024
private const val MAX_ADB_PORT = 65535

@Composable
internal fun AdbPortSelector(
    value: String,
    onValueChange: (String) -> Unit,
    labelRes: Int = R.string.adb_ui_legacy_port_label,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    ObsidianTextField(
        value = value,
        onValueChange = { onValueChange(it.filter(Char::isDigit).take(ADB_PORT_DIGITS)) },
        label = stringResource(labelRes),
        modifier = modifier,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        enabled = enabled,
    )
}

internal fun isTlsSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

internal fun wirelessDebuggingEnabled(context: Context): Boolean =
    isTlsSupported() && runCatching {
        Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
    }.getOrDefault(false)

internal fun canAutoUseLocalNetwork(context: Context): Boolean =
    Build.VERSION.SDK_INT < API_LOCAL_NETWORK_PERMISSION || ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_LOCAL_NETWORK,
    ) == PackageManager.PERMISSION_GRANTED

internal fun shouldAutoReconnect(
    permissionGranted: Boolean,
    service: RemoteInputPairingService,
    connecting: Boolean,
    pairing: Boolean,
): Boolean {
    if (!isTlsSupported() || !permissionGranted || !service.canAutomaticallyReconnect()) return false
    if (connecting || pairing || service.isOperationInProgress()) return false
    val state = service.pairingState.value
    if (state is AdbPairingState.Connected) return false
    return state !is AdbPairingState.AuthorizationRevoked
}

internal suspend fun discoverOwnConnectionPort(
    discovery: MdnsAdbDiscovery,
    pairing: RemoteInputPairingService,
): Int? {
    val addresses = localDeviceIpAddresses()
    val cached = selectOwnAdbConnectPort(discovery.services.value, addresses)
    if (cached != null) return cached
    val found = if (discovery.start()) {
        withTimeoutOrNull(ADB_DISCOVERY_WAIT_MS) {
            discovery.services.first { services -> selectOwnAdbConnectPort(services, addresses) != null }
        }
    } else null
    return found?.let { selectOwnAdbConnectPort(it, addresses) } ?: pairing.lastVerifiedPort()
}

enum class ConnectionCenterStatus {
    DISCONNECTED,
    NEEDS_ACTIVATION,
    PAIRING,
    CONNECTING,
    PAIRED_NEEDS_CONNECTION,
    CONNECTED_VERIFIED,
    ADB_VERIFIED_TUNNEL_INACTIVE,
    PERMISSION_REVOKED,
    ERROR,
    NOT_COMPATIBLE,
}

internal fun connectionCenterStatus(
    pairing: AdbPairingState,
    tunnel: AdbTunnelState,
    attempted: Boolean,
): ConnectionCenterStatus = when {
    pairing is AdbPairingState.Unsupported -> ConnectionCenterStatus.NOT_COMPATIBLE
    pairing is AdbPairingState.AuthorizationRevoked -> ConnectionCenterStatus.PERMISSION_REVOKED
    tunnel is AdbTunnelState.Ready || tunnel is AdbTunnelState.VipGrace ->
        ConnectionCenterStatus.CONNECTED_VERIFIED
    pairing == AdbPairingState.Pairing -> ConnectionCenterStatus.PAIRING
    pairing == AdbPairingState.Connecting ||
        tunnel is AdbTunnelState.Starting ||
        tunnel is AdbTunnelState.Recovering -> ConnectionCenterStatus.CONNECTING
    pairing is AdbPairingState.Failure || tunnel is AdbTunnelState.Failed ||
        tunnel is AdbTunnelState.RestorationPending -> ConnectionCenterStatus.ERROR
    pairing is AdbPairingState.Connected -> ConnectionCenterStatus.ADB_VERIFIED_TUNNEL_INACTIVE
    pairing == AdbPairingState.PairedAwaitingConnection -> ConnectionCenterStatus.PAIRED_NEEDS_CONNECTION
    attempted -> ConnectionCenterStatus.DISCONNECTED
    else -> ConnectionCenterStatus.NEEDS_ACTIVATION
}

internal fun selectOwnAdbConnectPort(
    services: List<AdbDiscoveredService>,
    ownAddresses: Set<String>,
): Int? {
    val localAddresses = ownAddresses.map { it.substringBefore('%').lowercase(Locale.ROOT) }.toSet()
    return services.asReversed().firstOrNull { entry ->
        !entry.pairing &&
            entry.port in MIN_ADB_PORT..MAX_ADB_PORT &&
            entry.hostAddress?.substringBefore('%')?.lowercase(Locale.ROOT) in localAddresses
    }?.port
}

internal fun localDeviceIpAddresses(): Set<String> {
    val loopback = setOf("127.0.0.1", "::1")
    return runCatching {
        val allInterfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching loopback
        buildSet {
            addAll(loopback)
            Collections.list(allInterfaces).forEach { network ->
                Collections.list(network.inetAddresses).forEach { address ->
                    address.hostAddress?.let { add(it.substringBefore('%')) }
                }
            }
        }
    }.getOrDefault(loopback)
}
