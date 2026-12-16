package com.thapp.gamebooster.ui.monitoring

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract.FpsUnavailable
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract.LiveMetrics
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianMetricTile
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

private const val METRICS_COLUMNS = 2
private const val PERCENT_DIVISOR = 100f
private const val DEVICE_TEMP_WARN_C = 40f
private const val DEVICE_TEMP_CRIT_C = 45f
private const val SOC_TEMP_WARN_C = 60f
private const val SOC_TEMP_CRIT_C = 75f
private const val RAM_WARN_PERCENT = 75
private const val RAM_CRIT_PERCENT = 90
private const val BATTERY_LOW_PERCENT = 35
private const val BATTERY_CRIT_PERCENT = 20
private const val PING_WARN_MS = 120L

private data class MonitoringTileSpec(
    @param:StringRes val labelRes: Int,
    val value: String,
    val unit: String = "",
    val tone: PillTone = PillTone.Neutral,
    val progress: Float? = null,
)

private data class MonitoringMetricUnits(
    val missing: String,
    val celsius: String,
    val percent: String,
    val ms: String,
)

@Composable
internal fun MonitoringMetrics(liveMetrics: StateFlow<LiveMetrics>) {
    val live by liveMetrics.collectAsStateWithLifecycle()
    val units = MonitoringMetricUnits(
        missing = stringResource(R.string.hub_missing),
        celsius = stringResource(R.string.hub_unit_celsius),
        percent = stringResource(R.string.hub_unit_percent),
        ms = stringResource(R.string.hub_unit_ms),
    )
    val tiles = buildMonitoringTiles(live, units)
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        tiles.chunked(METRICS_COLUMNS).forEach { row ->
            if (row.size == METRICS_COLUMNS) {
                MonitoringMetricPairRow(row.first(), row.last())
            } else {
                val tile = row.first()
                ObsidianMetricTile(
                    label = stringResource(tile.labelRes),
                    value = tile.value,
                    modifier = Modifier.fillMaxWidth(),
                    unit = tile.unit,
                    tone = tile.tone,
                    progress = tile.progress,
                )
            }
        }
        MonitoringTelemetryBadges(live)
        MonitoringTelemetryNotes(live)
    }
}

private fun buildMonitoringTiles(
    live: LiveMetrics,
    units: MonitoringMetricUnits,
): List<MonitoringTileSpec> {
    val fmt: (Float) -> String = { String.format(Locale.getDefault(), "%.1f", it) }
    return listOf(
        MonitoringTileSpec(
            labelRes = R.string.common_fps,
            value = live.liveFps?.toString() ?: units.missing,
            tone = if (live.liveFps != null) PillTone.Emerald else PillTone.Sky,
        ),
        MonitoringTileSpec(
            labelRes = R.string.home_metric_ping,
            value = live.pingMillis?.toString() ?: units.missing,
            unit = if (live.pingMillis != null) units.ms else "",
            tone = monitoringPingTone(live.pingMillis, live.pingFailed),
        ),
        MonitoringTileSpec(
            labelRes = R.string.common_temperature,
            value = live.liveTempCelsius?.let(fmt) ?: units.missing,
            unit = if (live.liveTempCelsius != null) units.celsius else "",
            tone = monitoringThermalTone(live.liveTempCelsius, DEVICE_TEMP_WARN_C, DEVICE_TEMP_CRIT_C),
        ),
        MonitoringTileSpec(
            labelRes = R.string.home_metric_ram,
            value = live.liveRamUsedPercent?.toString() ?: units.missing,
            unit = if (live.liveRamUsedPercent != null) units.percent else "",
            tone = monitoringRamTone(live.liveRamUsedPercent),
            progress = live.liveRamUsedPercent?.let { it / PERCENT_DIVISOR },
        ),
        MonitoringTileSpec(
            labelRes = R.string.catalog_cpu_6,
            value = live.liveCpuTempC?.let(fmt) ?: units.missing,
            unit = if (live.liveCpuTempC != null) units.celsius else "",
            tone = monitoringThermalTone(live.liveCpuTempC, SOC_TEMP_WARN_C, SOC_TEMP_CRIT_C),
        ),
        MonitoringTileSpec(
            labelRes = R.string.home_metric_gpu,
            value = live.liveGpuTempC?.let(fmt) ?: units.missing,
            unit = if (live.liveGpuTempC != null) units.celsius else "",
            tone = monitoringThermalTone(live.liveGpuTempC, SOC_TEMP_WARN_C, SOC_TEMP_CRIT_C),
        ),
        MonitoringTileSpec(
            labelRes = R.string.common_battery,
            value = live.liveBatteryPercent?.toString() ?: units.missing,
            unit = if (live.liveBatteryPercent != null) units.percent else "",
            tone = monitoringBatteryTone(live.liveBatteryPercent, live.batteryCharging),
            progress = live.liveBatteryPercent?.let { it / PERCENT_DIVISOR },
        ),
    )
}

