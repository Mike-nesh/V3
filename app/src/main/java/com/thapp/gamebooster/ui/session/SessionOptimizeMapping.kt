package com.thapp.gamebooster.ui.session

import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.engines.boost.BoostStep
import com.thapp.gamebooster.ui.session.SessionHubContract.StepOutcome

internal val CUSTOM_REFRESH_NUMBER: Int = OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE.legacyNumber

internal val REFRESH_OPERATION_HZ: Map<Int, Float> = mapOf(
    CUSTOM_REFRESH_NUMBER to 120f,
    OperationId.FORZAR_90HZ_EQUILIBRADO.legacyNumber to 90f,
    OperationId.FORZAR_60HZ_AHORRO_TERMICO.legacyNumber to 60f,
)

/** Operaciones que cambian la pantalla: solo ellas abren la ventana de proteccion posterior. */
internal val DISPLAY_OPERATIONS: Set<Int> = setOf(
    OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE,
    OperationId.FORZAR_90HZ_EQUILIBRADO,
    OperationId.FORZAR_60HZ_AHORRO_TERMICO,
    OperationId.GAME_INTERVENTION_DOWNSCALE_0_85_120_FPS,
    OperationId.GAME_INTERVENTION_DOWNSCALE_0_75_90_FPS,
    OperationId.REDUCCION_DE_RESOLUCION_AL_85_SAFE_TEST,
).map { it.legacyNumber }.toSet()

internal fun OperationReport.toStepOutcome(): StepOutcome = when {
    verification == VerificationStatus.REQUIRES_VIP -> StepOutcome.NEEDS_VIP
    verification == VerificationStatus.REQUIRES_SHELL || verification == VerificationStatus.REQUIRES_ROOT ->
        StepOutcome.NEEDS_PRIVILEGE
    execution == OperationReport.ExecutionOutcome.APPLIED && error == null -> StepOutcome.APPLIED
    execution == OperationReport.ExecutionOutcome.FAILED || execution == OperationReport.ExecutionOutcome.PARTIAL ||
        error != null || verification.isFailureOrDenied -> StepOutcome.FAILED
    else -> StepOutcome.NOT_SUPPORTED
}

internal fun OperationReport.toBoostStep(): BoostStep = BoostStep(
    action = action,
    method = method,
    authorizationRequirement = authorizationRequirement.name,
    compatibilityStatus = compatibility.name,
    executionResult = when (execution) {
        OperationReport.ExecutionOutcome.APPLIED -> BoostStep.ExecutionResult.APPLIED
        OperationReport.ExecutionOutcome.FAILED, OperationReport.ExecutionOutcome.PARTIAL ->
            BoostStep.ExecutionResult.FAILED
        OperationReport.ExecutionOutcome.NOT_EXECUTED -> BoostStep.ExecutionResult.NOT_EXECUTED
    },
    verificationResult = when {
        wasVerified -> BoostStep.VerificationResult.VERIFIED
        verification.isFailureOrDenied -> BoostStep.VerificationResult.FAILED
        execution == OperationReport.ExecutionOutcome.APPLIED -> BoostStep.VerificationResult.NOT_VERIFIED
        else -> BoostStep.VerificationResult.NOT_APPLICABLE
    },
    previousState = previousState.orEmpty(),
    newState = newState,
    reversible = reversible,
    restorationResult = restoration?.details,
)
