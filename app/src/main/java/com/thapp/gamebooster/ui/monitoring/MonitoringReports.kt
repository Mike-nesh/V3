package com.thapp.gamebooster.ui.monitoring

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.result.AppError
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.core.result.OperationReport.ExecutionOutcome
import com.thapp.gamebooster.core.result.VerificationStatus
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.labelResource
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val RECENT_REPORT_LIMIT = 5

@Composable
internal fun MonitoringReports(reports: List<OperationReport>, modifier: Modifier = Modifier) {
    if (reports.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap),
    ) {
        reports.take(RECENT_REPORT_LIMIT).forEach { report ->
            MonitoringReportCard(report = report)
        }
    }
}

@Composable
internal fun MonitoringReportCard(report: OperationReport, modifier: Modifier = Modifier) {
    val statusLabelRes = if (report.execution == ExecutionOutcome.NOT_EXECUTED &&
        report.verification == VerificationStatus.VERIFIED
    ) {
        R.string.screen_no_changes
    } else {
        report.verification.labelResource()
    }
    ObsidianPanel(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = report.action,
                    style = ObsidianTheme.typography.titleMedium,
                    color = ObsidianTheme.colors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                ObsidianPill(
                    label = stringResource(statusLabelRes),
                    tone = monitoringReportTone(report),
                )
            }
            MonitoringReportMetadata(report)
            report.error?.let { error -> MonitoringReportError(error) }
        }
    }
}

@Composable
private fun MonitoringReportMetadata(report: OperationReport) {
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space2)) {
        Text(
            text = stringResource(R.string.ui_action_method_1_s_7a0202, report.method),
            style = typography.bodySmall,
            color = colors.TextSecondary,
        )
        Text(
            text = stringResource(
                R.string.ui_action_execution_1_s_2a1e17,
                stringResource(monitoringExecutionLabelRes(report.execution)),
            ),
            style = typography.bodySmall,
            color = colors.TextSecondary,
        )
        Text(
            text = stringResource(
                R.string.ui_action_before_1_s_8ea569,
                report.previousState ?: stringResource(R.string.screen_no_changes),
            ),
            style = typography.bodySmall,
            color = colors.TextPrimary,
        )
        Text(
            text = stringResource(R.string.ui_action_after_1_s_5a11b3, report.newState),
            style = typography.bodySmall,
            color = colors.TextPrimary,
        )
    }
}

@Composable
private fun MonitoringReportError(error: AppError) {
    val message = if (error is AppError.InvalidInput) {
        val resource = when (error.field) {
            AppError.RangeField.RESOLUTION_SCALE -> R.string.validation_resolution_scale
            AppError.RangeField.DENSITY_DPI -> R.string.validation_density_dpi
            AppError.RangeField.TARGET_FPS -> R.string.validation_target_fps
            AppError.RangeField.ZRAM_MB -> R.string.validation_zram_mb
        }
        stringResource(resource, error.value, error.minimum, error.maximum)
    } else {
        error.message
    }
    ObsidianBanner(message = message, tone = BannerTone.Danger)
}

private fun monitoringReportTone(report: OperationReport): PillTone = when {
    report.wasVerified -> PillTone.Emerald
    report.needsUserAttention -> PillTone.Crimson
    else -> PillTone.Neutral
}

@StringRes
private fun monitoringExecutionLabelRes(execution: ExecutionOutcome): Int = when (execution) {
    ExecutionOutcome.NOT_EXECUTED -> R.string.outcome_not_executed
    ExecutionOutcome.APPLIED -> R.string.outcome_applied
    ExecutionOutcome.PARTIAL -> R.string.outcome_partial
    ExecutionOutcome.FAILED -> R.string.controls_failed
}
