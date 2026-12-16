package com.thapp.gamebooster.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.report.CompatibilityFormatter
import com.thapp.gamebooster.compat.report.CompatibilityReport
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val SPEC_GRID_COLUMNS = 2

@Composable
internal fun DiagnosticsDeviceSection(
    uiState: DiagnosticsUiState.Success,
    formatter: CompatibilityFormatter,
) {
    val profile = uiState.deviceProfile
    val specs = buildList {
        add(stringResource(R.string.diagnostic_android) to formatter.androidVersion(profile))
        add(stringResource(R.string.diagnostic_processor) to formatter.socName(profile))
        add(stringResource(R.string.diagnostic_total_ram) to formatter.totalMemory(profile))
        add(stringResource(R.string.diagnostic_gpu) to formatter.gpuRenderer(profile))
        add(stringResource(R.string.diagnostic_rom) to formatter.romName(profile))
        add(stringResource(R.string.diagnostic_abis) to formatter.supportedAbis(profile))
        add(stringResource(R.string.diagnostic_kernel) to formatter.kernelVersion(profile))
        uiState.report?.displayCapabilities?.let { display ->
            val pair = stringResource(
                R.string.p6_diag_rate_pair,
                display.currentRefreshRateHz.toInt().toString(),
                display.maxRefreshRateHz.toInt().toString(),
            )
            add(
                stringResource(R.string.catalog_refresh_rate_83) to
                    listOfNotNull(pair, display.ratesSummary).joinToString("\n"),
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
                ObsidianSectionHeader(
                    title = stringResource(R.string.ui_action_hardware_and_system_9b926f),
                )
                DiagnosticsSpecGrid(specs)
            }
        }
        uiState.report?.let { report -> DiagnosticsDisplayKernelCard(report) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsSpecGrid(specs: List<Pair<String, String>>) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
        verticalArrangement = Arrangement.spacedBy(dimens.Space8),
        maxItemsInEachRow = SPEC_GRID_COLUMNS,
    ) {
        specs.forEach { (label, value) ->
            ObsidianPanel(
                modifier = Modifier.weight(1f),
                tone = PanelTone.Elevated,
                contentPadding = dimens.Space12,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(dimens.Space4)) {
                    Text(
                        text = label,
                        style = typography.labelMedium,
                        color = colors.TextSecondary,
                    )
                    Text(
                        text = value,
                        style = typography.titleSmall,
                        color = colors.TextPrimary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiagnosticsDisplayKernelCard(report: CompatibilityReport) {
    val display = report.displayCapabilities
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            ObsidianSectionHeader(title = stringResource(R.string.p6_diag_display_kernel_title))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                ObsidianPill(label = display.currentResolution, tone = PillTone.Sky)
                ObsidianPill(
                    label = stringResource(R.string.p6_diag_ltpo_badge, display.ltpoAssessment.name),
                    tone = PillTone.Sky,
                )
            }
            if (display.supportedRatesHz.isNotEmpty()) {
                val ratesText = display.supportedRatesHz
                    .map { rate -> stringResource(R.string.p6_diag_hz_value, rate.toInt().toString()) }
                    .joinToString()
                Text(
                    text = stringResource(R.string.p6_diag_supported_rates, ratesText),
                    style = typography.bodySmall,
                    color = colors.TextSecondary,
                )
            }
            Text(
                text = display.lockSummary,
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
            Text(
                text = report.kernelLockStatus.summary,
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
        }
    }
}
