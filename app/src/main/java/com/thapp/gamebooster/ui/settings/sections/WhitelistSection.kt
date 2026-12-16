package com.thapp.gamebooster.ui.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.settings.SettingsIntent
import com.thapp.gamebooster.ui.settings.SettingsUiState
import com.thapp.gamebooster.ui.settings.WhitelistApp

@Composable
fun WhitelistSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        SettingsWhitelistSummaryPanel(state, onIntent)
        SettingsWhitelistUserPanel(state, onIntent)
    }
}

@Composable
private fun SettingsWhitelistSummaryPanel(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Elevated) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_protected_title),
                    style = ObsidianTheme.typography.titleMedium,
                    color = colors.TextPrimary,
                )
                ObsidianPill(
                    label = state.protectedAppCount.toString(),
                    tone = PillTone.Emerald,
                    icon = ObsidianIcon.Shield,
                )
            }
            Text(
                text = stringResource(R.string.settings_protected_count, state.protectedAppCount),
                color = colors.TextSecondary,
                style = ObsidianTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.settings_whitelist_hint),
                color = colors.TextSecondary,
                style = ObsidianTheme.typography.bodyMedium,
            )
            ObsidianButton(
                label = stringResource(R.string.settings_whitelist_add),
                onClick = { onIntent(SettingsIntent.OpenWhitelistPicker) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Primary,
                icon = ObsidianIcon.Add,
                enabled = !state.whitelistBusy,
            )
        }
    }
}

@Composable
private fun SettingsWhitelistUserPanel(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Text(
                text = stringResource(R.string.settings_whitelist_mine_title),
                style = ObsidianTheme.typography.titleMedium,
                color = colors.TextPrimary,
            )
            if (state.whitelistApps.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_whitelist_empty),
                    color = colors.TextSecondary,
                    style = ObsidianTheme.typography.bodyMedium,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(dimens.Space4)) {
                    state.whitelistApps.forEach { app ->
                        SettingsWhitelistRow(app, !state.whitelistBusy, onIntent)
                    }
                }
                ObsidianButton(
                    label = stringResource(R.string.settings_whitelist_clear),
                    onClick = { onIntent(SettingsIntent.AskClearWhitelist) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                    icon = ObsidianIcon.Delete,
                    enabled = !state.whitelistBusy,
                )
            }
        }
    }
}

@Composable
private fun SettingsWhitelistRow(app: WhitelistApp, enabled: Boolean, onIntent: (SettingsIntent) -> Unit) {
    ObsidianListRow(
        title = app.label,
        subtitle = if (app.label != app.packageName) app.packageName else null,
        leadingIcon = ObsidianIcon.Shield,
        trailing = ObsidianTrailing.Custom {
            ObsidianButton(
                label = stringResource(R.string.common_remove),
                onClick = { onIntent(SettingsIntent.RemoveWhitelistApp(app.packageName)) },
                variant = ButtonVariant.Tonal,
                enabled = enabled,
            )
        },
        enabled = enabled,
    )
}
