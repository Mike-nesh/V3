package com.thapp.gamebooster.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.report.CompatibilityFormatter
import com.thapp.gamebooster.compat.report.HardwareTopologyFormatter
import com.thapp.gamebooster.compat.report.NetworkBackendFormatter
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianMetricTile
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

internal class DiagnosticsFormatters(
    val compatibility: CompatibilityFormatter,
    val network: NetworkBackendFormatter,
    val topology: HardwareTopologyFormatter,
)

@Composable
internal fun DiagnosticsTopologySection(
    uiState: DiagnosticsUiState.Success,
    formatters: DiagnosticsFormatters,
    supportedCount: Int,
    totalCount: Int,
    onNavigate: (AppRoute) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        DiagnosticsTopologyPanel(
            summary = formatters.topology.format(uiState.deviceProfile),
        )
        uiState.networkBackend?.let { backend ->
            DiagnosticsNetworkProbePanel(summary = formatters.network.network(backend))
        }
        DiagnosticsCompatibilitySummaryPanel(
            supportedCount = supportedCount,
            totalCount = totalCount,
            authDetails = uiState.authorizationState.details,
            authSummary = formatters.network.authorization(uiState.authorizationState),
        )
        DiagnosticsOemAdapterPanel(
            displayName = uiState.oemCompatibility.displayName,
            verificationState = formatters.compatibility.oemVerificationState(uiState.oemCompatibility),
            notes = uiState.oemCompatibility.notes,
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun DiagnosticsTopologyPanel(summary: String) {
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            ObsidianSectionHeader(title = stringResource(R.string.topology_title))
            Text(
                text = summary,
                style = ObsidianTheme.typography.bodySmall,
                color = ObsidianTheme.colors.TextSecondary,
            )
        }
    }
}

@Composable
private fun DiagnosticsNetworkProbePanel(summary: String) {
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            ObsidianSectionHeader(title = stringResource(R.string.probe_title))
            Text(
                text = summary,
                style = ObsidianTheme.typography.bodyMedium,
                color = ObsidianTheme.colors.TextSecondary,
            )
        }
    }
}

@Composable
private fun DiagnosticsCompatibilitySummaryPanel(
    supportedCount: Int,
    totalCount: Int,
    authDetails: String,
    authSummary: String,
) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    val progress = if (totalCount > 0) supportedCount.toFloat() / totalCount else null
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianSectionHeader(title = stringResource(R.string.ui_action_compatibility_checks_87d270))
            ObsidianMetricTile(
                label = stringResource(R.string.diagnostic_supported),
                value = stringResource(R.string.settings_diag_features_value, supportedCount, totalCount),
                modifier = Modifier.fillMaxWidth(),
                tone = PillTone.Emerald,
                progress = progress,
            )
            Text(text = authDetails, style = typography.bodyMedium, color = colors.TextSecondary)
            Text(text = authSummary, style = typography.bodyMedium, color = colors.TextSecondary)
        }
    }
}

@Composable
private fun DiagnosticsOemAdapterPanel(
    displayName: String,
    verificationState: String,
    notes: List<String>,
    onNavigate: (AppRoute) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            ObsidianSectionHeader(title = displayName)
            ObsidianPill(label = verificationState, tone = PillTone.Sky, icon = ObsidianIcon.Info)
            notes.forEach { note ->
                Text(
                    text = note,
                    style = ObsidianTheme.typography.bodySmall,
                    color = ObsidianTheme.colors.TextSecondary,
                )
            }
            ObsidianListRow(
                title = stringResource(R.string.shell_title_permissions),
                leadingIcon = ObsidianIcon.Permissions,
                trailing = ObsidianTrailing.Chevron,
                onClick = { onNavigate(AppRoute.Permissions) },
            )
        }
    }
}
