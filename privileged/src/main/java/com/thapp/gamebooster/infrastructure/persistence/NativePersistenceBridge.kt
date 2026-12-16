package com.thapp.gamebooster.infrastructure.persistence

import com.thapp.gamebooster.infrastructure.ipc.NativeIpcBridge
import java.io.IOException

data class NativeProfileRecord(
    val packageName: String,
    val displayName: String,
    val targetFps: Int?,
    val preferredRefreshRateHz: Float?,
    val preferredResolution: String?,
    val thermalMode: Int,
    val preferredDns: String?,
    val doNotDisturbEnabled: Boolean,
    val gameMode: Int,
)

data class NativeProfileSnapshot(
    val selectedPackage: String?,
    val profiles: List<NativeProfileRecord>,
)

data class NativeTuningRecord(
    val key: String,
    val before: String,
    val requested: String,
    val boot: Int,
    val ownerActionNumber: Int?,
)

data class NativeExtendedRecord(
    val key: String,
    val kind: String,
    val previousValue: String,
    val extra: String,
    val ownerActionNumber: Int?,
)

data class NativeJournalSnapshot(
    val generation: Long,
    val txState: Int,
    val sessionPackage: String?,
    val sessionChannel: String?,
    val tuningEntries: List<NativeTuningRecord>,
    val extendedEntries: List<NativeExtendedRecord>,
)

data class NativeRollbackStep(
    val stepKind: Int,
    val entry: NativeTuningRecord,
)

data class NativeRollbackPlan(
    val generation: Long,
    val txState: Int,
    val steps: List<NativeRollbackStep>,
)

data class NativeRollbackCompletion(
    val generation: Long,
    val txState: Int,
    val remainingForFilter: Int,
    val totalRemaining: Int,
)

data class NativeGuardTicket(
    val ticketId: String,
    val actionId: String,
    val actionLabel: String,
    val startedMonoMs: Long,
    val deadlineMonoMs: Long,
    val startedWallMs: Long,
    val bootCount: Int,
)

class NativePersistenceException(
    val errorCode: Int,
    message: String,
) : IOException(message)

/**
 * Lightweight JNI bridge into `libgb_vpn_core.so` (Rust `persistence` module).
 * All binary schema encoding, CRC32 verification, domain validation, transaction
 * state machine transitions, guard ticket persistence, and crash-safe atomic file
 * I/O (`write` + `fsync` + `rename` + `fsync(parent)`) live exclusively in Rust.
 */
@Suppress("TooManyFunctions")
object NativePersistenceBridge {
    const val ERR_OK = 0
    const val ERR_INVALID_INPUT = -1
    const val ERR_INVALID_PACKAGE = -2
    const val ERR_INVALID_DISPLAY_NAME = -3
    const val ERR_INVALID_TARGET_FPS = -4
    const val ERR_INVALID_REFRESH_RATE = -5
    const val ERR_CORRUPT = -6
    const val ERR_IO = -7
    const val ERR_NOT_FOUND = -8
    const val ERR_LIMIT_EXCEEDED = -9
    const val ERR_DUPLICATE_KEY = -10

    const val THERMAL_SYSTEM_DEFAULT = 0
    const val THERMAL_BALANCED = 1
    const val THERMAL_PERFORMANCE = 2

    const val GAME_MODE_PERFORMANCE = 2
    const val GAME_MODE_BATTERY = 3

    const val TX_IDLE = 0
    const val TX_PREPARING = 1
    const val TX_PREPARED = 2
    const val TX_APPLYING = 3
    const val TX_COMMITTED = 4
    const val TX_ROLLING_BACK = 5
    const val TX_ROLLBACK_PENDING = 6
    const val TX_CORRUPTED = 7

    const val STEP_RESTORE_STANDARD = 0
    const val STEP_RESTORE_ANGLE = 1
    const val STEP_SKIP_DIFFERENT_BOOT = 2
    const val STEP_ERROR_UNKNOWN_BOOT = 3
    const val STEP_ERROR_INCOMPLETE_ANGLE_PAIR = 4

    const val NO_OWNER_ACTION = -1

    val isAvailable: Boolean
        get() = NativeIpcBridge.isAvailable

