package com.thapp.gamebooster.engines.session

import android.content.Context
import android.util.Log
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.command.TuningSpec
import com.thapp.gamebooster.infrastructure.persistence.NativeExtendedRecord
import com.thapp.gamebooster.infrastructure.persistence.NativeJournalSnapshot
import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceBridge
import com.thapp.gamebooster.infrastructure.persistence.NativeTuningRecord
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex

/**
 * Lightweight Hilt facade backed 100% by Rust `persistence` (`GBRJ` v2 + CRC32 + crash-safe
 * atomic `write` + `fsync` + `rename` + `fsync(parent)`), unifying tuning and extended
 * recovery entries in a single on-disk journal with zero JVM binary serialization.
 */
@Singleton
@Suppress("TooManyFunctions", "TooGenericExceptionCaught")
class NativeRecoveryJournal @Inject constructor(
    @ApplicationContext private val context: Context,
) : TuningJournal {
    internal val transactionMutex = Mutex()

    @Volatile
    internal var activeActionNumber: Int? = null

    private val journalPath: String = File(context.noBackupFilesDir, JOURNAL_FILE_NAME).absolutePath

    @Volatile
    private var corruption: String? = null

    override fun corruptionReport(): String? = corruption

    @Synchronized
    override fun load(): List<TuningEntry> = loadSnapshotSafe()?.tuningEntries.orEmpty()

    @Synchronized
    override fun save(entries: List<TuningEntry>) {
        if (corruption == null) {
            loadSnapshotSafe()
        }
        check(corruption == null) {
            context.getString(R.string.policy_message_a_corrupt_journal_cannot_be_overwritten_15)
        }
        validateTuningEntries(entries)
        val state = if (entries.isEmpty()) {
            NativePersistenceBridge.TX_IDLE
        } else {
            NativePersistenceBridge.TX_COMMITTED
        }
        NativePersistenceBridge.replaceTuningEntries(
            path = journalPath,
            entries = entries.map { it.toNative() },
            txState = state,
        )
    }

    @Synchronized
    override fun beginApplyTransaction(newEntries: List<TuningEntry>): Long {
        if (corruption == null) {
            loadSnapshotSafe()
        }
        check(corruption == null) {
            context.getString(R.string.policy_message_a_corrupt_journal_cannot_be_overwritten_15)
        }
        validateTuningEntries(newEntries)
        return NativePersistenceBridge.beginApplyTransaction(
            path = journalPath,
            entries = newEntries.map { it.toNative() },
        )
    }

    @Synchronized
    override fun commitApplyTransaction(): Long {
        check(corruption == null) {
            context.getString(R.string.policy_message_a_corrupt_journal_cannot_be_overwritten_15)
        }
        return NativePersistenceBridge.commitApplyTransaction(journalPath)
    }

    @Synchronized
    override fun beginRollbackPlan(boot: Int, filterKeys: Set<String>?): RollbackPlanResult {
        val snapshot = loadSnapshotSafe()
        check(corruption == null && snapshot != null) {
            corruption ?: context.getString(R.string.policy_message_invalid_recovery_state_10)
        }
        val nativePlan = NativePersistenceBridge.beginRollbackPlan(
            path = journalPath,
            currentBoot = boot,
            filterKeys = filterKeys,
        )
        return RollbackPlanResult(
            generation = nativePlan.generation,
            txState = nativePlan.txState,
            steps = nativePlan.steps.map { step ->
                RollbackPlanStep(
                    kind = stepKindFromNative(step.stepKind),
                    entry = step.entry.toDomain(),
                )
            },
        )
    }

    @Synchronized
    override fun completeRollback(
        resolvedKeys: Collection<String>,
        filterKeys: Set<String>?,
    ): RollbackCompletionResult {
        check(corruption == null) {
            context.getString(R.string.policy_message_a_corrupt_journal_cannot_be_overwritten_15)
        }
        val done = NativePersistenceBridge.completeRollback(
            path = journalPath,
            resolvedKeys = resolvedKeys,
            filterKeys = filterKeys,
        )
        return RollbackCompletionResult(
            generation = done.generation,
            txState = done.txState,
            remainingForFilter = done.remainingForFilter,
            totalRemaining = done.totalRemaining,
        )
    }

    @Synchronized
    fun recordRecoveryEntry(entry: ExtendedRecoveryRecord): Boolean = recordAll(listOf(entry))

    @Synchronized
    fun recordAll(entries: List<ExtendedRecoveryRecord>): Boolean {
        if (entries.isEmpty()) return true
        if (corruption == null) {
            loadSnapshotSafe()
        }
        if (corruption != null) return false
        val stamped = entries.map { entry ->
            val owner = entry.ownerActionNumber ?: activeActionNumber
            NativeExtendedRecord(
                key = entry.key,
                kind = entry.kind,
                previousValue = entry.previousValue,
                extra = entry.extra,
                ownerActionNumber = owner,
            )
        }
        return runCatching {
            NativePersistenceBridge.recordExtendedEntries(journalPath, stamped)
        }.getOrDefault(false)
    }

    @Synchronized
    fun removeExtended(key: String): Boolean {
        if (corruption != null) return false
        return runCatching {
            NativePersistenceBridge.removeExtendedEntry(journalPath, key)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun loadExtendedAll(): List<ExtendedRecoveryRecord> =
        loadSnapshotSafe()?.extendedEntries.orEmpty()

    @Synchronized
    fun hasPendingExtended(): Boolean = loadExtendedAll().isNotEmpty() || corruption != null

    @Synchronized
    fun hasPendingRecovery(): Boolean {
        if (corruption != null) return true
        return try {
            NativePersistenceBridge.hasPendingRecovery(journalPath)
        } catch (error: Exception) {
            Log.e(TAG, "Failed to probe native recovery journal state", error)
            corruption = "${error.javaClass.simpleName}: ${error.message}"
            true
        }
    }

    @Synchronized
    fun setSessionMetadata(sessionPackage: String?, sessionChannel: String?) {
        if (corruption != null) return
        NativePersistenceBridge.setSessionMetadata(
            path = journalPath,
            sessionPackage = sessionPackage?.takeIf { it.isNotBlank() },
            sessionChannel = sessionChannel?.takeIf { it.isNotBlank() },
        )
    }

    @Synchronized
    fun sessionPackage(): String? = loadSnapshotSafe()?.sessionPackage

    @Synchronized
    fun sessionChannel(): String? = loadSnapshotSafe()?.sessionChannel

    @Synchronized
    fun clearSessionPackage() {
        val current = loadSnapshotSafe() ?: return
        if (current.sessionPackage != null) {
            setSessionMetadata(null, current.sessionChannel)
        }
    }

    private data class LoadedJournal(
        val sessionPackage: String?,
        val sessionChannel: String?,
        val tuningEntries: List<TuningEntry>,
        val extendedEntries: List<ExtendedRecoveryRecord>,
    )

    private fun loadSnapshotSafe(): LoadedJournal? = try {
        val native: NativeJournalSnapshot = NativePersistenceBridge.loadJournal(journalPath)
        val tuning = native.tuningEntries.map { it.toDomain() }
        validateTuningEntries(tuning)
        val extended = native.extendedEntries.map { it.toDomain() }
        corruption = null
        LoadedJournal(
            sessionPackage = native.sessionPackage,
            sessionChannel = native.sessionChannel,
            tuningEntries = tuning,
            extendedEntries = extended,
        )
    } catch (error: Exception) {
        Log.e(TAG, "Error loading unified recovery journal, preserving corrupt record", error)
        corruption = "${error.javaClass.simpleName}: ${error.message}"
        null
    }

    private fun validateTuningEntries(entries: List<TuningEntry>) {
        require(entries.size <= MAX_ENTRIES)
        require(entries.map { it.key }.distinct().size == entries.size) {
            context.getString(R.string.policy_message_duplicate_keys_9)
        }
        require(entries.all { entry -> entry.ownerActionNumber?.let { it > 0 } ?: true })
        require(
            entries.all {
                TuningSpec.validValue(it.key, it.before) && TuningSpec.validValue(it.key, it.requested)
            },
        ) {
            context.getString(R.string.policy_message_invalid_recovery_state_10)
        }
    }

    private fun TuningEntry.toNative(): NativeTuningRecord = NativeTuningRecord(
        key = key,
        before = before,
        requested = requested,
        boot = boot,
        ownerActionNumber = ownerActionNumber,
    )

    private fun NativeTuningRecord.toDomain(): TuningEntry = TuningEntry(
        key = key,
        before = before,
        requested = requested,
        boot = boot,
        ownerActionNumber = ownerActionNumber,
    )

    private fun NativeExtendedRecord.toDomain(): ExtendedRecoveryRecord = ExtendedRecoveryRecord(
        key = key,
        kind = kind,
        previousValue = previousValue,
        extra = extra,
        ownerActionNumber = ownerActionNumber,
    )

    private fun stepKindFromNative(code: Int): RollbackStepKind = when (code) {
        NativePersistenceBridge.STEP_RESTORE_ANGLE -> RollbackStepKind.RESTORE_ANGLE
        NativePersistenceBridge.STEP_SKIP_DIFFERENT_BOOT -> RollbackStepKind.SKIP_DIFFERENT_BOOT
        NativePersistenceBridge.STEP_ERROR_UNKNOWN_BOOT -> RollbackStepKind.ERROR_UNKNOWN_BOOT
        NativePersistenceBridge.STEP_ERROR_INCOMPLETE_ANGLE_PAIR ->
            RollbackStepKind.ERROR_INCOMPLETE_ANGLE_PAIR
        else -> RollbackStepKind.RESTORE_STANDARD
    }

    companion object {
        private const val TAG = "NativeRecoveryJournal"
        private const val JOURNAL_FILE_NAME = "tuning-recovery.v1"
        private const val MAX_ENTRIES = 128
    }
}
