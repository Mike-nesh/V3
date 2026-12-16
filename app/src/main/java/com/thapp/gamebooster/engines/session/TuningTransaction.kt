package com.thapp.gamebooster.engines.session

import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.command.RecordedProcessEnded
import com.thapp.gamebooster.core.command.SessionMutationPolicy
import com.thapp.gamebooster.core.command.TuningSpec
import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceBridge
import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

interface TuningJournal {
    fun load(): List<TuningEntry>
    fun save(entries: List<TuningEntry>)
    fun beginApplyTransaction(newEntries: List<TuningEntry>): Long
    fun commitApplyTransaction(): Long
    fun beginRollbackPlan(boot: Int, filterKeys: Set<String>? = null): RollbackPlanResult
    fun completeRollback(
        resolvedKeys: Collection<String>,
        filterKeys: Set<String>? = null,
    ): RollbackCompletionResult

    fun corruptionReport(): String? = null
}

interface TuningTransport {
    suspend fun read(key: String): String?
    suspend fun write(key: String, value: String): Boolean
    suspend fun restore(entry: TuningEntry): Boolean = write(entry.key, entry.before)
}

data class TuningOutcome(
    val verified: Boolean,
    val pending: Boolean,
    val detail: String,
    val previousState: String? = null,
    val newState: String? = null,
    val failed: Boolean = false,
    val unsupported: Boolean = false,
    val authorizationDenied: Boolean = false,
) {
    val verification: com.thapp.gamebooster.core.result.VerificationStatus
        get() = when {
            verified -> com.thapp.gamebooster.core.result.VerificationStatus.VERIFIED
            pending -> com.thapp.gamebooster.core.result.VerificationStatus.ROLLBACK_PENDING
            authorizationDenied -> com.thapp.gamebooster.core.result.VerificationStatus.AUTHORIZATION_DENIED
            unsupported -> com.thapp.gamebooster.core.result.VerificationStatus.NOT_SUPPORTED
            else -> com.thapp.gamebooster.core.result.VerificationStatus.FAILED
        }
}

/**
 * Thin Android transport orchestrator whose transaction state machine, key/ANGLE invariants,
 * crash-safe write-ahead journal persistence, and deterministic rollback plan live in Rust.
 */
