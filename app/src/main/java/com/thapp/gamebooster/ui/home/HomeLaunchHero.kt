package com.thapp.gamebooster.ui.home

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
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.session.SessionHubContract.Intent
import com.thapp.gamebooster.ui.session.SessionHubContract.SessionMode
import com.thapp.gamebooster.ui.session.SessionHubContract.State

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeLaunchHero(
    state: State,
    onIntent: (Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val session = state.session
    val busy = state.isWorking || state.optimize.running
    val spacing = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Elevated) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianPill(
                label = stringResource(
                    if (session.sessionActive) R.string.hub_session_active else R.string.hub_session_inactive,
                ),
                tone = if (session.sessionActive) PillTone.Emerald else PillTone.Neutral,
            )
            Text(
                text = session.gameLabel,
                style = ObsidianTheme.typography.headlineMedium,
                color = ObsidianTheme.colors.TextPrimary,
            )
            FlowRow(horizontalArrangement = spacing, verticalArrangement = spacing) {
                SessionMode.entries.forEach { mode ->
                    val selected = mode == session.mode
                    ObsidianPill(
                        label = stringResource(mode.labelRes()),
                        tone = when {
                            !selected -> PillTone.Neutral
                            session.modeReady -> PillTone.Emerald
                            else -> PillTone.Amber
                        },
                        icon = if (selected) ObsidianIcon.Check else null,
                    )
                }
            }
            FlowRow(horizontalArrangement = spacing, verticalArrangement = spacing) {
                ObsidianFilterChip(
                    label = stringResource(R.string.hub_auto_shield),
                    selected = session.autoShield,
                    onClick = { onIntent(Intent.ToggleAutoShield) },
                    icon = ObsidianIcon.Shield,
                )
                ObsidianFilterChip(
                    label = stringResource(R.string.hub_focus),
                    selected = session.focus,
                    onClick = { onIntent(Intent.ToggleFocus) },
                )
            }
            if (!session.modeReady) {
                ObsidianBanner(
                    message = stringResource(R.string.hub_mode_not_ready),
                    tone = BannerTone.Caution,
                    actionLabel = stringResource(R.string.hub_review),
                    onAction = { onNavigate(AppRoute.Permissions) },
                )
            }
            when {
                session.sessionActive -> ObsidianButton(
                    label = stringResource(R.string.hub_finish_restore),
                    onClick = { onIntent(Intent.RestoreSnapshot) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Destructive,
                    icon = ObsidianIcon.Stop,
                    enabled = !busy,
                    loading = state.isWorking,
                )
                session.hasGame -> ObsidianButton(
                    label = stringResource(R.string.hub_optimize_launch),
                    onClick = { onIntent(Intent.RunQuickOptimize) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = ObsidianIcon.Boost,
                    enabled = !busy,
                    loading = busy,
                )
                else -> ObsidianButton(
                    label = stringResource(R.string.hub_choose_game),
                    onClick = { onNavigate(AppRoute.Games) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = ObsidianIcon.Games,
                )
            }
            if (session.hasGame && !session.sessionActive) {
                ObsidianButton(
                    label = stringResource(R.string.hub_change_game),
                    onClick = { onNavigate(AppRoute.Games) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Ghost,
                    enabled = !busy,
                )
            }
        }
    }
}

private fun SessionMode.labelRes(): Int = when (this) {
    SessionMode.NORMAL -> R.string.hub_mode_normal
    SessionMode.ADB -> R.string.hub_mode_adb
    SessionMode.ROOT -> R.string.hub_mode_root
}
