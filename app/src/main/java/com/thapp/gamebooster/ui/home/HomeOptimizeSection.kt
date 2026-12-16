package com.thapp.gamebooster.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.engines.guard.PostOptimizeGuardState
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.session.SessionHubContract.Intent
import com.thapp.gamebooster.ui.session.SessionHubContract.OptimizeStep
import com.thapp.gamebooster.ui.session.SessionHubContract.State
import com.thapp.gamebooster.ui.session.SessionHubContract.StepOutcome
import com.thapp.gamebooster.ui.session.SessionHubContract.StepStatus
import kotlinx.coroutines.delay

private const val SECOND_MILLIS = 1_000L

@Composable
internal fun HomeOptimizeSection(state: State, onIntent: (Intent) -> Unit) {
    val optimize = state.optimize
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        ObsidianSectionHeader(title = stringResource(R.string.hub_optimization))
        Guard(optimize.guard, onIntent)
        if (optimize.hasPendingRecovery && !state.session.sessionActive) {
            ObsidianBanner(
                message = stringResource(R.string.hub_pending_recovery),
                tone = BannerTone.Caution,
                actionLabel = stringResource(R.string.hub_restore),
                onAction = { onIntent(Intent.RestoreSnapshot) },
            )
        }
        if (optimize.steps.isEmpty() && optimize.report == null) {
            ObsidianListRow(
                title = stringResource(
                    if (optimize.running) R.string.hub_preparing else R.string.hub_no_report,
                ),
                subtitle = state.statusMessage,
            )
        }
        optimize.steps.forEach { step -> StepRow(step) }
        optimize.report?.let { report ->
            ObsidianListRow(
                title = stringResource(R.string.hub_last_report, report.gameLabel),
                subtitle = stringResource(
                    R.string.hub_report_counts,
                    report.appliedStepCount,
                    report.steps.size,
                    report.failedStepCount,
                ),
            )
        }
        optimize.notes.forEach { note -> ObsidianBanner(message = note) }
        optimize.restore?.let { restore ->
            ObsidianListRow(title = restore.action, subtitle = restore.newState, titleMaxLines = 3)
        }
    }
}

@Composable
private fun StepRow(step: OptimizeStep) {
    ObsidianListRow(
        title = step.title,
        subtitle = step.detail,
        badge = {
            ObsidianPill(label = stringResource(step.labelRes()), tone = step.tone())
        },
    )
}

@Composable
private fun Guard(guard: PostOptimizeGuardState, onIntent: (Intent) -> Unit) {
    when (guard) {
        PostOptimizeGuardState.Idle -> Unit
        is PostOptimizeGuardState.Active -> {
            val seconds by produceState(initialValue = 0L, guard) {
                while (true) {
                    value = guard.remainingMillis(System.currentTimeMillis()) / SECOND_MILLIS
                    delay(SECOND_MILLIS)
                }
            }
            ObsidianBanner(
                message = stringResource(R.string.hub_guard_active, guard.actionLabel, seconds.toInt()),
                tone = BannerTone.Caution,
            )
            ObsidianButton(
                label = stringResource(R.string.hub_guard_keep),
                onClick = { onIntent(Intent.KeepOptimization) },
            )
            ObsidianButton(
                label = stringResource(R.string.hub_guard_revert),
                onClick = { onIntent(Intent.RevertOptimization) },
                variant = ButtonVariant.Outline,
            )
        }
        is PostOptimizeGuardState.RollbackExecuted -> ObsidianBanner(
            message = guard.reason,
            actionLabel = stringResource(R.string.hub_dismiss),
            onAction = { onIntent(Intent.DismissGuard) },
        )
        is PostOptimizeGuardState.Confirmed -> ObsidianBanner(
            message = stringResource(R.string.hub_guard_confirmed),
            tone = BannerTone.Success,
            actionLabel = stringResource(R.string.hub_dismiss),
            onAction = { onIntent(Intent.DismissGuard) },
        )
    }
}

private fun OptimizeStep.labelRes(): Int = when (outcome) {
    StepOutcome.APPLIED -> R.string.hub_step_applied
    StepOutcome.FAILED -> R.string.hub_step_failed
    StepOutcome.NEEDS_PRIVILEGE -> R.string.hub_step_privilege
    StepOutcome.NEEDS_VIP -> R.string.hub_step_vip
    StepOutcome.NOT_SUPPORTED -> R.string.hub_step_unsupported
    null -> if (status == StepStatus.RUNNING) R.string.hub_step_running else R.string.hub_step_pending
}

private fun OptimizeStep.tone(): PillTone = when (outcome) {
    StepOutcome.APPLIED -> PillTone.Emerald
    StepOutcome.FAILED -> PillTone.Crimson
    StepOutcome.NEEDS_PRIVILEGE, StepOutcome.NEEDS_VIP -> PillTone.Amber
    StepOutcome.NOT_SUPPORTED -> PillTone.Neutral
    null -> if (status == StepStatus.RUNNING) PillTone.Sky else PillTone.Neutral
}
