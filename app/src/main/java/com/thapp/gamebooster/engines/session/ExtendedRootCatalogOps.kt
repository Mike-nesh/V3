package com.thapp.gamebooster.engines.session

import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.command.ExtendedCatalogSpec
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.core.root.NodeMutationRequest
import com.thapp.gamebooster.core.root.RootNineStepExecutor
import com.thapp.gamebooster.core.root.RootNodeDriver
import com.thapp.gamebooster.infrastructure.ipc.NativeIpcBridge
import com.thapp.gamebooster.infrastructure.ipc.NativeProtocolSupport
import com.thapp.gamebooster.privileged.command.NodePath
import com.thapp.gamebooster.privileged.command.SystemCommand
import kotlinx.coroutines.CancellationException

private const val SUBSYS_VMEM = 5
private const val ROOT_EXTRA_TIMEOUT_MS = 5_000L
private const val MAX_CPU_PROBED = 16
private const val MAX_THERMAL_ZONES_PROBED = 24
private const val MAX_TRIPS_PER_ZONE = 5
private const val MIN_PASSIVE_TRIP_MC = 40_000L
private const val MAX_PASSIVE_BASE_MC = 85_000L
private const val MAX_PASSIVE_CAP_MC = 90_000L
private const val PASSIVE_STEP_MC = 3_000L
private const val DEFAULT_ZRAM_BYTES = 4_294_967_296L
private const val KB_PER_MB = 1024L
private const val GAMING_LMK_MINFREE = "18432,23040,27648,32256,55296,80640"
private const val VSYNC_LOW_LATENCY_NS = "1000000"

internal suspend fun ExtendedRootOps.executeExtendedRootExtraOp(
    op: OperationId,
    value: String?,
    driver: RootNodeDriver,
    executor: RootNineStepExecutor,
): OperationReport? = when (op) {
    OperationId.DESPERTAR_NUCLEOS_PRIME_BIG_ONLINE_1 -> applyWakeBigPrimeCores(driver, executor)
    OperationId.MODO_AHORRO_EN_NUCLEOS_DE_EFICIENCIA -> applyEfficiencyClusterEco(driver, executor)
    OperationId.REDIMENSIONAR_ZRAM_EN_CALIENTE_4_GB -> applyHotResizeZram(value)
    OperationId.COMPACTAR_MEMORIA_RAM_FRAGMENTADA_ANTES_DE_JUGAR -> applyKernelMemoryCompaction()
    OperationId.AJUSTAR_UMBRALES_LOW_MEMORY_KILLER_MINFREE -> applyLmkMinfree(driver, executor)
    OperationId.AJUSTAR_TRIP_POINT_TERMICO_PASIVO_3C_CON_TOPE_90C -> applyPassiveThermalTripShift(driver, executor)
    OperationId.DESACTIVAR_BACKPRESSURE_DE_GPU_EN_SURFACEFLINGER -> applyRootSysProps(
        "SurfaceFlinger disable_backpressure",
        listOf(SystemCommand.SystemProperty.PROP_SF_DISABLE_BACKPRESSURE to "1"),
    )
    OperationId.ACTIVAR_LATCH_UNSIGNALED_EN_SURFACEFLINGER -> applyRootSysProps(
        "SurfaceFlinger latch_unsignaled",
        listOf(SystemCommand.SystemProperty.PROP_SF_LATCH_UNSIGNALED to "1"),
    )
    OperationId.AJUSTAR_PHASE_OFFSETS_VSYNC_DE_SURFACEFLINGER -> applyRootSysProps(
        "SurfaceFlinger VSync phase offsets",
        listOf(
            SystemCommand.SystemProperty.PROP_SF_EARLY_PHASE to VSYNC_LOW_LATENCY_NS,
            SystemCommand.SystemProperty.PROP_SF_EARLY_APP_PHASE to VSYNC_LOW_LATENCY_NS,
            SystemCommand.SystemProperty.PROP_SF_EARLY_GL_PHASE to VSYNC_LOW_LATENCY_NS,
        ),
    )
    else -> null
}

