package com.thapp.gamebooster.ui.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.engines.dnd.DndGamingProfile
import com.thapp.gamebooster.engines.dnd.DndStatusSummary
import com.thapp.gamebooster.engines.dnd.toStatusSummary
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.settings.BreakReminderSettingsCard
import com.thapp.gamebooster.ui.settings.SettingsIntent
import com.thapp.gamebooster.ui.settings.SettingsUiState

@Composable
fun SessionSection(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    onOpenPermissions: () -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        SettingsDndProfilePanel(state, onIntent, onOpenPermissions)
        BreakReminderSettingsCard(
            intervalInput = state.breakReminderIntervalInput,
            configuredMinutes = state.breakReminderConfiguredMinutes,
            notificationsEnabled = state.notificationsEnabled,
            saving = state.breakReminderSaving,
            deliveryStatus = state.breakReminderDeliveryStatus,
            validInput = state.isBreakReminderInputValid,
            onInputChange = { onIntent(SettingsIntent.UpdateBreakReminderInterval(it)) },
            onApply = { onIntent(SettingsIntent.ApplyBreakReminder) },
            onDisable = { onIntent(SettingsIntent.DisableBreakReminder) },
            onOpenNotifications = { onIntent(SettingsIntent.OpenNotificationSettings) },
        )
        WhitelistSection(state, onIntent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsDndProfilePanel(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    onOpenPermissions: () -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val context = LocalContext.current
    val status: DndStatusSummary? = state.dndState?.toStatusSummary(context)

    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Text(
                text = stringResource(R.string.settings_dnd_profile_title),
                style = ObsidianTheme.typography.titleMedium,
                color = colors.TextPrimary,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                DndGamingProfile.entries.forEach { profile ->
                    ObsidianFilterChip(
                        label = stringResource(profile.titleRes),
                        selected = state.dndProfile == profile,
                        onClick = { onIntent(SettingsIntent.SelectDndProfile(profile)) },
                    )
                }
            }
            Text(
                text = stringResource(state.dndProfile.subtitleRes),
                color = colors.TextSecondary,
                style = ObsidianTheme.typography.bodySmall,
            )
            if (status != null) {
                if (!status.isPermissionGranted) {
                    ObsidianBanner(
                        message = status.userHint,
                        tone = BannerTone.Caution,
                        actionLabel = stringResource(R.string.settings_dnd_grant_access),
                        onAction = onOpenPermissions,
                    )
                } else {
                    Text(
                        text = status.userHint,
                        color = colors.TextSecondary,
                        style = ObsidianTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}
