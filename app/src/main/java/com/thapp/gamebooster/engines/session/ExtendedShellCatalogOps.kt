package com.thapp.gamebooster.engines.session

import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.command.ExtendedCatalogSpec
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.infrastructure.ipc.NativeIpcBridge
import com.thapp.gamebooster.infrastructure.ipc.NativeProtocolSupport
import com.thapp.gamebooster.privileged.command.PackageName
import com.thapp.gamebooster.privileged.command.SettingKey
import com.thapp.gamebooster.privileged.command.SystemCommand
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

private const val XIAOMI_JOYOSE_PKG = "com.xiaomi.joyose"
private const val NANOS_PER_MS = 1_000_000.0
private const val MAX_VALID_FRAME_MS = 1_000.0
private const val MIN_VALID_FRAME_MS = 1.0
private const val DEFAULT_DISPLAY_HZ = 60

internal suspend fun ExtendedShellOps.enableCachedAppsFreezer(
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
    tx: TransactionApplier,
): OperationReport {
    val method = "cached_apps_freezer"
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        return unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    val globalKey = ExtendedCatalogSpec.KEY_CACHED_APPS_FREEZER
    val globalRead = runner.run(SystemCommand.ReadValue(SettingKey.of(globalKey)), mode)
    if (globalRead.isSuccess && globalRead.stdout.trim() in setOf("enabled", "disabled", "default", "null")) {
        val out = tx.applyChanges(listOf(globalKey to "enabled"))
        if (out.verified) return fromOutcome(mode, "settings global $globalKey=enabled", out)
    }
    val devKey = ExtendedCatalogSpec.KEY_DEVCFG_USE_FREEZER
    val devRead = runner.run(SystemCommand.ReadValue(SettingKey.of(devKey)), mode)
    return if (devRead.isSuccess) {
        fromOutcome(mode, "device_config activity_manager_native_boot use_freezer=true", tx.applyChanges(listOf(devKey to "true")))
    } else {
        unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    }
}

internal suspend fun ExtendedShellOps.disableNetworkScoring(
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
    tx: TransactionApplier,
): OperationReport {
    val candidates = listOf(
        ExtendedCatalogSpec.KEY_NET_RECOMMENDATIONS,
        ExtendedCatalogSpec.KEY_NET_SCORING_UI,
    )
    val changes = mutableListOf<Pair<String, String>>()
    for (key in candidates) {
        val read = runner.run(SystemCommand.ReadValue(SettingKey.of(key)), mode)
        if (read.isSuccess && read.stdout.trim() in setOf("0", "1")) {
            changes += key to "0"
        }
    }
    return if (changes.isEmpty()) {
        unsupported(mode, "network_scoring", context.getString(R.string.phase6_reason_node_incompatible))
    } else {
        fromOutcome(mode, "settings global ${changes.joinToString(",") { "${it.first}=0" }}", tx.applyChanges(changes))
    }
}

internal suspend fun ExtendedShellOps.enableUpdatableGpuDriver(
    pkg: String,
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
    tx: TransactionApplier,
): OperationReport {
    val method = "updatable_driver_opt_in"
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        return unsupported(mode, method, context.getString(R.string.session_op_android_10_required))
    }
    if (pkg == SessionTuningEngine.DEFAULT_PACKAGE || runCatching { PackageName.of(pkg) }.isFailure) {
        return failed(mode, method, context.getString(R.string.screen_requires_game))
    }
    val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        ExtendedCatalogSpec.KEY_UPDATABLE_DRIVER_OPT_IN
    } else {
        ExtendedCatalogSpec.KEY_GAME_DRIVER_OPT_IN
    }
    val read = runner.run(SystemCommand.ReadValue(SettingKey.of(key)), mode)
    if (!read.isSuccess) {
        return unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    val current = read.stdout.trim()
        .takeIf { it.isNotEmpty() && it != "null" }
        ?.split(',')
        ?.filter { it.isNotBlank() }
        .orEmpty()
    val updated = (current + pkg).distinct().joinToString(",")
    return fromOutcome(mode, "settings global $key", tx.applyChanges(listOf(key to updated)))
}

