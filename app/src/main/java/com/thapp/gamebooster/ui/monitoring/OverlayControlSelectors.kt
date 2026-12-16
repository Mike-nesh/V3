package com.thapp.gamebooster.ui.monitoring

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.monitor.overlay.OverlayConfig
import com.thapp.gamebooster.monitor.overlay.OverlayCorner
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val INTERVAL_FAST_MS = 500L
private const val INTERVAL_NORMAL_MS = 1000L
private const val INTERVAL_ECO_MS = 2000L

private const val TEXT_SIZE_XS = 10f
private const val TEXT_SIZE_SM = 12f
private const val TEXT_SIZE_MD = 14f
private const val TEXT_SIZE_LG = 16f

private val INTERVAL_OPTIONS = listOf(
    INTERVAL_FAST_MS to R.string.p6_overlay_interval_fast,
    INTERVAL_NORMAL_MS to R.string.p6_overlay_interval_normal,
    INTERVAL_ECO_MS to R.string.p6_overlay_interval_eco,
)

private val TEXT_SIZE_OPTIONS = listOf(TEXT_SIZE_XS, TEXT_SIZE_SM, TEXT_SIZE_MD, TEXT_SIZE_LG)

private val COLOR_OPTIONS = listOf(
    OVERLAY_COLOR_ICE to R.string.p6_overlay_color_ice,
    OVERLAY_COLOR_GREEN to R.string.p6_overlay_color_green,
    OVERLAY_COLOR_CYAN to R.string.p6_overlay_color_cyan,
    OVERLAY_COLOR_AMBER to R.string.p6_overlay_color_amber,
)

private val CORNER_OPTIONS = listOf(
    R.string.screen_top_left to OverlayCorner.TOP_START,
    R.string.screen_top_right to OverlayCorner.TOP_END,
    R.string.screen_bottom_left to OverlayCorner.BOTTOM_START,
    R.string.screen_bottom_right to OverlayCorner.BOTTOM_END,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonitoringOverlayMetricsSelector(
    config: OverlayConfig,
    onToggle: (OverlayMetricField) -> Unit,
) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        MonitoringOverlaySelectorTitle(R.string.p6_overlay_metrics_title)
        Text(
            text = stringResource(R.string.p6_overlay_metrics_hint),
            style = ObsidianTheme.typography.bodySmall,
            color = ObsidianTheme.colors.TextSecondary,
        )
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            listOf(
                Triple(OverlayMetricField.FPS, config.showFps, R.string.common_fps),
                Triple(OverlayMetricField.BATTERY, config.showBattery, R.string.common_battery),
                Triple(OverlayMetricField.MEMORY, config.showMemory, R.string.catalog_ram_194),
                Triple(OverlayMetricField.TEMPERATURE, config.showTemperature, R.string.common_temperature),
                Triple(OverlayMetricField.NETWORK, config.showNetwork, R.string.p6_overlay_metric_ping),
            ).forEach { (field, active, labelRes) ->
                ObsidianFilterChip(
                    label = stringResource(labelRes),
                    selected = active,
                    onClick = { onToggle(field) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonitoringOverlayCornerSelector(
    selected: OverlayCorner,
    onSelect: (OverlayCorner) -> Unit,
) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        MonitoringOverlaySelectorTitle(R.string.ui_overlay_position)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            CORNER_OPTIONS.forEach { (labelRes, corner) ->
                ObsidianFilterChip(
                    label = stringResource(labelRes),
                    selected = selected == corner,
                    onClick = { onSelect(corner) },
                )
            }
        }
    }
}

@Composable
internal fun MonitoringOverlayStyleSelectors(
    config: OverlayConfig,
    viewModel: OverlayControlViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        MonitoringOverlayIntervalSelector(config.updateIntervalMillis, viewModel::selectInterval)
        MonitoringOverlayTextSizeSelector(config.textSizeSp, viewModel::selectTextSize)
        MonitoringOverlayColorSelector(config.textColorArgb, viewModel::selectTextColor)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitoringOverlayIntervalSelector(
    selectedMillis: Long,
    onSelect: (Long) -> Unit,
) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        MonitoringOverlaySelectorTitle(R.string.p6_overlay_interval_title)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            INTERVAL_OPTIONS.forEach { (millis, labelRes) ->
                ObsidianFilterChip(
                    label = stringResource(labelRes),
                    selected = selectedMillis == millis,
                    onClick = { onSelect(millis) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitoringOverlayTextSizeSelector(
    selectedSizeSp: Float,
    onSelect: (Float) -> Unit,
) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        MonitoringOverlaySelectorTitle(R.string.p6_overlay_text_size_title)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            TEXT_SIZE_OPTIONS.forEach { size ->
                ObsidianFilterChip(
                    label = stringResource(R.string.p6_overlay_sp_format, size.toInt()),
                    selected = selectedSizeSp.toInt() == size.toInt(),
                    onClick = { onSelect(size) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitoringOverlayColorSelector(
    selectedArgb: Int,
    onSelect: (Int) -> Unit,
) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        MonitoringOverlaySelectorTitle(R.string.p6_overlay_color_title)
        FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
            COLOR_OPTIONS.forEach { (argb, labelRes) ->
                ObsidianFilterChip(
                    label = stringResource(labelRes),
                    selected = selectedArgb == argb,
                    onClick = { onSelect(argb) },
                )
            }
        }
    }
}

@Composable
private fun MonitoringOverlaySelectorTitle(@StringRes titleRes: Int) {
    Text(
        text = stringResource(titleRes),
        style = ObsidianTheme.typography.titleSmall,
        color = ObsidianTheme.colors.TextPrimary,
    )
}
