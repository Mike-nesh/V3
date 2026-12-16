package com.thapp.gamebooster.ui.settings

import com.thapp.gamebooster.R
import kotlinx.coroutines.CancellationException

private const val REMINDER_INPUT_DIGITS = 3
private const val REMINDER_KEY_INTERVAL = "break_reminder_interval_min"
private const val REMINDER_KEY_ENABLED = "break_reminder_enabled_v1"

internal fun SettingsViewModel.updateBreakReminderInterval(value: String) {
    setState { copy(breakReminderIntervalInput = value.filter { it in '0'..'9' }.take(REMINDER_INPUT_DIGITS)) }
}

internal fun SettingsViewModel.refreshReminder() {
    val saved = configuredReminderMinutes()
    setState {
        copy(
            breakReminderConfiguredMinutes = saved,
            breakReminderIntervalInput = if (saved > 0) saved.toString()
            else SettingsUiState.REMINDER_DEFAULT_MINUTES.toString(),
            breakReminderDeliveryStatus = breakReminderEngine.lastDeliveryStatus,
        )
    }
}

private fun SettingsViewModel.configuredReminderMinutes(): Int {
    val enabled = preferences.getBoolean(REMINDER_KEY_ENABLED, false)
    val stored = preferences.getInt(REMINDER_KEY_INTERVAL, 0)
    return if (enabled && stored in SettingsUiState.REMINDER_RANGE) stored else 0
}

internal fun SettingsViewModel.applyBreakReminder() {
    val minutes = currentState.breakReminderIntervalInput.toIntOrNull()
    if (minutes != null && minutes in SettingsUiState.REMINDER_RANGE) configureBreakReminder(minutes)
    else showMessage(R.string.message_choose_between_1_and_240_minutes_21)
}

internal fun SettingsViewModel.configureBreakReminder(minutes: Int) {
    if (currentState.breakReminderSaving) return
    setState { copy(breakReminderSaving = true) }
    launchSettingsTask {
        try {
            val result = onIo { breakReminderEngine.configureBreakInterval(minutes) }
            setState {
                copy(
                    breakReminderConfiguredMinutes = configuredReminderMinutes(),
                    breakReminderDeliveryStatus = breakReminderEngine.lastDeliveryStatus,
                    notificationsEnabled = areNotificationsEnabled(),
                    message = SettingsMessage.Text(result.details),
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            showMessage(R.string.message_could_not_finish_configuring_the_reminder_check_its_sta_28)
        } finally {
            setState { copy(breakReminderSaving = false) }
        }
    }
}
