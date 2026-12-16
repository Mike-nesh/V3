package com.thapp.gamebooster.ui.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.report.CompatibilityFormatter
import com.thapp.gamebooster.compat.report.HardwareTopologyFormatter
import com.thapp.gamebooster.compat.report.NetworkBackendFormatter
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.ui.design.components.LocalWindowLayout
import com.thapp.gamebooster.ui.design.components.ObsidianAction
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.WindowLayoutClass
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.permissions.PermissionSummary
import com.thapp.gamebooster.ui.permissions.PermissionsUiState
import com.thapp.gamebooster.ui.permissions.PermissionsViewModel

private const val EXPANDED_COLUMNS = 2

@Composable
fun DiagnosticsRoute(
    onNavigate: (AppRoute) -> Unit,
    permissionsViewModel: PermissionsViewModel,
    viewModel: DiagnosticsViewModel = hiltViewModel(),
) {
    DiagnosticsObserveEffects(viewModel)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val permissions by permissionsViewModel.uiState.collectAsStateWithLifecycle()
    DiagnosticsScreen(
        uiState = state,
        permissions = permissions,
        onNavigate = onNavigate,
        onRetry = { viewModel.onIntent(DiagnosticsIntent.Retry) },
        onExport = { viewModel.onIntent(DiagnosticsIntent.Export) },
    )
}

@Composable
fun DiagnosticsScreen(
    uiState: DiagnosticsUiState,
    permissions: PermissionsUiState,
    onNavigate: (AppRoute) -> Unit,
    onRetry: () -> Unit,
    onExport: (() -> Unit)? = null,
) {
    when (uiState) {
        DiagnosticsUiState.Loading -> ObsidianScreenFeed {
            fullSpanItem(key = "diagnostics_loading") {
                ObsidianStateView(
                    kind = ObsidianStateKind.Loading,
                    title = stringResource(R.string.shell_title_diagnostics),
                    message = stringResource(R.string.ui_action_reading_hardware_and_compatibility_ab0f58),
                )
            }
        }
        is DiagnosticsUiState.Error -> ObsidianScreenFeed {
            fullSpanItem(key = "diagnostics_error") {
                ObsidianStateView(
                    kind = ObsidianStateKind.Error,
                    title = stringResource(R.string.ui_action_could_not_load_data_d894b5),
                    message = uiState.message,
                    primaryActionLabel = stringResource(R.string.ui_action_retry_adec7b),
                    onPrimaryAction = onRetry,
                )
            }
        }
        is DiagnosticsUiState.Success -> DiagnosticsSuccessScreen(
            uiState = uiState,
            permissions = permissions,
            onNavigate = onNavigate,
            onRetry = onRetry,
            onExport = onExport,
        )
    }
}

@Composable
private fun DiagnosticsSuccessScreen(
    uiState: DiagnosticsUiState.Success,
    permissions: PermissionsUiState,
    onNavigate: (AppRoute) -> Unit,
    onRetry: () -> Unit,
    onExport: (() -> Unit)?,
) {
    val context = LocalContext.current
    val formatters = remember(context) {
        DiagnosticsFormatters(
            compatibility = CompatibilityFormatter(context),
            network = NetworkBackendFormatter(context),
            topology = HardwareTopologyFormatter(context),
        )
    }
    val features = remember(uiState.oemCompatibility.supportedFeatures) {
        uiState.oemCompatibility.supportedFeatures.values.toList()
    }
    val supportedCount = remember(features) {
        features.count { it.support == FeatureSupport.SUPPORTED }
    }
    var selectedFilter by rememberSaveable { mutableStateOf(DiagnosticsMatrixFilter.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filteredFeatures = remember(features, selectedFilter, searchQuery, formatters) {
        filterDiagnosticsFeatures(features, selectedFilter, searchQuery, formatters.compatibility)
    }
    val columns = if (LocalWindowLayout.current == WindowLayoutClass.Expanded) EXPANDED_COLUMNS else 1

    ObsidianScreenFeed(columns = columns) {
        fullSpanItem(key = "diagnostics_hero") {
            DiagnosticsHeroCard(
                deviceName = formatters.compatibility.deviceName(uiState.deviceProfile),
                canExport = onExport != null && uiState.report != null,
                onExport = { onExport?.invoke() },
                onRetry = onRetry,
            )
        }
        fullSpanItem(key = "diagnostics_permissions") {
            PermissionSummary(uiState = permissions, onNavigate = onNavigate)
        }
        item(key = "diagnostics_device") {
            DiagnosticsDeviceSection(uiState = uiState, formatter = formatters.compatibility)
        }
        item(key = "diagnostics_topology") {
            DiagnosticsTopologySection(
                uiState = uiState,
                formatters = formatters,
                supportedCount = supportedCount,
                totalCount = features.size,
                onNavigate = onNavigate,
            )
        }
        diagnosticsMatrixSection(
            filtered = filteredFeatures,
            selected = selectedFilter,
            onSelectFilter = { selectedFilter = it },
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            formatter = formatters.compatibility,
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun DiagnosticsHeroCard(
    deviceName: String,
    canExport: Boolean,
    onExport: () -> Unit,
    onRetry: () -> Unit,
) {
    ObsidianHero(
        title = stringResource(R.string.shell_title_diagnostics),
        subtitle = deviceName,
        statusLabel = stringResource(R.string.ui_action_know_your_device_ec75c1),
        statusTone = PillTone.Sky,
        primaryAction = ObsidianAction(
            label = stringResource(R.string.ui_action_share_diagnostics_224e40),
            onClick = onExport,
            icon = ObsidianIcon.Share,
            enabled = canExport,
        ),
        secondaryAction = ObsidianAction(
            label = stringResource(R.string.ui_action_refresh_reading_e03939),
            onClick = onRetry,
            icon = ObsidianIcon.Refresh,
        ),
    )
}
