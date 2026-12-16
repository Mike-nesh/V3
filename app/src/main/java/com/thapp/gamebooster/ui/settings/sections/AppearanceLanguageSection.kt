package com.thapp.gamebooster.ui.settings.sections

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
import com.thapp.gamebooster.infrastructure.persistence.normal.AppearancePrefsState
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.settings.AppLanguages
import com.thapp.gamebooster.ui.settings.SettingsIntent
import com.thapp.gamebooster.ui.settings.SettingsUiState

@Composable
fun AppearanceLanguageSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        SettingsLanguagePanel(state, onIntent)
        SettingsAppearancePanels(state, onIntent)
    }
}

@Composable
private fun SettingsLanguagePanel(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            ObsidianListRow(
                title = stringResource(R.string.settings_cat_language),
                subtitle = AppLanguages.displayName(state.activeLanguageTag),
                leadingIcon = ObsidianIcon.Dns,
                trailing = ObsidianTrailing.Chevron,
                enabled = !state.languageAdLoading,
                onClick = { onIntent(SettingsIntent.OpenLanguagePicker) },
            )
            Text(
                text = stringResource(R.string.settings_language_hint),
                color = ObsidianTheme.colors.TextSecondary,
                style = ObsidianTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAppearancePanels(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianListRow(
                title = stringResource(R.string.p6_overlay_text_size_title),
                subtitle = stringResource(R.string.settings_appearance_text_size_hint, state.fontScalePercent),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                AppearancePrefsState.FONT_SCALE_OPTIONS.forEach { percent ->
                    ObsidianFilterChip(
                        label = stringResource(R.string.home_percent, percent),
                        selected = state.fontScalePercent == percent,
                        onClick = { onIntent(SettingsIntent.SelectFontScale(percent)) },
                    )
                }
            }
            ObsidianListRow(
                title = stringResource(R.string.settings_appearance_reduce_animations),
                subtitle = stringResource(R.string.settings_appearance_reduce_animations_hint),
                trailing = ObsidianTrailing.Switch(
                    checked = state.reduceAnimations,
                    onCheckedChange = { onIntent(SettingsIntent.ToggleReduceAnimations(it)) },
                ),
            )
        }
    }
}