@Suppress("TooGenericExceptionCaught")
class TuningTransaction(
    private val journal: TuningJournal,
    private val transport: TuningTransport,
    private val resolveText: (Int, Array<out Any?>) -> String,
    private val ownerActionNumber: () -> Int? = { null },
) {
    private fun text(@androidx.annotation.StringRes id: Int, vararg arguments: Any?): String =
        resolveText(id, arguments)

    private val angleKeys = setOf("angle_gl_driver_selection_pkgs", "angle_gl_driver_selection_values")

    suspend fun applyTuningChanges(changes: List<Pair<String, String>>, boot: Int): TuningOutcome {
        require(changes.map { it.first }.distinct().size == changes.size)
        require(changes.all { TuningSpec.validValue(it.first, it.second) })
        require(changes.all { SessionMutationPolicy.canApply(it.first) }) {
            text(R.string.transaction_message_retired_setting_only_recovery_of_the_previous_snapshot_0)
        }
        require(changes.none { it.first in TuningSpec.restoreOnlyKeys }) {
            text(R.string.transaction_message_historical_key_allowed_only_for_recovery_1)
        }
        val saved = journal.load()
        journal.corruptionReport()?.let {
            return TuningOutcome(
                false,
                true,
                text(R.string.transaction_message_corrupt_journal_settings_will_not_be_written_1_s_2, it),
            )
        }
        if (saved.any { entry -> changes.any { it.first == entry.key } }) {
            return TuningOutcome(
                false,
                true,
                text(R.string.transaction_message_restore_the_previous_setting_first_3),
            )
        }
        val entries = mutableListOf<TuningEntry>()
        val observed = mutableListOf<Pair<String, String>>()
        for ((key, desired) in changes) {
            currentCoroutineContext().ensureActive()
            val before = transport.read(key) ?: return TuningOutcome(
                false,
                saved.isNotEmpty(),
                text(R.string.transaction_message_could_not_read_1_s_4, key),
            )
            if (!TuningSpec.validValue(key, before)) {
                return TuningOutcome(
                    false,
                    saved.isNotEmpty(),
                    text(R.string.transaction_message_previous_state_cannot_be_recovered_1_s_5, key),
                )
            }
            observed += key to before
            if (key in angleKeys || !TuningSpec.same(key, before, desired)) {
                entries += TuningEntry(
                    key = key,
                    before = before,
                    requested = desired,
                    boot = boot,
                    ownerActionNumber = ownerActionNumber(),
                )
            }
        }
        val previous = observed.joinToString("\n") { "${it.first}=${it.second}" }
        val requested = changes.joinToString("\n") { "${it.first}=${it.second}" }
        if (entries.isEmpty()) {
            return TuningOutcome(
                true,
                saved.isNotEmpty(),
                text(R.string.transaction_message_the_setting_already_matches_no_modification_was_made_6),
                previous,
                requested,
            )
        }
        try {
            // Rust validates uniqueness, non-overlap, limits, and atomic ANGLE pair invariants,
            // then persists the write-ahead Applying state atomically on disk before mutating.
            journal.beginApplyTransaction(entries)
        } catch (error: NativePersistenceException) {
            if (error.errorCode == NativePersistenceBridge.ERR_DUPLICATE_KEY) {
                return TuningOutcome(
                    false,
                    true,
                    text(R.string.transaction_message_restore_the_previous_setting_first_3),
                )
            }
            throw error
        }
        try {
            for (entry in entries) {
                currentCoroutineContext().ensureActive()
                check(transport.read(entry.key)?.let { TuningSpec.same(entry.key, it, entry.before) } == true) {
                    text(R.string.transaction_message_external_change_1_s_7, entry.key)
                }
                check(transport.write(entry.key, entry.requested)) {
                    text(R.string.transaction_message_write_not_confirmed_1_s_8, entry.key)
                }
                check(transport.read(entry.key)?.let { TuningSpec.same(entry.key, it, entry.requested) } == true) {
                    text(R.string.transaction_message_readback_differs_1_s_9, entry.key)
                }
            }
            journal.commitApplyTransaction()
            return TuningOutcome(
                true,
                saved.isNotEmpty(),
                text(R.string.transaction_message_configuration_read_and_verified_this_does_not_demonstra_10),
                previous,
                requested,
            )
        } catch (error: Exception) {
            val recovery = withContext(NonCancellable) {
                try {
                    withTimeout(ROLLBACK_TIMEOUT_MS) { restore(boot, entries.map { it.key }.toSet()) }
                } catch (failure: Exception) {
                    TuningOutcome(
                        false,
                        true,
                        text(R.string.transaction_message_recovery_pending_1_s_11, failure.message),
                    )
                }
            }
            if (error is CancellationException) throw error
            return TuningOutcome(
                false,
                recovery.pending,
                text(R.string.transaction_message_application_incomplete_1_s_2_s_12, error.message, recovery.detail),
                previous,
                if (recovery.pending) {
                    text(R.string.transaction_message_state_unconfirmed_rollback_pending_13)
                } else {
                    previous
                },
                failed = true,
                authorizationDenied = (error as? TuningCommandFailure)?.denied == true,
            )
        }
    }

    @Suppress("CyclomaticComplexMethod")
    suspend fun restore(boot: Int, keys: Set<String>? = null): TuningOutcome {
        journal.corruptionReport()?.let { report ->
            return TuningOutcome(
                false,
                true,
                text(R.string.transaction_message_corrupt_recovery_record_retained_for_diagnostics_1_s_14, report),
            )
        }
        val plan = try {
            journal.beginRollbackPlan(boot, keys)
        } catch (error: Exception) {
            val report = journal.corruptionReport()
            return if (report != null) {
                TuningOutcome(
                    false,
                    true,
                    text(R.string.transaction_message_corrupt_record_recovery_pending_1_s_16, report),
                )
            } else {
                TuningOutcome(
                    false,
                    true,
                    text(R.string.transaction_message_unreadable_record_retained_1_s_15, error.message),
                )
            }
        }

        val messages = mutableListOf<String>()
        val resolvedKeys = LinkedHashSet<String>()

        val angleSteps = plan.steps.filter {
            it.kind == RollbackStepKind.RESTORE_ANGLE ||
                it.kind == RollbackStepKind.ERROR_INCOMPLETE_ANGLE_PAIR
        }
        if (angleSteps.isNotEmpty()) {
            restoreAngleGroup(angleSteps, resolvedKeys, messages)
        }

        for (step in plan.steps) {
            if (step.kind == RollbackStepKind.RESTORE_ANGLE ||
                step.kind == RollbackStepKind.ERROR_INCOMPLETE_ANGLE_PAIR
            ) {
                continue
            }
            currentCoroutineContext().ensureActive()
            executeStandardStep(step, resolvedKeys, messages)
        }

        val completion = try {
            journal.completeRollback(resolvedKeys, keys)
        } catch (error: Exception) {
            return TuningOutcome(
                false,
                true,
                text(R.string.transaction_message_unreadable_record_retained_1_s_15, error.message),
            )
        }

        val pending = completion.remainingForFilter > 0
        return TuningOutcome(
            !pending,
            pending,
            messages.joinToString(" ").ifBlank {
                text(R.string.transaction_message_restoration_verified_27)
            },
        )
    }

    private suspend fun restoreAngleGroup(
        angleSteps: List<RollbackPlanStep>,
        resolvedKeys: MutableSet<String>,
        messages: MutableList<String>,
    ) {
        if (angleSteps.any { it.kind == RollbackStepKind.ERROR_INCOMPLETE_ANGLE_PAIR }) {
            messages += text(
                R.string.transaction_message_angle_pending_1_s_20,
                text(R.string.transaction_message_incomplete_angle_record_manual_recovery_required_17),
            )
            return
        }
        val entries = angleSteps.map { it.entry }
        try {
            for (entry in entries) {
                val value = transport.read(entry.key)
                check(
                    value != null && (
                        TuningSpec.same(entry.key, value, entry.before) ||
                            TuningSpec.same(entry.key, value, entry.requested)
                        ),
                ) {
                    text(R.string.transaction_message_external_change_or_failed_read_in_angle_18)
                }
            }
            for (entry in entries) {
                if (transport.read(entry.key)?.let { TuningSpec.same(entry.key, it, entry.before) } != true) {
                    check(transport.restore(entry)) {
                        text(R.string.transaction_message_angle_write_failed_19)
                    }
                }
            }
            check(
                entries.all { entry ->
                    transport.read(entry.key)?.let { TuningSpec.same(entry.key, it, entry.before) } == true
                },
            )
            entries.forEach { resolvedKeys += it.key }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            messages += text(R.string.transaction_message_angle_pending_1_s_20, error.message)
        }
    }

    private suspend fun executeStandardStep(
        step: RollbackPlanStep,
        resolvedKeys: MutableSet<String>,
        messages: MutableList<String>,
    ) {
        val entry = step.entry
        try {
            when (step.kind) {
                RollbackStepKind.ERROR_UNKNOWN_BOOT -> {
                    messages += text(R.string.transaction_message_unknown_boot_1_s_21, entry.key)
                }
                RollbackStepKind.SKIP_DIFFERENT_BOOT -> {
                    messages += text(
                        R.string.transaction_message_setting_from_another_boot_the_current_boot_is_preserved_25,
                    )
                    resolvedKeys += entry.key
                }
                RollbackStepKind.RESTORE_STANDARD -> {
                    val current = transport.read(entry.key)
                    if (current == null) {
                        messages += text(R.string.transaction_message_no_reading_1_s_22, entry.key)
                        return
                    }
                    if (!TuningSpec.same(entry.key, current, entry.before)) {
                        if (!TuningSpec.same(entry.key, current, entry.requested)) {
                            messages += text(
                                R.string.transaction_message_1_s_the_external_change_is_preserved_23,
                                entry.key,
                            )
                        } else if (
                            !transport.restore(entry) ||
                            transport.read(entry.key)?.let { TuningSpec.same(entry.key, it, entry.before) } != true
                        ) {
                            messages += text(R.string.transaction_message_recovery_pending_1_s_24, entry.key)
                            return
                        }
                    }
                    resolvedKeys += entry.key
                }
                RollbackStepKind.RESTORE_ANGLE,
                RollbackStepKind.ERROR_INCOMPLETE_ANGLE_PAIR,
                -> Unit
            }
        } catch (_: RecordedProcessEnded) {
            resolvedKeys += entry.key
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            messages += text(R.string.transaction_message_1_s_pending_2_s_26, entry.key, error.message)
        }
    }

    private companion object {
        const val ROLLBACK_TIMEOUT_MS = 12_000L
    }
}
