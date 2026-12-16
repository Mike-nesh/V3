package com.thapp.gamebooster.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianMetricTile
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.session.SessionHubContract.FpsUnavailable
import com.thapp.gamebooster.ui.session.SessionHubContract.Intent
import com.thapp.gamebooster.ui.session.SessionHubContract.TelemetrySnapshot
import kotlin.math.roundToInt

private const val PERCENT = 100f

@Composable
internal fun HomeTelemetryStrip(
    telemetry: TelemetrySnapshot,
    onIntent: (Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    val missing = stringResource(R.string.hub_missing)
    val openMonitor = Modifier.clickable(role = Role.Button) { onNavigate(AppRoute.Monitor) }
    Column(verticalArrangement = gap) {
        telemetry.readError?.let { error ->
            ObsidianBanner(
                message = error,
                tone = BannerTone.Danger,
                actionLabel = stringResource(R.string.hub_retry),
                onAction = { onIntent(Intent.RefreshTelemetry) },
            )
        }
        Row(horizontalArrangement = gap) {
            ObsidianMetricTile(
                label = stringResource(R.string.hub_fps),
                value = telemetry.fps?.toString() ?: missing,
                modifier = Modifier.weight(1f).then(openMonitor),
                tone = PillTone.Sky,
            )
            ObsidianMetricTile(
                label = stringResource(R.string.hub_temp),
                value = telemetry.tempCelsius?.roundToInt()?.toString() ?: missing,
                modifier = Modifier.weight(1f).then(openMonitor),
                unit = stringResource(R.string.hub_unit_celsius),
            )
        }
        Row(horizontalArrangement = gap) {
            ObsidianMetricTile(
                label = stringResource(R.string.hub_ram),
                value = telemetry.ramUsedPercent?.toString() ?: missing,
                modifier = Modifier.weight(1f).then(openMonitor),
                unit = stringResource(R.string.hub_unit_percent),
                progress = telemetry.ramUsedPercent?.let { it / PERCENT },
            )
            ObsidianMetricTile(
                label = stringResource(R.string.hub_ping),
                value = telemetry.pingMillis?.toString() ?: missing,
                modifier = Modifier.weight(1f).then(openMonitor),
                unit = stringResource(R.string.hub_unit_ms),
                tone = if (telemetry.pingFailed) PillTone.Crimson else PillTone.Sky,
            )
        }
        val notes = listOfNotNull(
            telemetry.thermalStatusRes?.let { stringResource(it) },
            if (telemetry.fps == null) stringResource(telemetry.fpsUnavailable.labelRes()) else null,
            if (telemetry.pingFailed) stringResource(R.string.hub_ping_failed) else null,
            if (telemetry.sensorsNeedPrivilege) stringResource(R.string.hub_sensors_privilege) else null,
        )
        notes.forEach { note ->
            Text(
                text = note,
                style = ObsidianTheme.typography.bodySmall,
                color = ObsidianTheme.colors.TextSecondary,
            )
        }
    }
}

private fun FpsUnavailable.labelRes(): Int = when (this) {
    FpsUnavailable.NO_GAME -> R.string.hub_fps_no_game
    FpsUnavailable.NEEDS_PRIVILEGE -> R.string.hub_fps_privilege
    FpsUnavailable.MEASURING -> R.string.hub_fps_measuring
}