internal suspend fun ExtendedShellOps.disableHwOverlays(
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
): OperationReport {
    val method = "SurfaceFlinger 1008 (disable HW overlays)"
    val jKey = "sf:hw_overlays"
    val rec = ExtendedRecoveryRecord(jKey, ExtendedRecoveryRecord.KIND_SF_HW_OVERLAY, "0")
    if (!journal.recordRecoveryEntry(rec)) {
        return failed(mode, method, "Recovery snapshot could not be saved")
    }
    val res = runner.run(SystemCommand.SurfaceFlingerControl(disableHwOverlays = true), mode)
    val deniedBySelinux = res.stdout.contains("SecurityException", ignoreCase = true) ||
        res.stderr.contains("SecurityException", ignoreCase = true) ||
        res.stderr.contains("Permission Denial", ignoreCase = true)
    val parcelError = res.stdout.contains("Error", ignoreCase = true) && !res.stdout.contains("00000000")
    if (!res.isSuccess || deniedBySelinux || parcelError) {
        journal.removeExtended(jKey)
        return OperationReport.notExecuted(
            action = method,
            method = method,
            reason = if (deniedBySelinux) {
                context.getString(R.string.screen_requires_root)
            } else {
                res.stderr.trim().ifEmpty { res.stdout.trim().ifEmpty { context.getString(R.string.phase6_reason_node_incompatible) } }
            },
            authorizationRequirement = if (mode == AuthorizationMode.ROOT_DIRECT) {
                OperationReport.AuthorizationRequirement.ROOT
            } else {
                OperationReport.AuthorizationRequirement.SHELL
            },
            verificationStatus = if (deniedBySelinux) VerificationStatus.AUTHORIZATION_DENIED else VerificationStatus.FAILED,
        )
    }
    return verifiedReport(
        mode = mode,
        method = method,
        before = "hw_overlays=enabled",
        after = "hw_overlays=disabled (GPU compose)",
        verified = true,
        restored = false,
    )
}

internal suspend fun ExtendedShellOps.enableGameAdaptiveBattery(
    pkg: String,
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
    tx: TransactionApplier,
): OperationReport {
    val method = "adaptive_battery + active standby bucket"
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        return unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    if (pkg == SessionTuningEngine.DEFAULT_PACKAGE || runCatching { PackageName.of(pkg) }.isFailure) {
        return failed(mode, method, context.getString(R.string.screen_requires_game))
    }
    val userId = runner.run(SystemCommand.CurrentUser, mode).stdout.trim().toIntOrNull() ?: 0
    val changes = mutableListOf<Pair<String, String>>()
    val batRead = runner.run(SystemCommand.ReadValue(SettingKey.of(ExtendedCatalogSpec.KEY_ADAPTIVE_BATTERY)), mode)
    if (batRead.isSuccess && batRead.stdout.trim() in setOf("0", "1", "null")) {
        changes += ExtendedCatalogSpec.KEY_ADAPTIVE_BATTERY to "1"
    }
    changes += "standby:$userId:$pkg" to "10"
    return fromOutcome(mode, method, tx.applyChanges(changes))
}

