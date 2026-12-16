package com.thapp.gamebooster.ui.session

import android.content.Context
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.result.AppError
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus

/**
 * Traduce lo que devuelve `SessionCoordinator` (restauracion pendiente, mensaje de recuperacion) y los
 * fallos de los controles normales a un reporte listo para la UI. Reemplaza a `WorkspaceRecovery` y
 * `SnapshotRestoreReportFactory` (se borran con `ui/workspace` en la Fase 09).
 */
internal class SessionRecoveryFormatter(private val context: Context) {
    enum class Outcome { NOTHING_TO_RESTORE, RESTORED, PENDING }

    data class RecoveryUi(val outcome: Outcome, val message: String, val report: OperationReport)

    /**
     * @param hadPending habia una restauracion registrada antes de empezar.
     * @param finished `SessionCoordinator.finish` termino bien.
     * @param stillPending sigue habiendo restauracion pendiente despues de `finish`.
     * @param failure fallo al restaurar los controles normales, si lo hubo.
     */
    fun format(
        hadPending: Boolean,
        finished: Boolean,
        stillPending: Boolean,
        recoveryMessage: String,
        failure: Throwable? = null,
    ): RecoveryUi {
        val pending = failure != null || !finished || stillPending
        val message = if (pending) {
            failure?.message ?: recoveryMessage
        } else {
            context.getString(R.string.boost_feature_restored)
        }
        val report = snapshotReport(hadPending, !pending, message, context::getString).copy(
            operationId = OperationId.GLOBAL_RESTORE.name,
            verification = when {
                pending -> VerificationStatus.ROLLBACK_PENDING
                hadPending -> VerificationStatus.APPLIED_VERIFIED
                else -> VerificationStatus.NOT_APPLICABLE
            },
        )
        val outcome = when {
            pending -> Outcome.PENDING
            hadPending -> Outcome.RESTORED
            else -> Outcome.NOTHING_TO_RESTORE
        }
        return RecoveryUi(outcome, message, report)
    }

    companion object {
        /** Reporte base de "restaurar lo registrado"; `SnapshotRestoreReportFactory` delega aqui. */
        fun snapshotReport(
            found: Boolean,
            allRestored: Boolean,
            summary: String,
            text: (Int) -> String,
        ): OperationReport {
            val verified = found && allRestored
            return OperationReport(
                action = text(R.string.profiles_message_restore_recorded_settings_8),
                method = text(R.string.message_sessioncoordinator_finish_session_journals_and_snapshot_3),
                authorizationRequirement = OperationReport.AuthorizationRequirement.NORMAL,
                compatibility = OperationReport.CompatibilityAssessment.SUPPORTED,
                execution = when {
                    verified -> OperationReport.ExecutionOutcome.APPLIED
                    found -> OperationReport.ExecutionOutcome.PARTIAL
                    else -> OperationReport.ExecutionOutcome.NOT_EXECUTED
                },
                verification = when {
                    verified -> VerificationStatus.VERIFIED
                    found -> VerificationStatus.FAILED
                    else -> VerificationStatus.NOT_APPLICABLE
                },
                previousState = if (found) {
                    text(R.string.profiles_message_partial_snapshot_recorded_10)
                } else {
                    text(R.string.profiles_message_no_snapshot_11)
                },
                newState = summary,
                reversible = false,
                restoration = OperationReport.RestorationOutcome(verified, summary),
                error = if (found && !verified) {
                    AppError.VerificationFailed(
                        message = text(
                            R.string.profiles_message_recovery_incomplete_some_settings_are_still_pending_12,
                        ),
                        expected = text(R.string.profiles_message_all_recorded_settings_restored_13),
                        observed = summary,
                    )
                } else {
                    null
                },
            )
        }
    }
}
