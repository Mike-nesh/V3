package com.thapp.gamebooster.ui.catalog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.report.CompatibilityFormatter
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianAction
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
internal fun CatalogSession(
    state: CatalogActionsContract.State,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val hasGame = state.packageName != DEFAULT_PROFILE_PACKAGE_NAME
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(dimens.ItemGap),
    ) {
        CatalogSessionHero(state = state, hasGame = hasGame, onNavigate = onNavigate)
        CatalogSessionPanel(state = state, hasGame = hasGame, onIntent = onIntent, onNavigate = onNavigate)
        CatalogSessionFeedback(state = state)
    }
}

@Composable
private fun CatalogSessionHero(
    state: CatalogActionsContract.State,
    hasGame: Boolean,
    onNavigate: (AppRoute) -> Unit,
) {
    val context = LocalContext.current
    val formatter = remember(context) { CompatibilityFormatter(context) }
    val modeTone = when (state.activeAuthorizationMode) {
        AuthorizationMode.ROOT_DIRECT -> PillTone.Crimson
        AuthorizationMode.SHELL_LEGACY, AuthorizationMode.SHELL_TLS -> PillTone.Sky
        AuthorizationMode.NORMAL, AuthorizationMode.UNAVAILABLE -> PillTone.Emerald
    }
    ObsidianHero(
        title = stringResource(R.string.shell_title_catalog),
        subtitle = stringResource(R.string.shell_tool_catalog_desc),
        statusLabel = formatter.authorizationMode(state.activeAuthorizationMode),
        statusTone = modeTone,
        primaryAction = ObsidianAction(
            label = stringResource(
                if (hasGame) R.string.ui_action_change_game_51381b else R.string.ui_choose_game,
            ),
            onClick = { onNavigate(AppRoute.Games) },
            icon = ObsidianIcon.Games,
        ),
        secondaryAction = ObsidianAction(
            label = stringResource(
                if (state.vipUnlocked) R.string.screen_watch_ad_hour else R.string.controls_unlock_vip_ad,
            ),
            onClick = { onNavigate(AppRoute.Rewards) },
            icon = ObsidianIcon.Vip,
        ),
    )
}

@Composable
private fun CatalogSessionPanel(
    state: CatalogActionsContract.State,
    hasGame: Boolean,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val activeGameTitle = state.gameLabel.takeIf { hasGame } ?: stringResource(R.string.deck_pick)
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.deck_title),
                subtitle = activeGameTitle,
            )
            if (hasGame) {
                CatalogSessionGameToggles(state = state, onIntent = onIntent)
            }
            if (state.vipUnlocked) {
                ObsidianListRow(
                    title = stringResource(R.string.settings_vip_remaining),
                    leadingIcon = ObsidianIcon.Vip,
                    trailing = ObsidianTrailing.Value(state.vipRemainingFormatted),
                )
            }
            CatalogSessionLinks(onNavigate = onNavigate)
        }
    }
}

@Composable
private fun CatalogSessionGameToggles(
    state: CatalogActionsContract.State,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
) {
    ObsidianListRow(
        title = stringResource(R.string.gb3_focus_title),
        subtitle = stringResource(R.string.gb3_focus_subtitle),
        leadingIcon = ObsidianIcon.Boost,
        trailing = ObsidianTrailing.Switch(
            checked = state.focusEnabled,
            onCheckedChange = { onIntent(CatalogActionsContract.Intent.SetFocus(it)) },
        ),
        enabled = !state.isWorking,
    )
    ObsidianListRow(
        title = stringResource(R.string.gb3_shield_title),
        subtitle = stringResource(R.string.gb3_shield_subtitle),
        leadingIcon = ObsidianIcon.Shield,
        trailing = ObsidianTrailing.Switch(
            checked = state.autoShieldEnabled,
            onCheckedChange = { onIntent(CatalogActionsContract.Intent.SetAutoShield(it)) },
        ),
        enabled = !state.isWorking,
    )
    ObsidianBanner(
        message = stringResource(R.string.gb3_session_auto_note),
        tone = BannerTone.Info,
    )
}

@Composable
private fun CatalogSessionLinks(onNavigate: (AppRoute) -> Unit) {
    ObsidianListRow(
        title = stringResource(R.string.common_open_adb),
        leadingIcon = ObsidianIcon.Adb,
        trailing = ObsidianTrailing.Chevron,
        onClick = { onNavigate(AppRoute.Adb) },
    )
    ObsidianListRow(
        title = stringResource(R.string.ui_game_profile),
        leadingIcon = ObsidianIcon.Games,
        trailing = ObsidianTrailing.Chevron,
        onClick = { onNavigate(AppRoute.Games) },
    )
    ObsidianListRow(
        title = stringResource(R.string.gb2_permissions),
        leadingIcon = ObsidianIcon.Permissions,
        trailing = ObsidianTrailing.Chevron,
        onClick = { onNavigate(AppRoute.Permissions) },
    )
}

@Composable
private fun CatalogSessionFeedback(state: CatalogActionsContract.State) {
    if (state.isWorking) {
        ObsidianBanner(
            message = stringResource(R.string.controls_working),
            tone = BannerTone.Info,
        )
    }
    if (state.statusMessage.isNotBlank()) {
        ObsidianBanner(
            message = state.statusMessage,
            tone = BannerTone.Info,
        )
    }
}