internal suspend fun ExtendedShellOps.measureSurfaceFlingerComposition(
    pkg: String,
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
): OperationReport {
    val method = "SurfaceFlinger --latency"
    if (pkg == SessionTuningEngine.DEFAULT_PACKAGE || runCatching { PackageName.of(pkg) }.isFailure) {
        return failed(mode, method, context.getString(R.string.screen_requires_game))
    }
    val layersRes = runner.run(SystemCommand.SurfaceLayers, mode)
    if (!layersRes.isSuccess) {
        return failed(mode, method, layersRes.shortSummary(context))
    }
    val layer = layersRes.stdout.lineSequence()
        .map(String::trim)
        .filter { it.contains(pkg) && it.length <= 128 }
        .firstOrNull { it.contains("SurfaceView", ignoreCase = true) }
        ?: layersRes.stdout.lineSequence()
            .map(String::trim)
            .firstOrNull { it.contains(pkg) && it.length <= 128 }
        ?: return unsupported(mode, method, context.getString(R.string.session_message_open_the_game_to_read_its_process_88))

    val displayHz = context.getSystemService(DisplayManager::class.java)
        ?.getDisplay(Display.DEFAULT_DISPLAY)?.mode?.refreshRate?.roundToInt() ?: DEFAULT_DISPLAY_HZ

    // Try gb_masterd 11_telemetry_daemon first if running!
    val daemonSummary = queryTelemetryDaemonLayer(layer, displayHz)
    if (daemonSummary != null) {
        return OperationReport.notExecuted(
            action = method,
            method = "$method (gb_masterd #11)",
            reason = daemonSummary,
            authorizationRequirement = if (mode == AuthorizationMode.ROOT_DIRECT) {
                OperationReport.AuthorizationRequirement.ROOT
            } else {
                OperationReport.AuthorizationRequirement.SHELL
            },
            verificationStatus = VerificationStatus.APPLIED_VERIFIED,
        )
    }

    val latRes = runner.run(SystemCommand.SurfaceLatency(layer), mode)
    if (!latRes.isSuccess) return failed(mode, method, latRes.shortSummary(context))
    val summary = summarizeLatencyDump(latRes.stdout)
        ?: return unsupported(mode, method, context.getString(R.string.session_message_open_the_game_to_read_its_process_88))
    return OperationReport.notExecuted(
        action = method,
        method = method,
        reason = summary,
        authorizationRequirement = if (mode == AuthorizationMode.ROOT_DIRECT) {
            OperationReport.AuthorizationRequirement.ROOT
        } else {
            OperationReport.AuthorizationRequirement.SHELL
        },
        verificationStatus = VerificationStatus.APPLIED_VERIFIED,
    )
}

