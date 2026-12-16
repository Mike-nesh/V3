package com.thapp.gamebooster.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.LocalWindowLayout
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.WindowLayoutClass
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.session.SessionHubContract.Intent
import com.thapp.gamebooster.ui.session.SessionHubContract.KeyPermission
import com.thapp.gamebooster.ui.session.SessionHubContract.OnboardingState
import com.thapp.gamebooster.ui.session.SessionHubContract.State

private class Shortcut(val route: AppRoute, val titleRes: Int, val icon: ObsidianIcon)

private val SHORTCUTS = listOf(
    Shortcut(AppRoute.Games, R.string.hub_shortcut_games, ObsidianIcon.Games),
    Shortcut(AppRoute.Network, R.string.hub_shortcut_network, ObsidianIcon.Network),
    Shortcut(AppRoute.Catalog, R.string.hub_shortcut_catalog, ObsidianIcon.Filter),
    Shortcut(AppRoute.Monitor, R.string.hub_shortcut_monitor, ObsidianIcon.Cpu),
)

@Composable
fun HomeScreen(
    state: State,
    onIntent: (Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val columns = if (LocalWindowLayout.current == WindowLayoutClass.Expanded) 2 else 1
    ObsidianScreenFeed(columns = columns) {
        if (!state.onboarding.completed) {
            fullSpanItem(key = "onboarding") { Onboarding(state.onboarding, onIntent) }
        }
        item(key = "hero") { HomeLaunchHero(state, onIntent, onNavigate) }
        item(key = "telemetry") { HomeTelemetryStrip(state.telemetry, onIntent, onNavigate) }
        item(key = "optimize") { HomeOptimizeSection(state, onIntent) }
        item(key = "shortcuts") { Shortcuts(onNavigate) }
    }
}

@Composable
private fun Onboarding(onboarding: OnboardingState, onIntent: (Intent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        ObsidianBanner(
            message = stringResource(R.string.hub_welcome),
            actionLabel = stringResource(R.string.hub_dismiss),
            onAction = { onIntent(Intent.CompleteOnboarding) },
        )
        if (!onboarding.hasUsagePermission) {
            ObsidianBanner(
                message = stringResource(R.string.hub_permission_usage),
                tone = BannerTone.Caution,
                actionLabel = stringResource(R.string.hub_grant),
                onAction = { onIntent(Intent.RequestPermission(KeyPermission.USAGE)) },
            )
        }
        if (!onboarding.hasOverlayPermission) {
            ObsidianBanner(
                message = stringResource(R.string.hub_permission_overlay),
                tone = BannerTone.Caution,
                actionLabel = stringResource(R.string.hub_grant),
                onAction = { onIntent(Intent.RequestPermission(KeyPermission.OVERLAY)) },
            )
        }
    }
}

@Composable
private fun Shortcuts(onNavigate: (AppRoute) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        ObsidianSectionHeader(title = stringResource(R.string.hub_shortcuts))
        SHORTCUTS.forEach { shortcut ->
            ObsidianListRow(
                title = stringResource(shortcut.titleRes),
                leadingIcon = shortcut.icon,
                trailing = ObsidianTrailing.Chevron,
                onClick = { onNavigate(shortcut.route) },
            )
        }
    }
}
