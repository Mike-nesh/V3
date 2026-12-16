package com.thapp.gamebooster.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
@Suppress("LongParameterList")
fun BreakReminderSettingsCard(
    intervalInput: String,
    configuredMinutes: Int,
    notificationsEnabled: Boolean,
    saving: Boolean,
    deliveryStatus: String,
    validInput: Boolean,
    onInputChange: (String) -> Unit,
    onApply: () -> Unit,
    onDisable: () -> Unit,
    onOpenNotifications: () -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val isConfigured = configuredMinutes in SettingsUiState.REMINDER_RANGE
    val statusLabel = if (isConfigured) {
        pluralStringResource(R.plurals.ui_reminder_interval, configuredMinutes, configuredMinutes)
    } else {
        stringResource(R.string.ui_reminders_off)
    }

    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Elevated) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Text(
                text = stringResource(R.string.ui_take_break),
                style = ObsidianTheme.typography.titleLarge,
                color = ObsidianTheme.colors.TextPrimary,
            )
            ObsidianPill(
                label = statusLabel,
                tone = if (isConfigured) PillTone.Emerald else PillTone.Neutral,
                icon = if (isConfigured) ObsidianIcon.Check else ObsidianIcon.Info,
            )
            SettingsBreakReminderControls(
                intervalInput = intervalInput,
                saving = saving,
                validInput = validInput,
                onInputChange = onInputChange,
                onApply = onApply,
                onDisable = onDisable,
            )
            SettingsBreakReminderFooter(
                deliveryStatus = deliveryStatus,
                notificationsEnabled = notificationsEnabled,
                saving = saving,
                onOpenNotifications = onOpenNotifications,
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun SettingsBreakReminderControls(
    intervalInput: String,
    saving: Boolean,
    validInput: Boolean,
    onInputChange: (String) -> Unit,
    onApply: () -> Unit,
    onDisable: () -> Unit,
) {
    ObsidianTextField(
        value = intervalInput,
        onValueChange = { raw -> onInputChange(raw.filter(Char::isDigit)) },
        label = stringResource(R.string.ui_break_minutes),
        supportingText = if (!validInput) {
            stringResource(R.string.message_choose_between_1_and_240_minutes_21)
        } else {
            null
        },
        isError = !validInput,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        enabled = !saving,
    )
    ObsidianButton(
        label = if (saving) {
            stringResource(R.string.ui_saving_reminder)
        } else {
            stringResource(R.string.ui_save_reminder)
        },
        onClick = onApply,
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Primary,
        enabled = !saving && validInput,
        loading = saving,
    )
    ObsidianButton(
        label = stringResource(R.string.ui_action_disable_reminder_37280d),
        onClick = onDisable,
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Outline,
        enabled = !saving,
    )
}

@Composable
private fun SettingsBreakReminderFooter(
    deliveryStatus: String,
    notificationsEnabled: Boolean,
    saving: Boolean,
    onOpenNotifications: () -> Unit,
) {
    val colors = ObsidianTheme.colors
    if (deliveryStatus.isNotBlank()) {
        Text(
            text = deliveryStatus,
            style = ObsidianTheme.typography.bodySmall,
            color = colors.TextSecondary,
        )
    }
    if (!notificationsEnabled) {
        ObsidianBanner(
            message = stringResource(R.string.ui_action_enable_notifications_to_receive_reminders_57badf),
            tone = BannerTone.Caution,
        )
    }
    Text(
        text = stringResource(R.string.ui_break_policy),
        style = ObsidianTheme.typography.bodySmall,
        color = colors.TextSecondary,
    )
    ObsidianButton(
        label = stringResource(R.string.ui_action_notification_settings_2d1eda),
        onClick = onOpenNotifications,
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Tonal,
        icon = ObsidianIcon.Settings,
        enabled = !saving,
    )
}