    // ---------- Profiles ----------

    fun loadProfileSnapshot(path: String): NativeProfileSnapshot {
        ensureLoaded()
        val selectedSlot = arrayOfNulls<String>(1)
        val rawList = ArrayList<Any>()
        val rc = nativeLoadProfileSnapshot(path, selectedSlot, rawList)
        throwIfError(rc, "loadProfileSnapshot")
        return NativeProfileSnapshot(
            selectedPackage = selectedSlot[0],
            profiles = castList(rawList),
        )
    }

    fun getProfile(path: String, packageName: String): NativeProfileRecord? {
        ensureLoaded()
        val foundSlot = BooleanArray(1)
        val rawList = ArrayList<Any>(1)
        val rc = nativeGetProfile(path, packageName, foundSlot, rawList)
        throwIfError(rc, "getProfile")
        return if (foundSlot[0]) rawList.firstOrNull() as? NativeProfileRecord else null
    }

    fun upsertProfile(
        path: String,
        profile: NativeProfileRecord,
        select: Boolean,
    ): NativeProfileSnapshot {
        ensureLoaded()
        val selectedSlot = arrayOfNulls<String>(1)
        val rawList = ArrayList<Any>()
        val rc = nativeUpsertProfile(
            path = path,
            packageName = profile.packageName,
            displayName = profile.displayName,
            hasTargetFps = profile.targetFps != null,
            targetFps = profile.targetFps ?: 0,
            hasRefreshRate = profile.preferredRefreshRateHz != null,
            refreshRateHz = profile.preferredRefreshRateHz ?: 0f,
            preferredResolution = profile.preferredResolution,
            thermalMode = profile.thermalMode,
            preferredDns = profile.preferredDns,
            doNotDisturbEnabled = profile.doNotDisturbEnabled,
            gameMode = profile.gameMode,
            select = select,
            outSelected = selectedSlot,
            outProfiles = rawList,
        )
        throwIfError(rc, "upsertProfile")
        return NativeProfileSnapshot(
            selectedPackage = selectedSlot[0],
            profiles = castList(rawList),
        )
    }

    fun removeProfile(path: String, packageName: String): Pair<Boolean, NativeProfileSnapshot> {
        ensureLoaded()
        val removedSlot = BooleanArray(1)
        val selectedSlot = arrayOfNulls<String>(1)
        val rawList = ArrayList<Any>()
        val rc = nativeRemoveProfile(path, packageName, removedSlot, selectedSlot, rawList)
        throwIfError(rc, "removeProfile")
        return removedSlot[0] to NativeProfileSnapshot(
            selectedPackage = selectedSlot[0],
            profiles = castList(rawList),
        )
    }

    fun quarantineProfileStore(
        path: String,
        timestampMs: Long = System.currentTimeMillis(),
    ): String {
        ensureLoaded()
        val archivedSlot = arrayOfNulls<String>(1)
        val rc = nativeQuarantineProfileStore(path, timestampMs, archivedSlot)
        throwIfError(rc, "quarantineProfileStore")
        return archivedSlot[0] ?: throw NativePersistenceException(
            ERR_IO,
            "Native quarantine did not return archived filename.",
        )
    }

    fun encodeProfileBase64(profile: NativeProfileRecord): String {
        ensureLoaded()
        val outSlot = arrayOfNulls<String>(1)
        val rc = nativeEncodeProfileBase64(
            packageName = profile.packageName,
            displayName = profile.displayName,
            hasTargetFps = profile.targetFps != null,
            targetFps = profile.targetFps ?: 0,
            hasRefreshRate = profile.preferredRefreshRateHz != null,
            refreshRateHz = profile.preferredRefreshRateHz ?: 0f,
            preferredResolution = profile.preferredResolution,
            thermalMode = profile.thermalMode,
            preferredDns = profile.preferredDns,
            doNotDisturbEnabled = profile.doNotDisturbEnabled,
            gameMode = profile.gameMode,
            outBase64 = outSlot,
        )
        throwIfError(rc, "encodeProfileBase64")
        return outSlot[0] ?: throw NativePersistenceException(
            ERR_IO,
            "Native profile Base64 encoding returned empty slot.",
        )
    }