private suspend fun ExtendedRootOps.applyWakeBigPrimeCores(
    driver: RootNodeDriver,
    executor: RootNineStepExecutor,
): OperationReport {
    val cpuMax = linkedMapOf<Int, Long>()
    for (cpu in 0 until MAX_CPU_PROBED) {
        val raw = driver.read("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq")
        raw?.toLongOrNull()?.let { cpuMax[cpu] = it }
    }
    val minMax = cpuMax.values.minOrNull()
    val maxMax = cpuMax.values.maxOrNull()
    if (minMax == null || maxMax == null || maxMax <= minMax) {
        return unsupported("cpuX/online", context.getString(R.string.session_op_soc_no_big_prime))
    }
    val requests = mutableListOf<NodeMutationRequest>()
    for ((cpu, freq) in cpuMax) {
        if (cpu == 0 || freq <= minMax) continue
        val onlineNode = "/sys/devices/system/cpu/cpu$cpu/online"
        if (driver.exists(onlineNode)) {
            requests += NodeMutationRequest(onlineNode, "1", setOf("0", "1"))
        }
    }
    return if (requests.isEmpty()) {
        unsupported("cpuX/online", context.getString(R.string.phase6_reason_node_incompatible))
    } else {
        executor.executeTransaction("R90 Wake big/prime cores", "cpu online (${requests.size} cores)", requests).report
    }
}

private suspend fun ExtendedRootOps.applyEfficiencyClusterEco(
    driver: RootNodeDriver,
    executor: RootNineStepExecutor,
): OperationReport {
    val policies = driver.listDirectories("/sys/devices/system/cpu/cpufreq", "policy")
    if (policies.size < 2) {
        return unsupported("LITTLE cluster eco", context.getString(R.string.session_op_soc_no_big_prime))
    }
    val policyMax = policies.mapNotNull { policy ->
        driver.read("$policy/cpuinfo_max_freq")?.toLongOrNull()?.let { policy to it }
    }
    val highestMax = policyMax.maxOfOrNull { it.second } ?: return unsupported(
        "LITTLE cluster eco",
        context.getString(R.string.phase6_reason_node_incompatible),
    )
    val littlePolicies = policyMax.filter { it.second < highestMax }.map { it.first }
    if (littlePolicies.isEmpty()) {
        return unsupported("LITTLE cluster eco", context.getString(R.string.session_op_soc_no_big_prime))
    }
    val requests = mutableListOf<NodeMutationRequest>()
    for (policy in littlePolicies) {
        val availGovs = driver.read("$policy/scaling_available_governors")
            ?.split(Regex("\\s+"))?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val chosenGov = listOf("schedutil", "powersave").firstOrNull { it in availGovs }
        if (chosenGov != null) {
            requests += NodeMutationRequest("$policy/scaling_governor", chosenGov, availGovs)
        }
        val minCur = driver.read("$policy/scaling_min_freq")?.toLongOrNull()
        val steps = driver.read("$policy/scaling_available_frequencies")
            ?.split(Regex("\\s+"))?.mapNotNull { it.toLongOrNull() }?.filter { it > 0L }?.sorted().orEmpty()
        if (minCur != null && steps.isNotEmpty()) {
            val targetMax = steps.filter { it >= minCur && it <= (steps.last() * 0.75).toLong() }.maxOrNull()
            if (targetMax != null) {
                requests += NodeMutationRequest(
                    "$policy/scaling_max_freq",
                    targetMax.toString(),
                    steps.map { it.toString() }.toSet(),
                )
            }
        }
    }
    return if (requests.isEmpty()) {
        unsupported("LITTLE cluster eco", context.getString(R.string.phase6_reason_node_incompatible))
    } else {
        executor.executeTransaction("R91 Efficiency cluster eco", "LITTLE cpufreq", requests).report
    }
}

