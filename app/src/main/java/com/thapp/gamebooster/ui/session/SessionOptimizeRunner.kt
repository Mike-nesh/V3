@file:Suppress("LongParameterList", "TooGenericExceptionCaught")

package com.thapp.gamebooster.ui.session

import android.content.Context
import android.content.Intent
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.operation.OperationMode
import com.thapp.gamebooster.core.operation.OperationRegistry
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.engines.boost.BoostActionDispatcher
import com.thapp.gamebooster.engines.boost.BoostReport
import com.thapp.gamebooster.engines.guard.PostOptimizeGuard
import com.thapp.gamebooster.engines.session.ProfileGate
import com.thapp.gamebooster.engines.session.ProfileStep
import com.thapp.gamebooster.engines.session.SessionTuningEngine
import com.thapp.gamebooster.engines.whitelist.NeverOptimizeList
import com.thapp.gamebooster.presentation.catalog.catalogText
import com.thapp.gamebooster.session.SessionCoordinator
import com.thapp.gamebooster.session.detection.UsageStatsReader
import com.thapp.gamebooster.session.extras.GameSessionExtras
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.ui.session.SessionHubContract.OptimizeStep
import com.thapp.gamebooster.ui.session.SessionHubContract.StepOutcome
import com.thapp.gamebooster.ui.session.SessionHubContract.StepStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal sealed interface OptimizeEvent {
    data class Blocked(val message: String) : OptimizeEvent
    data class Planned(val steps: List<OptimizeStep>) : OptimizeEvent
    data class StepUpdated(
        val index: Int,
        val status: StepStatus,
        val outcome: StepOutcome?,
        val detail: String?,
    ) : OptimizeEvent
    data class Finished(val report: BoostReport, val notes: List<String>) : OptimizeEvent
}

internal enum class LaunchResult { LAUNCHED, LAUNCHED_PLAIN, NEEDS_USAGE_ACCESS, NOT_INSTALLED }