    fun decodeProfileBase64(encoded: String): NativeProfileRecord? {
        if (!isAvailable || encoded.isBlank()) return null
        val rawList = ArrayList<Any>(1)
        val rc = nativeDecodeProfileBase64(encoded, rawList)
        if (rc != ERR_OK) return null
        return rawList.firstOrNull() as? NativeProfileRecord
    }

    // ---------- Unified Recovery Journal & Transactions ----------

    fun loadJournal(path: String): NativeJournalSnapshot {
        ensureLoaded()
        val genSlot = LongArray(1)
        val stateSlot = IntArray(1)
        val metaSlots = arrayOfNulls<String>(2)
        val tuningRaw = ArrayList<Any>()
        val extendedRaw = ArrayList<Any>()
        val rc = nativeLoadJournal(path, genSlot, stateSlot, metaSlots, tuningRaw, extendedRaw)
        throwIfError(rc, "loadJournal")
        return NativeJournalSnapshot(
            generation = genSlot[0],
            txState = stateSlot[0],
            sessionPackage = metaSlots[0],
            sessionChannel = metaSlots[1],
            tuningEntries = castList(tuningRaw),
            extendedEntries = castList(extendedRaw),
        )
    }

    fun hasPendingRecovery(path: String): Boolean {
        ensureLoaded()
        val pendingSlot = BooleanArray(1)
        val rc = nativeHasPendingRecovery(path, pendingSlot)
        throwIfError(rc, "hasPendingRecovery")
        return pendingSlot[0]
    }

    fun setSessionMetadata(
        path: String,
        sessionPackage: String?,
        sessionChannel: String?,
    ) {
        ensureLoaded()
        val rc = nativeSetSessionMetadata(path, sessionPackage, sessionChannel)
        throwIfError(rc, "setSessionMetadata")
    }

    fun replaceTuningEntries(
        path: String,
        entries: List<NativeTuningRecord>,
        txState: Int = if (entries.isEmpty()) TX_IDLE else TX_COMMITTED,
    ): Long {
        ensureLoaded()
        val count = entries.size
        val keys = Array(count) { entries[it].key }
        val befores = Array(count) { entries[it].before }
        val requesteds = Array(count) { entries[it].requested }
        val boots = IntArray(count) { entries[it].boot }
        val owners = IntArray(count) { entries[it].ownerActionNumber ?: NO_OWNER_ACTION }
        val genSlot = LongArray(1)
        val rc = nativeReplaceTuningEntries(path, keys, befores, requesteds, boots, owners, txState, genSlot)
        throwIfError(rc, "replaceTuningEntries")
        return genSlot[0]
    }

    fun recordExtendedEntries(
        path: String,
        entries: List<NativeExtendedRecord>,
    ): Boolean {
        ensureLoaded()
        val count = entries.size
        val keys = Array(count) { entries[it].key }
        val kinds = Array(count) { entries[it].kind }
        val prevs = Array(count) { entries[it].previousValue }
        val extras = Array(count) { entries[it].extra }
        val owners = IntArray(count) { entries[it].ownerActionNumber ?: NO_OWNER_ACTION }
        val recordedSlot = BooleanArray(1)
        val rc = nativeRecordExtendedEntries(path, keys, kinds, prevs, extras, owners, recordedSlot)
        throwIfError(rc, "recordExtendedEntries")
        return recordedSlot[0]
    }

    fun removeExtendedEntry(path: String, key: String): Boolean {
        ensureLoaded()
        val removedSlot = BooleanArray(1)
        val rc = nativeRemoveExtendedEntry(path, key, removedSlot)
        throwIfError(rc, "removeExtendedEntry")
        return removedSlot[0]
    }

    fun beginApplyTransaction(
        path: String,
        entries: List<NativeTuningRecord>,
    ): Long {
        ensureLoaded()
        val count = entries.size
        val keys = Array(count) { entries[it].key }
        val befores = Array(count) { entries[it].before }
        val requesteds = Array(count) { entries[it].requested }
        val boots = IntArray(count) { entries[it].boot }
        val owners = IntArray(count) { entries[it].ownerActionNumber ?: NO_OWNER_ACTION }
        val genSlot = LongArray(1)
        val rc = nativeBeginApplyTransaction(path, keys, befores, requesteds, boots, owners, genSlot)
        throwIfError(rc, "beginApplyTransaction")
        return genSlot[0]
    }