private suspend fun ExtendedRootOps.applyHotResizeZram(value: String?): OperationReport {
    val method = "zram0 hot-resize (gb_masterd #5)"
    val targetBytes = value?.toLongOrNull()?.takeIf { it in setOf(2_147_483_648L, 3_221_225_472L, 4_294_967_296L) }
        ?: DEFAULT_ZRAM_BYTES
    val prevRead = rootEngine.execute(SystemCommand.ReadNode(NodePath.of("/sys/block/zram0/disksize")), ROOT_EXTRA_TIMEOUT_MS)
    val prevBytes = prevRead.takeIf { it.isSuccess }?.stdout?.trim()?.toLongOrNull()
        ?: return unsupported(method, context.getString(R.string.phase6_reason_node_incompatible))

    val support = try {
        socket.probeProtocol()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        NativeProtocolSupport.Unavailable
    }
    if (support !is NativeProtocolSupport.GbmdV2) {
        return unsupported(method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    val payload = "device=/sys/block/zram0;size=$targetBytes"
    val controlReply = try {
        socket.sendCommand(SUBSYS_VMEM, NativeIpcBridge.CONTROL, payload)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    val wrote = controlReply?.successful == true && controlReply.body.contains("size_written=1")
    if (!wrote) {
        return failed(method, controlReply?.body?.ifBlank { controlReply.statusText } ?: "ZRAM resize rejected (insufficient RAM headroom or unsupported)")
    }
    val verifyReply = runCatching {
        socket.sendCommand(SUBSYS_VMEM, NativeIpcBridge.QUERY, payload)
    }.getOrNull()
    val verified = verifyReply?.successful == true && verifyReply.body.contains("size_in_effect=1")
    if (verified && prevBytes > 0L && prevBytes != targetBytes) {
        journal.recordRecoveryEntry(
            ExtendedRecoveryRecord(
                key = "daemon:5:zram_size",
                kind = ExtendedRecoveryRecord.KIND_DAEMON,
                previousValue = SUBSYS_VMEM.toString(),
                extra = "${NativeIpcBridge.CONTROL}|device=/sys/block/zram0;size=$prevBytes",
            ),
        )
    }
    val prevGb = String.format(java.util.Locale.US, "%.2f GB", prevBytes / (1024.0 * 1024.0 * 1024.0))
    val afterGb = String.format(java.util.Locale.US, "%.2f GB", targetBytes / (1024.0 * 1024.0 * 1024.0))
    return OperationReport(
        action = method,
        method = method,
        authorizationRequirement = OperationReport.AuthorizationRequirement.ROOT,
        compatibility = OperationReport.CompatibilityAssessment.SUPPORTED,
        execution = if (verified) OperationReport.ExecutionOutcome.APPLIED else OperationReport.ExecutionOutcome.FAILED,
        verification = if (verified) VerificationStatus.APPLIED_VERIFIED else VerificationStatus.FAILED,
        previousState = "zram0=$prevGb",
        newState = "zram0=$afterGb",
        reversible = verified && prevBytes > 0L,
        restoration = null,
        error = null,
    )
}

private suspend fun ExtendedRootOps.applyKernelMemoryCompaction(): OperationReport {
    val method = "vm.compact_memory"
    val beforeKb = readRootMemAvailableKb()
    val res = rootEngine.execute(
        SystemCommand.MaintenanceAction(SystemCommand.MaintenanceAction.Kind.COMPACT_MEMORY),
        ROOT_EXTRA_TIMEOUT_MS,
    )
    if (!res.isSuccess) {
        val missing = res.stderr.contains("missing", ignoreCase = true) || res.stderr.contains("not writable", ignoreCase = true)
        return if (missing) {
            unsupported(method, context.getString(R.string.phase6_reason_node_incompatible))
        } else {
            failed(method, res.shortSummary(context))
        }
    }
    val afterKb = readRootMemAvailableKb()
    return OperationReport(
        action = method,
        method = "/proc/sys/vm/compact_memory=1",
        authorizationRequirement = OperationReport.AuthorizationRequirement.ROOT,
        compatibility = OperationReport.CompatibilityAssessment.SUPPORTED,
        execution = OperationReport.ExecutionOutcome.APPLIED,
        verification = VerificationStatus.APPLIED_VERIFIED,
        previousState = "MemAvailable=${beforeKb?.div(KB_PER_MB) ?: "?"} MB",
        newState = "MemAvailable=${afterKb?.div(KB_PER_MB) ?: "?"} MB (compacted)",
        reversible = false,
        restoration = null,
        error = null,
    )
}

private suspend fun ExtendedRootOps.applyLmkMinfree(
    driver: RootNodeDriver,
    executor: RootNineStepExecutor,
): OperationReport {
    val node = ExtendedCatalogSpec.NODE_LMK_MINFREE
    if (!driver.exists(node)) {
        return unsupported("lowmemorykiller/minfree", context.getString(R.string.phase6_reason_node_incompatible))
    }
    val req = NodeMutationRequest(node, GAMING_LMK_MINFREE) { ExtendedCatalogSpec.validValue(node, it) }
    return executor.executeTransaction("R110 LMK minfree", node, listOf(req)).report
}

private suspend fun ExtendedRootOps.applyPassiveThermalTripShift(
    driver: RootNodeDriver,
    executor: RootNineStepExecutor,
): OperationReport {
    val method = "thermal passive trip (+3C, cap 90C)"
    val listRes = rootEngine.execute(SystemCommand.ListNodes(SystemCommand.Directory.THERMAL), ROOT_EXTRA_TIMEOUT_MS)
    if (!listRes.isSuccess) {
        return unsupported(method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    val zones = listRes.stdout.lineSequence().map(String::trim).filter { it.startsWith("thermal_zone") }.take(MAX_THERMAL_ZONES_PROBED)
    val requests = mutableListOf<NodeMutationRequest>()
    for (zone in zones) {
        for (idx in 0 until MAX_TRIPS_PER_ZONE) {
            val typePath = "/sys/class/thermal/$zone/trip_point_${idx}_type"
            val typeRes = rootEngine.execute(SystemCommand.ReadNode(NodePath.of(typePath)), ROOT_EXTRA_TIMEOUT_MS)
            if (!typeRes.isSuccess || typeRes.stdout.trim() != "passive") continue
            val tempPath = "/sys/class/thermal/$zone/trip_point_${idx}_temp"
            val tempRes = rootEngine.execute(SystemCommand.ReadNode(NodePath.of(tempPath)), ROOT_EXTRA_TIMEOUT_MS)
            val currentMc = tempRes.takeIf { it.isSuccess }?.stdout?.trim()?.toLongOrNull() ?: continue
            if (currentMc !in MIN_PASSIVE_TRIP_MC..MAX_PASSIVE_BASE_MC) continue
            val targetMc = minOf(currentMc + PASSIVE_STEP_MC, MAX_PASSIVE_CAP_MC)
            if (targetMc > currentMc) {
                requests += NodeMutationRequest(tempPath, targetMc.toString()) {
                    it.toLongOrNull()?.let { v -> v in MIN_PASSIVE_TRIP_MC..MAX_PASSIVE_CAP_MC } == true
                }
            }
        }
    }
    if (requests.isEmpty()) {
        return unsupported(method, context.getString(R.string.phase6_reason_node_incompatible))
    }
    // Apply only the first writable passive trip point cleanly (most kernels lock thermal trips read-only).
    for (req in requests) {
        val result = executor.executeTransaction("R127 Thermal passive trip", req.path, listOf(req))
        if (result.report.wasVerified) return result.report
    }
    return unsupported(method, context.getString(R.string.phase6_reason_node_incompatible))
}

private suspend fun ExtendedRootOps.applyRootSysProps(
    method: String,
    props: List<Pair<String, String>>,
): OperationReport {
    val snapshots = mutableListOf<ExtendedRecoveryRecord>()
    val beforePairs = mutableListOf<String>()
    for ((name, _) in props) {
        val read = rootEngine.execute(SystemCommand.SystemProperty(name, null), ROOT_EXTRA_TIMEOUT_MS)
        if (!read.isSuccess) return failed(method, read.shortSummary(context))
        val prev = read.stdout.trim()
        beforePairs += "$name=${prev.ifEmpty { "(default)" }}"
        snapshots += ExtendedRecoveryRecord(
            key = "sysprop:$name",
            kind = ExtendedRecoveryRecord.KIND_SYSPROP,
            previousValue = prev,
            extra = name,
        )
    }
    if (!journal.recordAll(snapshots)) {
        return failed(method, "Recovery snapshot could not be saved")
    }
    val afterPairs = mutableListOf<String>()
    var allVerified = true
    for ((name, target) in props) {
        val setRes = rootEngine.execute(SystemCommand.SystemProperty(name, target), ROOT_EXTRA_TIMEOUT_MS)
        val observed = setRes.stdout.trim()
        afterPairs += "$name=$observed"
        if (!setRes.isSuccess || observed != target) {
            allVerified = false
        }
    }
    return OperationReport(
        action = method,
        method = "setprop (${props.joinToString(",") { it.first }})",
        authorizationRequirement = OperationReport.AuthorizationRequirement.ROOT,
        compatibility = OperationReport.CompatibilityAssessment.SUPPORTED,
        execution = if (allVerified) OperationReport.ExecutionOutcome.APPLIED else OperationReport.ExecutionOutcome.FAILED,
        verification = if (allVerified) VerificationStatus.APPLIED_VERIFIED else VerificationStatus.FAILED,
        previousState = beforePairs.joinToString(", "),
        newState = afterPairs.joinToString(", "),
        reversible = allVerified,
        restoration = null,
        error = null,
    )
}

private suspend fun ExtendedRootOps.readRootMemAvailableKb(): Long? {
    val res = rootEngine.execute(SystemCommand.ReadNode(NodePath.of("/proc/meminfo")), ROOT_EXTRA_TIMEOUT_MS)
    val line = if (res.isSuccess) res.stdout.lineSequence().firstOrNull { it.startsWith("MemAvailable:") } else null
    return line?.let { Regex("\\d+").find(it)?.value?.toLongOrNull() }
}