internal suspend fun ExtendedShellOps.mitigateXiaomiJoyose(
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
): OperationReport {
    val method = "Xiaomi Joyose (appops)"
    if (!isXiaomiFamily()) {
        return unsupported(mode, method, context.getString(R.string.session_op_requires_xiaomi))
    }
    val installed = runCatching { context.packageManager.getPackageInfo(XIAOMI_JOYOSE_PKG, 0) }.isSuccess
    if (!installed) {
        return unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    return applyHibernateAppOp(XIAOMI_JOYOSE_PKG, hibernate = true, mode = mode, runner = runner)
}

internal suspend fun ExtendedShellOps.xiaomiPowerKeeperHighPerf(
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
    tx: TransactionApplier,
): OperationReport {
    val method = "Xiaomi PowerKeeper"
    if (!isXiaomiFamily()) {
        return unsupported(mode, method, context.getString(R.string.session_op_requires_xiaomi))
    }
    val changes = mutableListOf<Pair<String, String>>()
    val perfRead = runner.run(SystemCommand.ReadValue(SettingKey.of(ExtendedCatalogSpec.KEY_XIAOMI_POWER_PERF)), mode)
    if (perfRead.isSuccess && perfRead.stdout.trim() in setOf("0", "1")) {
        changes += ExtendedCatalogSpec.KEY_XIAOMI_POWER_PERF to "1"
    }
    val gpuRead = runner.run(SystemCommand.ReadValue(SettingKey.of(ExtendedCatalogSpec.KEY_XIAOMI_GPU_TUNER)), mode)
    if (gpuRead.isSuccess && gpuRead.stdout.trim() in setOf("true", "false")) {
        changes += ExtendedCatalogSpec.KEY_XIAOMI_GPU_TUNER to "true"
    }
    if (changes.isEmpty()) {
        val speedRead = runner.run(SystemCommand.ReadValue(SettingKey.of(ExtendedCatalogSpec.KEY_SPEED_MODE)), mode)
        if (speedRead.isSuccess && speedRead.stdout.trim() in setOf("0", "1")) {
            changes += ExtendedCatalogSpec.KEY_SPEED_MODE to "1"
        }
    }
    return if (changes.isEmpty()) {
        unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    } else {
        fromOutcome(mode, "MIUI/HyperOS ${changes.joinToString(",") { "${it.first}=${it.second}" }}", tx.applyChanges(changes))
    }
}

internal suspend fun ExtendedShellOps.samsungMitigateGos(
    mode: AuthorizationMode,
    runner: PrivilegedRunner,
    tx: TransactionApplier,
): OperationReport {
    val method = "Samsung One UI GOS"
    if (!Build.MANUFACTURER.lowercase(Locale.ROOT).contains("samsung")) {
        return unsupported(mode, method, context.getString(R.string.session_op_requires_samsung))
    }
    val changes = mutableListOf<Pair<String, String>>()
    val altPerf = runner.run(SystemCommand.ReadValue(SettingKey.of(ExtendedCatalogSpec.KEY_SAMSUNG_GAME_AUTO_TEMP)), mode)
    if (altPerf.isSuccess && altPerf.stdout.trim() in setOf("0", "1")) {
        changes += ExtendedCatalogSpec.KEY_SAMSUNG_GAME_AUTO_TEMP to "0"
    }
    val enhCpu = runner.run(SystemCommand.ReadValue(SettingKey.of(ExtendedCatalogSpec.KEY_SAMSUNG_ENHANCED_CPU)), mode)
    if (enhCpu.isSuccess && enhCpu.stdout.trim() in setOf("0", "1")) {
        changes += ExtendedCatalogSpec.KEY_SAMSUNG_ENHANCED_CPU to "1"
    }
    return if (changes.isEmpty()) {
        unsupported(mode, method, context.getString(R.string.phase6_reason_node_incompatible))
    } else {
        fromOutcome(mode, "One UI ${changes.joinToString(",") { "${it.first}=${it.second}" }}", tx.applyChanges(changes))
    }
}

private suspend fun ExtendedShellOps.queryTelemetryDaemonLayer(layer: String, hz: Int): String? {
    val support = try {
        socket.probeProtocol()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        NativeProtocolSupport.Unavailable
    }
    if (support !is NativeProtocolSupport.GbmdV2) return null
    val reply = try {
        socket.sendCommand(11, NativeIpcBridge.QUERY, "layer=$layer;hz=$hz")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    return reply?.takeIf { it.successful && it.body.contains("latest_ms=") }?.body
}

private fun summarizeLatencyDump(stdout: String): String? {
    val timestamps = stdout.lineSequence()
        .drop(1)
        .mapNotNull { line ->
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size < 3) return@mapNotNull null
            val present = cols[1].toLongOrNull() ?: return@mapNotNull null
            present.takeIf { it > 0L && it != Long.MAX_VALUE }
        }
        .toList()
    if (timestamps.size < 4) return null
    val deltasMs = timestamps.zipWithNext { a, b -> (b - a) / NANOS_PER_MS }
        .filter { it in MIN_VALID_FRAME_MS..MAX_VALID_FRAME_MS }
        .sorted()
    if (deltasMs.isEmpty()) return null
    val avgMs = deltasMs.average()
    val p95Ms = deltasMs[((deltasMs.size - 1) * 95) / 100]
    val maxMs = deltasMs.last()
    val fps = if (avgMs > 0.0) 1000.0 / avgMs else 0.0
    return String.format(
        Locale.US,
        "samples=%d, fps=%.1f, avg=%.2fms, p95=%.2fms, max=%.2fms",
        deltasMs.size,
        fps,
        avgMs,
        p95Ms,
        maxMs,
    )
}