    fun commitApplyTransaction(path: String): Long {
        ensureLoaded()
        val genSlot = LongArray(1)
        val rc = nativeCommitApplyTransaction(path, genSlot)
        throwIfError(rc, "commitApplyTransaction")
        return genSlot[0]
    }

    fun beginRollbackPlan(
        path: String,
        currentBoot: Int,
        filterKeys: Set<String>? = null,
    ): NativeRollbackPlan {
        ensureLoaded()
        val filterArr = filterKeys?.toTypedArray()
        val genSlot = LongArray(1)
        val stateSlot = IntArray(1)
        val stepsRaw = ArrayList<Any>()
        val rc = nativeBeginRollbackPlan(path, currentBoot, filterArr, genSlot, stateSlot, stepsRaw)
        throwIfError(rc, "beginRollbackPlan")
        return NativeRollbackPlan(
            generation = genSlot[0],
            txState = stateSlot[0],
            steps = castList(stepsRaw),
        )
    }

    fun completeRollback(
        path: String,
        resolvedKeys: Collection<String>,
        filterKeys: Set<String>? = null,
    ): NativeRollbackCompletion {
        ensureLoaded()
        val resolvedArr = resolvedKeys.toTypedArray()
        val filterArr = filterKeys?.toTypedArray()
        val genSlot = LongArray(1)
        val stateSlot = IntArray(1)
        val countsSlot = IntArray(2)
        val rc = nativeCompleteRollback(path, resolvedArr, filterArr, genSlot, stateSlot, countsSlot)
        throwIfError(rc, "completeRollback")
        return NativeRollbackCompletion(
            generation = genSlot[0],
            txState = stateSlot[0],
            remainingForFilter = countsSlot[0],
            totalRemaining = countsSlot[1],
        )
    }

    // ---------- Persistent PostOptimizeGuard Registry ----------

    fun listGuardTickets(path: String): List<NativeGuardTicket> {
        ensureLoaded()
        val raw = ArrayList<Any>()
        val rc = nativeGuardList(path, raw)
        throwIfError(rc, "listGuardTickets")
        return castList(raw)
    }

    fun registerGuardTicket(
        path: String,
        ticket: NativeGuardTicket,
    ): List<NativeGuardTicket> {
        ensureLoaded()
        val raw = ArrayList<Any>()
        val rc = nativeGuardRegister(
            path = path,
            ticketId = ticket.ticketId,
            actionId = ticket.actionId,
            actionLabel = ticket.actionLabel,
            startedMonoMs = ticket.startedMonoMs,
            deadlineMonoMs = ticket.deadlineMonoMs,
            startedWallMs = ticket.startedWallMs,
            bootCount = ticket.bootCount,
            outTickets = raw,
        )
        throwIfError(rc, "registerGuardTicket")
        return castList(raw)
    }

    fun takeGuardTicket(
        path: String,
        ticketId: String,
    ): Pair<NativeGuardTicket?, List<NativeGuardTicket>> {
        ensureLoaded()
        val takenFlag = BooleanArray(1)
        val takenRaw = ArrayList<Any>(1)
        val remainingRaw = ArrayList<Any>()
        val rc = nativeGuardTake(path, ticketId, takenFlag, takenRaw, remainingRaw)
        throwIfError(rc, "takeGuardTicket")
        val taken = if (takenFlag[0]) takenRaw.firstOrNull() as? NativeGuardTicket else null
        return taken to castList(remainingRaw)
    }

    fun drainExpiredGuardTickets(
        path: String,
        nowMonoMs: Long,
        currentBoot: Int,
    ): Pair<List<NativeGuardTicket>, List<NativeGuardTicket>> {
        ensureLoaded()
        val expiredRaw = ArrayList<Any>()
        val remainingRaw = ArrayList<Any>()
        val rc = nativeGuardDrainExpired(path, nowMonoMs, currentBoot, expiredRaw, remainingRaw)
        throwIfError(rc, "drainExpiredGuardTickets")
        return castList<NativeGuardTicket>(expiredRaw) to castList(remainingRaw)
    }