/** Ejecuta el flujo Optimizar paso a paso. No conoce estado ni UI: avisa con [OptimizeEvent]. */
internal class SessionOptimizeRunner(
    private val context: Context,
    private val coordinator: SessionCoordinator,
    private val tuning: SessionTuningEngine,
    private val actions: BoostActionDispatcher,
    private val gameExtras: GameSessionExtras,
    private val guard: PostOptimizeGuard,
    private val neverOptimize: NeverOptimizeList,
    private val vip: VipManager,
    private val usage: UsageStatsReader,
) {
    suspend fun optimize(pkg: String, label: String, emit: (OptimizeEvent) -> Unit) {
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) {
            emit(OptimizeEvent.Blocked(context.getString(
                R.string.message_select_an_installed_game_in_the_games_tab_first_10,
            )))
            return
        }
        if (neverOptimize.isExempt(pkg)) {
            emit(OptimizeEvent.Blocked(context.getString(R.string.home_optimize_never)))
            return
        }
        coordinator.runSession(pkg, label) {
            val generation = coordinator.generation.value
            val blocked = tuning.prepareProfile()
            val plan = if (blocked == null) tuning.profilePlan(pkg) else emptyList()
            val reports = mutableListOf<OperationReport>()
            if (blocked != null) {
                reports += blocked
                emit(OptimizeEvent.Planned(listOf(
                    OptimizeStep(0, blocked.action, StepStatus.DONE, blocked.toStepOutcome(), blocked.newState),
                )))
            } else {
                emit(OptimizeEvent.Planned(plan.map { OptimizeStep(it.number, stepTitle(it.number)) }))
            }
            plan.forEachIndexed { index, planned ->
                emit(OptimizeEvent.StepUpdated(index, StepStatus.RUNNING, null, null))
                val report = runStep(planned, pkg)
                reports += report
                emit(OptimizeEvent.StepUpdated(index, StepStatus.DONE, report.toStepOutcome(), report.newState))
            }
            val notes = gameExtras.prepareForGame(pkg)
            emit(OptimizeEvent.Finished(BoostReport(pkg, label, reports.map { it.toBoostStep() }), notes))
            val displayChanged = plan.zip(reports.takeLast(plan.size)).any { (planned, report) ->
                planned.number in DISPLAY_OPERATIONS && report.toStepOutcome() == StepOutcome.APPLIED
            }
            if (displayChanged) {
                guard.begin(
                    actionId = "optimize:$pkg",
                    actionLabel = label,
                    onRollback = { rollback(generation) },
                )
            }
            start(launch)
        }
    }

    suspend fun launch(pkg: String, label: String): LaunchResult {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return LaunchResult.NOT_INSTALLED
        if (neverOptimize.isExempt(pkg)) {
            start(intent)
            return LaunchResult.LAUNCHED_PLAIN
        }
        if (!usage.hasUsageAccess()) return LaunchResult.NEEDS_USAGE_ACCESS
        coordinator.runSession(pkg, label) {
            tuning.beginProfile(pkg)
            start(intent)
        }
        return LaunchResult.LAUNCHED
    }

    suspend fun setRefreshRate(hz: Int, pkg: String): OperationReport {
        val id = when (hz) {
            REFRESH_HIGH_HZ -> OperationId.FORZAR_90HZ_EQUILIBRADO
            REFRESH_NORMAL_HZ -> OperationId.FORZAR_60HZ_AHORRO_TERMICO
            else -> OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE
        }
        val descriptor = OperationRegistry.get(id)
        check(!descriptor.requiresVip || vip.isVipEffectiveAfterRestore()) {
            context.getString(R.string.screen_requires_vip)
        }
        val installed = pkg != DEFAULT_PROFILE_PACKAGE_NAME &&
            context.packageManager.getLaunchIntentForPackage(pkg) != null
        check(!descriptor.requiresGame || installed) { context.getString(R.string.message_select_an_installed_game_4) }
        val value = if (id.legacyNumber == CUSTOM_REFRESH_NUMBER) hz.toString() else null
        return actions.dispatch(id.legacyNumber, pkg, value)
    }

    private suspend fun start(intent: Intent) = withContext(Dispatchers.Main) {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private suspend fun runStep(planned: ProfileStep, pkg: String): OperationReport {
        val id = requireNotNull(OperationId.fromLegacyNumber(planned.number))
        val descriptor = OperationRegistry.get(id)
        val title = context.catalogText(descriptor.advertisedTitle)
        val mechanism = context.catalogText(descriptor.advertisedMechanism)
        val gate = planned.gate
        if (gate != null) {
            return OperationReport.notExecuted(
                title,
                mechanism,
                context.getString(
                    if (gate == ProfileGate.VIP) R.string.home_step_reason_vip else R.string.home_step_reason_privilege,
                ),
                authorizationRequirement = when (id.requiredMode) {
                    OperationMode.NORMAL -> OperationReport.AuthorizationRequirement.NORMAL
                    OperationMode.SHELL -> OperationReport.AuthorizationRequirement.SHELL
                    OperationMode.ROOT -> OperationReport.AuthorizationRequirement.ROOT
                },
                verificationStatus = if (gate == ProfileGate.VIP) {
                    VerificationStatus.REQUIRES_VIP
                } else {
                    VerificationStatus.REQUIRES_SHELL
                },
                operationId = id.name,
            )
        }
        return try {
            actions.dispatch(planned.number, pkg, planned.value)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            OperationReport.notExecuted(
                title,
                mechanism,
                error.message ?: context.getString(R.string.message_could_not_complete_the_operation_14),
                verificationStatus = VerificationStatus.FAILED,
                operationId = id.name,
            )
        }
    }

    private fun stepTitle(number: Int): String {
        val id = requireNotNull(OperationId.fromLegacyNumber(number))
        return context.catalogText(OperationRegistry.get(id).displayTitle)
    }

    private suspend fun rollback(generation: Long): String {
        actions.restoreNormalControls()
        val finished = coordinator.finish(generation)
        return if (finished && !coordinator.hasPendingRecovery()) {
            context.getString(R.string.home_guard_restored)
        } else {
            coordinator.recoveryMessage.value
        }
    }

    private companion object {
        const val REFRESH_HIGH_HZ = 90
        const val REFRESH_NORMAL_HZ = 60
    }
}