@Composable
private fun MonitoringMetricPairRow(left: MonitoringTileSpec, right: MonitoringTileSpec) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
    ) {
        ObsidianMetricTile(
            label = stringResource(left.labelRes),
            value = left.value,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            unit = left.unit,
            tone = left.tone,
            progress = left.progress,
        )
        ObsidianMetricTile(
            label = stringResource(right.labelRes),
            value = right.value,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            unit = right.unit,
            tone = right.tone,
            progress = right.progress,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitoringTelemetryBadges(live: LiveMetrics) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    val ramFreeLabel = live.liveRamFreeMb?.let { stringResource(R.string.metric_mb, it) }
        ?: stringResource(R.string.metric_missing_mb)
    FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
        live.thermalStatusRes?.let { statusRes ->
            ObsidianPill(
                label = stringResource(statusRes),
                tone = monitoringThermalTone(live.liveTempCelsius, DEVICE_TEMP_WARN_C, DEVICE_TEMP_CRIT_C),
                icon = ObsidianIcon.Thermal,
            )
        }
        ObsidianPill(
            label = ramFreeLabel,
            tone = PillTone.Neutral,
            icon = ObsidianIcon.Memory,
        )
        if (live.liveBatteryPercent != null) {
            ObsidianPill(
                label = stringResource(
                    if (live.batteryCharging) {
                        R.string.diagnostics_message_charging_38
                    } else {
                        R.string.home_battery_discharging
                    },
                ),
                tone = if (live.batteryCharging) PillTone.Emerald else PillTone.Neutral,
                icon = ObsidianIcon.Battery,
            )
        }
    }
}

@Composable
private fun MonitoringTelemetryNotes(live: LiveMetrics) {
    val notes = buildList {
        if (live.liveFps == null) {
            add(stringResource(monitoringFpsReasonRes(live.fpsUnavailable)))
        }
        if (live.liveCpuTempC == null || live.liveGpuTempC == null) {
            add(
                stringResource(
                    if (live.sensorsNeedPrivilege) {
                        R.string.home_sensor_needs_privilege
                    } else {
                        R.string.home_sensor_unavailable
                    },
                ),
            )
        }
        if (live.pingMillis == null) {
            val pingNote = stringResource(
                if (live.pingFailed) R.string.home_ping_failed else R.string.home_fps_measuring,
            )
            if (pingNote !in this) add(pingNote)
        }
    }
    if (notes.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        notes.forEach { note ->
            Text(
                text = note,
                style = ObsidianTheme.typography.bodySmall,
                color = ObsidianTheme.colors.TextSecondary,
            )
        }
    }
}

@StringRes
private fun monitoringFpsReasonRes(reason: FpsUnavailable): Int = when (reason) {
    FpsUnavailable.NO_GAME -> R.string.home_fps_no_game
    FpsUnavailable.NEEDS_PRIVILEGE -> R.string.home_fps_needs_privilege
    FpsUnavailable.MEASURING -> R.string.home_fps_measuring
}

internal fun monitoringThermalTone(tempCelsius: Float?, warnAt: Float, critAt: Float): PillTone = when {
    tempCelsius == null -> PillTone.Neutral
    tempCelsius >= critAt -> PillTone.Crimson
    tempCelsius >= warnAt -> PillTone.Amber
    else -> PillTone.Sky
}

private fun monitoringRamTone(usedPercent: Int?): PillTone = when {
    usedPercent == null -> PillTone.Neutral
    usedPercent >= RAM_CRIT_PERCENT -> PillTone.Crimson
    usedPercent >= RAM_WARN_PERCENT -> PillTone.Amber
    else -> PillTone.Sky
}

private fun monitoringBatteryTone(percent: Int?, charging: Boolean): PillTone = when {
    percent == null -> PillTone.Neutral
    charging -> PillTone.Emerald
    percent <= BATTERY_CRIT_PERCENT -> PillTone.Crimson
    percent <= BATTERY_LOW_PERCENT -> PillTone.Amber
    else -> PillTone.Neutral
}

private fun monitoringPingTone(pingMillis: Long?, failed: Boolean): PillTone = when {
    failed -> PillTone.Crimson
    pingMillis == null -> PillTone.Neutral
    pingMillis >= PING_WARN_MS -> PillTone.Amber
    else -> PillTone.Sky
}
