package com.thapp.gamebooster.engines.session

import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbConnectionTransport
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelOrchestrator
import com.thapp.gamebooster.infrastructure.adb_wireless.RemoteInputPairingService
import com.thapp.gamebooster.infrastructure.ipc.LocalSocketClientAdapter
import com.thapp.gamebooster.infrastructure.ipc.NativeIpcBridge
import com.thapp.gamebooster.infrastructure.ipc.NativeProtocolSupport
import com.thapp.gamebooster.infrastructure.system_apis.WifiLowLatencyAdapter
import com.thapp.gamebooster.privileged.command.CommandResult
import com.thapp.gamebooster.privileged.command.ExecutionChannel
import com.thapp.gamebooster.privileged.command.PackageName
import com.thapp.gamebooster.privileged.command.SystemCommand
import com.thapp.gamebooster.privileged.root.RootEngine
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

private const val EXT_TIMEOUT_MS = 5_000L
private const val DAEMON_CPU = 1
private const val DAEMON_IO = 2
private const val DAEMON_POWER = 3
private const val DAEMON_MEM = 4
private const val DAEMON_FREEZER = 6
private const val DAEMON_GFX = 8
private const val DAEMON_NET = 9
private const val DAEMON_ADAPTIVE = 12
private const val DAEMON_ISOLATION = 13
private const val DAEMON_KERNEL = 14
private val DAEMON_TUNABLE_SUBSYSTEMS = listOf(
    DAEMON_CPU, DAEMON_IO, DAEMON_POWER, DAEMON_MEM, DAEMON_FREEZER,
    DAEMON_GFX, DAEMON_NET, DAEMON_ADAPTIVE, DAEMON_ISOLATION, DAEMON_KERNEL,
)

