package com.thapp.gamebooster.ui.monitoring

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.monitor.overlay.OverlayPermissionHelper
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
fun OverlayControlCard(
    modifier: Modifier = Modifier,
    viewModel: OverlayControlViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()

    MonitoringOnResumeEffect(viewModel) { viewModel.refresh() }

    ObsidianPanel(
        modifier = modifier.fillMaxWidth(),
        tone = if (state.running) PanelTone.Accent else PanelTone.Surface,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            MonitoringOverlayHeader(context, state, viewModel)
            MonitoringOverlayMetricsSelector(state.config, viewModel::toggleMetric)
            MonitoringOverlayCornerSelector(state.config.corner, viewModel::selectCorner)
            MonitoringOverlayStyleSelectors(state.config, viewModel)
            state.error?.takeIf { it.isNotBlank() }?.let { error ->
                ObsidianBanner(message = error, tone = BannerTone.Caution)
            }
        }
    }
}

@Composable
private fun MonitoringOverlayHeader(
    context: Context,
    state: OverlayUiState,
    viewModel: OverlayControlViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        ObsidianListRow(
            title = stringResource(R.string.diagnostic_overlay),
            subtitle = stringResource(R.string.screen_readings_while_playing),
            leadingIcon = ObsidianIcon.Diagnostics,
            enabled = !state.starting,
            trailing = ObsidianTrailing.Switch(
                checked = state.running,
                onCheckedChange = { enabled ->
                    viewModel.toggleRunning(enabled) {
                        OverlayPermissionHelper.openPermissionSettings(context)
                    }
                },
            ),
        )
        MonitoringOverlayStatusPills(state)
        if (!state.hasPermission) {
            ObsidianBanner(
                message = stringResource(R.string.screen_overlay_permission_needed),
                tone = BannerTone.Caution,
                actionLabel = stringResource(R.string.screen_open_settings),
                onAction = { OverlayPermissionHelper.openPermissionSettings(context) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitoringOverlayStatusPills(state: OverlayUiState) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
        ObsidianPill(
            label = stringResource(if (state.running) R.string.common_on else R.string.common_off),
            tone = if (state.running) PillTone.Emerald else PillTone.Neutral,
            icon = if (state.running) ObsidianIcon.Check else null,
        )
        ObsidianPill(
            label = stringResource(
                if (state.hasPermission) {
                    R.string.screen_permission_granted
                } else {
                    R.string.screen_overlay_permission_needed
                },
            ),
            tone = if (state.hasPermission) PillTone.Emerald else PillTone.Amber,
            icon = ObsidianIcon.Permissions,
        )
    }
}

@Composable
private fun MonitoringOnResumeEffect(key: Any, onResume: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onResume)
    DisposableEffect(lifecycleOwner, key) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) latest()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