    fun clearAllGuardTickets(path: String): List<NativeGuardTicket> {
        ensureLoaded()
        val removedRaw = ArrayList<Any>()
        val rc = nativeGuardClearAll(path, removedRaw)
        throwIfError(rc, "clearAllGuardTickets")
        return castList(removedRaw)
    }

    // ---------- Internal Helpers & JNI Factories ----------

    private fun ensureLoaded() {
        if (!isAvailable) {
            throw NativePersistenceException(
                ERR_IO,
                "Native persistence library libgb_vpn_core is unavailable.",
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> castList(raw: ArrayList<Any>): List<T> {
        val result = ArrayList<T>(raw.size)
        for (item in raw) {
            result.add(item as T)
        }
        return result
    }

    private fun throwIfError(rc: Int, op: String) {
        if (rc == ERR_OK) return
        throw NativePersistenceException(rc, "Native persistence error ($op, rc=$rc).")
    }

    @Suppress("LongParameterList", "UnusedPrivateMember")
    @JvmStatic
    private fun createProfileRecord(
        packageName: String,
        displayName: String,
        hasTargetFps: Boolean,
        targetFps: Int,
        hasRefreshRate: Boolean,
        refreshRateHz: Float,
        preferredResolution: String?,
        thermalMode: Int,
        preferredDns: String?,
        doNotDisturbEnabled: Boolean,
        gameMode: Int,
    ): Any = NativeProfileRecord(
        packageName = packageName,
        displayName = displayName,
        targetFps = if (hasTargetFps) targetFps else null,
        preferredRefreshRateHz = if (hasRefreshRate) refreshRateHz else null,
        preferredResolution = preferredResolution,
        thermalMode = thermalMode,
        preferredDns = preferredDns,
        doNotDisturbEnabled = doNotDisturbEnabled,
        gameMode = gameMode,
    )

    @Suppress("UnusedPrivateMember")
    @JvmStatic
    private fun createTuningRecord(
        key: String,
        before: String,
        requested: String,
        boot: Int,
        ownerActionNumber: Int,
    ): Any = NativeTuningRecord(
        key = key,
        before = before,
        requested = requested,
        boot = boot,
        ownerActionNumber = ownerActionNumber.takeIf { it > 0 },
    )

    @Suppress("UnusedPrivateMember")
    @JvmStatic
    private fun createExtendedRecord(
        key: String,
        kind: String,
        previousValue: String,
        extra: String,
        ownerActionNumber: Int,
    ): Any = NativeExtendedRecord(
        key = key,
        kind = kind,
        previousValue = previousValue,
        extra = extra,
        ownerActionNumber = ownerActionNumber.takeIf { it > 0 },
    )

    @Suppress("LongParameterList", "UnusedPrivateMember")
    @JvmStatic
    private fun createRollbackStep(
        stepKind: Int,
        key: String,
        before: String,
        requested: String,
        boot: Int,
        ownerActionNumber: Int,
    ): Any = NativeRollbackStep(
        stepKind = stepKind,
        entry = NativeTuningRecord(
            key = key,
            before = before,
            requested = requested,
            boot = boot,
            ownerActionNumber = ownerActionNumber.takeIf { it > 0 },
        ),
    )

    @Suppress("LongParameterList", "UnusedPrivateMember")
    @JvmStatic
    private fun createGuardTicket(
        ticketId: String,
        actionId: String,
        actionLabel: String,
        startedMonoMs: Long,
        deadlineMonoMs: Long,
        startedWallMs: Long,
        bootCount: Int,
    ): Any = NativeGuardTicket(
        ticketId = ticketId,
        actionId = actionId,
        actionLabel = actionLabel,
        startedMonoMs = startedMonoMs,
        deadlineMonoMs = deadlineMonoMs,
        startedWallMs = startedWallMs,
        bootCount = bootCount,
    )

    // ---------- Native JNI Declarations ----------

    @JvmStatic
    external fun nativeLoadProfileSnapshot(
        path: String,
        outSelected: Array<String?>,
        outProfiles: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeGetProfile(
        path: String,
        packageName: String,
        outFound: BooleanArray,
        outProfiles: ArrayList<Any>,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeUpsertProfile(
        path: String,
        packageName: String,
        displayName: String,
        hasTargetFps: Boolean,
        targetFps: Int,
        hasRefreshRate: Boolean,
        refreshRateHz: Float,
        preferredResolution: String?,
        thermalMode: Int,
        preferredDns: String?,
        doNotDisturbEnabled: Boolean,
        gameMode: Int,
        select: Boolean,
        outSelected: Array<String?>,
        outProfiles: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeRemoveProfile(
        path: String,
        packageName: String,
        outRemoved: BooleanArray,
        outSelected: Array<String?>,
        outProfiles: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeQuarantineProfileStore(
        path: String,
        timestampMs: Long,
        outArchivedName: Array<String?>,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeEncodeProfileBase64(
        packageName: String,
        displayName: String,
        hasTargetFps: Boolean,
        targetFps: Int,
        hasRefreshRate: Boolean,
        refreshRateHz: Float,
        preferredResolution: String?,
        thermalMode: Int,
        preferredDns: String?,
        doNotDisturbEnabled: Boolean,
        gameMode: Int,
        outBase64: Array<String?>,
    ): Int

    @JvmStatic
    external fun nativeDecodeProfileBase64(
        encoded: String,
        outProfiles: ArrayList<Any>,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeLoadJournal(
        path: String,
        outGen: LongArray,
        outState: IntArray,
        outMeta: Array<String?>,
        outTuning: ArrayList<Any>,
        outExtended: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeHasPendingRecovery(
        path: String,
        outPending: BooleanArray,
    ): Int

    @JvmStatic
    external fun nativeSetSessionMetadata(
        path: String,
        sessionPackage: String?,
        sessionChannel: String?,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeReplaceTuningEntries(
        path: String,
        keys: Array<String>,
        befores: Array<String>,
        requesteds: Array<String>,
        boots: IntArray,
        owners: IntArray,
        txState: Int,
        outGen: LongArray,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeRecordExtendedEntries(
        path: String,
        keys: Array<String>,
        kinds: Array<String>,
        prevValues: Array<String>,
        extras: Array<String>,
        owners: IntArray,
        outRecorded: BooleanArray,
    ): Int

    @JvmStatic
    external fun nativeRemoveExtendedEntry(
        path: String,
        key: String,
        outRemoved: BooleanArray,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeBeginApplyTransaction(
        path: String,
        keys: Array<String>,
        befores: Array<String>,
        requesteds: Array<String>,
        boots: IntArray,
        owners: IntArray,
        outGen: LongArray,
    ): Int

    @JvmStatic
    external fun nativeCommitApplyTransaction(
        path: String,
        outGen: LongArray,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeBeginRollbackPlan(
        path: String,
        currentBoot: Int,
        filterKeys: Array<String>?,
        outGen: LongArray,
        outState: IntArray,
        outSteps: ArrayList<Any>,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeCompleteRollback(
        path: String,
        resolvedKeys: Array<String>,
        filterKeys: Array<String>?,
        outGen: LongArray,
        outState: IntArray,
        outCounts: IntArray,
    ): Int

    @JvmStatic
    external fun nativeGuardList(
        path: String,
        outTickets: ArrayList<Any>,
    ): Int

    @Suppress("LongParameterList")
    @JvmStatic
    external fun nativeGuardRegister(
        path: String,
        ticketId: String,
        actionId: String,
        actionLabel: String,
        startedMonoMs: Long,
        deadlineMonoMs: Long,
        startedWallMs: Long,
        bootCount: Int,
        outTickets: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeGuardTake(
        path: String,
        ticketId: String,
        outTakenFlag: BooleanArray,
        outTakenTicket: ArrayList<Any>,
        outRemaining: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeGuardDrainExpired(
        path: String,
        nowMonoMs: Long,
        currentBoot: Int,
        outExpired: ArrayList<Any>,
        outRemaining: ArrayList<Any>,
    ): Int

    @JvmStatic
    external fun nativeGuardClearAll(
        path: String,
        outRemoved: ArrayList<Any>,
    ): Int
}