@Singleton
class ExtendedSessionCoordinator @Inject constructor(
    internal val journal: NativeRecoveryJournal,
    private val root: RootEngine,
    private val adbTunnel: AdbTunnelOrchestrator,
    private val adbPairing: RemoteInputPairingService,
    private val wifiLowLatency: WifiLowLatencyAdapter,
    private val socket: LocalSocketClientAdapter,
) {
    fun hasPendingRecovery(): Boolean = journal.hasPendingExtended() || wifiLowLatency.held

    fun hasActionRecovery(actionNumber: Int): Boolean =
        journal.loadExtendedAll().any { it.ownerActionNumber == actionNumber }

    internal suspend fun <T> withActionNumber(
        actionNumber: Int,
        block: suspend () -> T,
    ): T {
        val previousActionNumber = journal.activeActionNumber
        journal.activeActionNumber = actionNumber
        return try {
            block()
        } finally {
            journal.activeActionNumber = previousActionNumber
        }
    }

    suspend fun restoreAction(
        actionNumber: Int,
        preferredMode: AuthorizationMode,
    ): Boolean {
        val entries = journal.loadExtendedAll().filter { it.ownerActionNumber == actionNumber }
        if (entries.isEmpty()) return false
        val restored = restoreEntries(entries, preferredMode)
        return restored && !hasActionRecovery(actionNumber)
    }

    suspend fun runCommand(command: SystemCommand, preferredMode: AuthorizationMode): CommandResult {
        if (command.requiresRoot || preferredMode == AuthorizationMode.ROOT_DIRECT) {
            return root.execute(command, EXT_TIMEOUT_MS)
        }
        val state = adbPairing.pairingState.value as? AdbPairingState.Connected
        if (state == null || !adbTunnel.isTunnelTransportOperational()) {
            return CommandResult(
                command,
                command.description,
                -1,
                "",
                "ADB shell channel unavailable",
                false,
                0L,
                ExecutionChannel.NONE,
                "ADB shell channel unavailable",
            )
        }
        val channel = if (state.transport == AdbConnectionTransport.LEGACY_RSA) {
            ExecutionChannel.SHELL_LEGACY
        } else {
            ExecutionChannel.SHELL_TLS
        }
        return adbTunnel.execute(command, EXT_TIMEOUT_MS, channel)
    }

    suspend fun restoreAll(preferredMode: AuthorizationMode): Boolean {
        wifiLowLatency.releaseWifiLowLatency()
        val daemonRestored = restoreDaemonSubsystems(socket)
        return restoreEntries(journal.loadExtendedAll(), preferredMode) && daemonRestored
    }

    private suspend fun restoreEntries(
        entries: List<ExtendedRecoveryRecord>,
        preferredMode: AuthorizationMode,
    ): Boolean {
        var allOk = true
        for (entry in entries.asReversed()) {
            val ok = when (entry.kind) {
                ExtendedRecoveryRecord.KIND_NETPOLICY -> restoreNetpolicy(entry, preferredMode)
                ExtendedRecoveryRecord.KIND_APPOP -> restoreAppOp(entry, preferredMode)
                ExtendedRecoveryRecord.KIND_WIFICTL_SCAN -> restoreWifiScan(entry, preferredMode)
                ExtendedRecoveryRecord.KIND_WIFICTL_PS -> restoreWifiPowerSave(entry)
                ExtendedRecoveryRecord.KIND_AFFINITY -> restoreProcessAffinity(entry)
                ExtendedRecoveryRecord.KIND_PRIORITY -> restoreProcessPriority(entry)
                ExtendedRecoveryRecord.KIND_DAEMON -> restoreDaemonEntry(entry)
                ExtendedRecoveryRecord.KIND_SYSPROP -> restoreSysProp(entry)
                ExtendedRecoveryRecord.KIND_SF_HW_OVERLAY -> restoreSfHwOverlay(preferredMode)
                else -> true
            }
            if (ok) journal.removeExtended(entry.key) else allOk = false
        }
        return allOk
    }

    private suspend fun restoreNetpolicy(entry: ExtendedRecoveryRecord, mode: AuthorizationMode): Boolean {
        val uid = entry.key.removePrefix("net:").toIntOrNull() ?: return true
        val prevRestricted = entry.previousValue.toBoolean()
        val res = runCommand(SystemCommand.NetpolicyRestrict(uid, prevRestricted), mode)
        return res.isSuccess
    }

    private suspend fun restoreAppOp(entry: ExtendedRecoveryRecord, mode: AuthorizationMode): Boolean {
        val pkgName = entry.key.removePrefix("appop:")
        val pkg = runCatching { PackageName.of(pkgName) }.getOrNull() ?: return true
        val useRunAny = entry.extra.toBoolean()
        val kind = when {
            entry.previousValue == "ignore" && useRunAny -> SystemCommand.AppOpControl.Kind.SET_RUN_ANY_IGNORE
            entry.previousValue == "ignore" -> SystemCommand.AppOpControl.Kind.SET_RUN_BG_IGNORE
            entry.previousValue == "default" && useRunAny -> SystemCommand.AppOpControl.Kind.SET_RUN_ANY_DEFAULT
            useRunAny -> SystemCommand.AppOpControl.Kind.SET_RUN_ANY_ALLOW
            else -> SystemCommand.AppOpControl.Kind.SET_RUN_BG_ALLOW
        }
        val res = runCommand(SystemCommand.AppOpControl(kind, pkg), mode)
        runCommand(SystemCommand.AppOpControl(SystemCommand.AppOpControl.Kind.SET_INACTIVE_FALSE, pkg), mode)
        return res.isSuccess
    }

    private suspend fun restoreWifiScan(entry: ExtendedRecoveryRecord, mode: AuthorizationMode): Boolean {
        val action = if (entry.previousValue == "off") {
            SystemCommand.WifiControl.Action.SET_SCAN_THROTTLE_OFF
        } else {
            SystemCommand.WifiControl.Action.SET_SCAN_THROTTLE_ON
        }
        return runCommand(SystemCommand.WifiControl(action), mode).isSuccess
    }

    private suspend fun restoreWifiPowerSave(entry: ExtendedRecoveryRecord): Boolean {
        val action = if (entry.previousValue == "off") {
            SystemCommand.WifiControl.Action.SET_POWER_SAVE_OFF
        } else {
            SystemCommand.WifiControl.Action.SET_POWER_SAVE_ON
        }
        return root.execute(SystemCommand.WifiControl(action), EXT_TIMEOUT_MS).isSuccess
    }

    private suspend fun restoreProcessAffinity(entry: ExtendedRecoveryRecord): Boolean =
        parsePidStart(entry.extra)?.let { (pid, startTick) ->
            val res = root.execute(
                SystemCommand.ProcessAffinity(pid, startTick, entry.previousValue),
                EXT_TIMEOUT_MS,
            )
            res.isSuccess || isProcessGone(res)
        } ?: true

    private suspend fun restoreProcessPriority(entry: ExtendedRecoveryRecord): Boolean =
        parsePidStart(entry.extra)?.let { (pid, startTick) ->
            val nice = entry.previousValue.toIntOrNull() ?: 0
            val res = root.execute(SystemCommand.ProcessPriority(pid, startTick, nice), EXT_TIMEOUT_MS)
            res.isSuccess || isProcessGone(res)
        } ?: true

    private suspend fun restoreDaemonEntry(entry: ExtendedRecoveryRecord): Boolean {
        val subsystemId = entry.previousValue.toIntOrNull() ?: return true
        val support = try {
            socket.probeProtocol()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            NativeProtocolSupport.Unavailable
        }
        if (support !is NativeProtocolSupport.GbmdV2) return true
        val parts = entry.extra.split('|', limit = 2)
        val opcode = parts.getOrNull(0)?.toIntOrNull() ?: NativeIpcBridge.RESTORE_TUNING
        val payload = parts.getOrNull(1).orEmpty()
        val reply = try {
            socket.sendCommand(subsystemId, opcode, payload)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        return reply == null || reply.successful || reply.status == 5
    }

    private suspend fun restoreSysProp(entry: ExtendedRecoveryRecord): Boolean {
        val propName = entry.extra.takeIf { it in SystemCommand.SystemProperty.ALLOWED_PROPERTIES } ?: return true
        val res = root.execute(SystemCommand.SystemProperty(propName, entry.previousValue), EXT_TIMEOUT_MS)
        return res.isSuccess
    }

    private suspend fun restoreSfHwOverlay(mode: AuthorizationMode): Boolean {
        val res = runCommand(SystemCommand.SurfaceFlingerControl(disableHwOverlays = false), mode)
        return res.isSuccess
    }
}

private fun parsePidStart(extra: String): Pair<Int, String>? {
    val parts = extra.split(':', limit = 2)
    val pid = parts.takeIf { it.size == 2 }?.get(0)?.toIntOrNull()
    return if (pid != null) pid to parts[1] else null
}

private fun isProcessGone(res: CommandResult): Boolean =
    res.stderr.contains("Identity changed", true) || res.stderr.contains("exited", true)

private suspend fun restoreDaemonSubsystems(socket: LocalSocketClientAdapter): Boolean {
    val support = try {
        socket.probeProtocol()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        NativeProtocolSupport.Unavailable
    }
    return if (support !is NativeProtocolSupport.GbmdV2) true else sendDaemonRestore(socket)
}

private suspend fun sendDaemonRestore(socket: LocalSocketClientAdapter): Boolean = try {
    var ok = true
    socket.updateSessionTarget(false, -1, 0)
    for (subsystemId in DAEMON_TUNABLE_SUBSYSTEMS) {
        val reply = socket.sendCommand(subsystemId, NativeIpcBridge.RESTORE_TUNING, "")
        // Status 5 = capability-unavailable (subsystem unsupported on this SoC); don't fail global restore.
        if (!reply.successful && reply.status != 5) {
            ok = false
        }
    }
    ok
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    false
}
