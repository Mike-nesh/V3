package com.thapp.gamebooster.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianGlyph
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.settings.sections.AboutSection
import com.thapp.gamebooster.ui.settings.sections.AppearanceLanguageSection
import com.thapp.gamebooster.ui.settings.sections.PrivacySection
import com.thapp.gamebooster.ui.settings.sections.SessionSection

private const val SIDE_RAIL_UNITS = 8

class SettingsActions(
    val onIntent: (SettingsIntent) -> Unit,
    val onNavigate: (AppRoute) -> Unit,
    val onOpenPermissions: () -> Unit,
)

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    twoPane: Boolean,
    actions: SettingsActions,
) {
    if (twoPane) {
        Row(Modifier.fillMaxSize()) {
            SettingsCategoryRail(
                selected = state.selectedCategory,
                onSelect = { actions.onIntent(SettingsIntent.SelectCategory(it)) },
                modifier = Modifier
                    .width(ObsidianTheme.dimens.Space32 * SIDE_RAIL_UNITS)
                    .fillMaxHeight(),
            )
            Box(Modifier.weight(1f)) {
                ObsidianScreenFeed {
                    settingsMessageItem(state, actions)
                    settingsCategoryBlock(state.selectedCategory, state, actions)
                }
            }
        }
    } else {
        ObsidianScreenFeed {
            settingsMessageItem(state, actions)
            SettingsCategory.entries.forEach { category ->
                settingsCategoryBlock(category, state, actions, topSpacing = category != SettingsCategory.GENERAL)
            }
        }
    }
    SettingsDialogs(state, actions.onIntent)
}

private fun LazyGridScope.settingsMessageItem(state: SettingsUiState, actions: SettingsActions) {
    val message = state.message ?: return
    fullSpanItem(key = "settings_message") {
        ObsidianBanner(
            message = when (message) {
                is SettingsMessage.Res -> stringResource(message.id)
                is SettingsMessage.Text -> message.value
            },
            tone = BannerTone.Info,
            actionLabel = stringResource(R.string.home_dismiss),
            onAction = { actions.onIntent(SettingsIntent.DismissMessage) },
        )
    }
}

private fun LazyGridScope.settingsCategoryBlock(
    category: SettingsCategory,
    state: SettingsUiState,
    actions: SettingsActions,
    topSpacing: Boolean = false,
) {
    fullSpanItem(key = "settings_header_${category.name}") {
        ObsidianSectionHeader(
            title = stringResource(category.titleRes),
            modifier = if (topSpacing) Modifier.padding(top = ObsidianTheme.dimens.Space8) else Modifier,
        )
    }
    fullSpanItem(key = "settings_section_${category.name}") {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            when (category) {
                SettingsCategory.GENERAL -> AppearanceLanguageSection(state, actions.onIntent)
                SettingsCategory.GAME_SESSION -> SessionSection(state, actions.onIntent, actions.onOpenPermissions)
                SettingsCategory.PRIVACY_LEGAL -> PrivacySection(state, actions.onIntent)
                SettingsCategory.ABOUT -> AboutSection()
            }
        }
    }
}

@Composable
private fun SettingsCategoryRail(
    selected: SettingsCategory,
    onSelect: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(
                start = dimens.ScreenPadding,
                top = dimens.ScreenPadding,
                end = dimens.Space8,
                bottom = dimens.SectionGap,
            ),
        verticalArrangement = Arrangement.spacedBy(dimens.Space8),
    ) {
        SettingsCategory.entries.forEach { category ->
            val isSelected = category == selected
            ObsidianPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { this.selected = isSelected },
                tone = if (isSelected) PanelTone.Accent else PanelTone.Surface,
                onClick = { onSelect(category) },
                contentPadding = dimens.Space12,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
                ) {
                    ObsidianGlyph(
                        icon = category.icon,
                        contentDescription = null,
                        tint = if (isSelected) colors.Emerald else colors.TextSecondary,
                        size = dimens.Space20,
                    )
                    Text(
                        text = stringResource(category.titleRes),
                        color = if (isSelected) colors.Emerald else colors.TextPrimary,
                        style = ObsidianTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}
