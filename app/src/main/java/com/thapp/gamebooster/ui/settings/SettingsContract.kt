package com.thapp.gamebooster.ui.settings

import androidx.annotation.StringRes
import com.thapp.gamebooster.BuildConfig
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.PrivacyConsentStatus
import com.thapp.gamebooster.core.legal.AppVersionStamp
import com.thapp.gamebooster.core.legal.LegalPolicyState
import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.engines.dnd.DndGamingProfile
import com.thapp.gamebooster.engines.dnd.DndState
import com.thapp.gamebooster.infrastructure.persistence.normal.AppearancePrefsState
import com.thapp.gamebooster.ui.design.components.ObsidianIcon

enum class SettingsCategory(
    @param:StringRes val titleRes: Int,
    val icon: ObsidianIcon,
) {
    GENERAL(R.string.settings_cat_general, ObsidianIcon.Settings),
    GAME_SESSION(R.string.settings_cat_game_session, ObsidianIcon.Boost),
    PRIVACY_LEGAL(R.string.settings_cat_privacy_legal, ObsidianIcon.Lock),
    ABOUT(R.string.settings_cat_about, ObsidianIcon.Info),
}

data class WhitelistApp(val packageName: String, val label: String)

sealed interface SettingsMessage {
    data class Res(@param:StringRes val id: Int) : SettingsMessage
    data class Text(val value: String) : SettingsMessage
}

data class SettingsUiState(
    val selectedCategory: SettingsCategory = SettingsCategory.GENERAL,
    val message: SettingsMessage? = null,
    val activeLanguageTag: String = AppLanguages.FALLBACK_TAG,
    val fontScalePercent: Int = AppearancePrefsState.DEFAULT_FONT_SCALE_PERCENT,
    val reduceAnimations: Boolean = false,
    val languagePickerOpen: Boolean = false,
    val languageQuery: String = "",
    val pendingLanguageTag: String? = null,
    val languageAdLoading: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val breakReminderIntervalInput: String = "",
    val breakReminderConfiguredMinutes: Int = 0,
    val breakReminderSaving: Boolean = false,
    val breakReminderDeliveryStatus: String = "",
    val dndProfile: DndGamingProfile = DndGamingProfile.COMPETITIVE_PRIORITY,
    val dndState: DndState? = null,
    val protectedAppCount: Int = 0,
    val whitelistApps: List<WhitelistApp> = emptyList(),
    val whitelistCandidates: List<WhitelistApp> = emptyList(),
    val whitelistCandidatesLoading: Boolean = false,
    val whitelistPickerOpen: Boolean = false,
    val whitelistQuery: String = "",
    val whitelistClearConfirmOpen: Boolean = false,
    val whitelistBusy: Boolean = false,
    val consentStatus: PrivacyConsentStatus = PrivacyConsentStatus.UNKNOWN,
    val canRequestAds: Boolean = false,
    val privacyBusy: Boolean = false,
    val legalState: LegalPolicyState = LegalPolicyState(
        currentVersion = AppVersionStamp(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE.toLong(),
        ),
    ),
    val legalDialogOpen: Boolean = false,
    val licensesDialogOpen: Boolean = false,
) : UiState {
    val isBreakReminderInputValid: Boolean
        get() = breakReminderIntervalInput.toIntOrNull()?.let { it in REMINDER_RANGE } == true

    companion object {
        val REMINDER_RANGE = 1..240
        const val REMINDER_DEFAULT_MINUTES = 45
    }
}

sealed interface SettingsIntent : UiIntent {
    data object Refresh : SettingsIntent
    data object DismissMessage : SettingsIntent
    data class SelectCategory(val category: SettingsCategory) : SettingsIntent
    data object OpenLanguagePicker : SettingsIntent
    data object CloseLanguagePicker : SettingsIntent
    data class UpdateLanguageQuery(val value: String) : SettingsIntent
    data class SelectLanguage(val tag: String) : SettingsIntent
    data object CancelLanguageChange : SettingsIntent
    data object ConfirmLanguageChange : SettingsIntent
    data class SelectFontScale(val percent: Int) : SettingsIntent
    data class ToggleReduceAnimations(val enabled: Boolean) : SettingsIntent
    data object OpenNotificationSettings : SettingsIntent
    data class UpdateBreakReminderInterval(val value: String) : SettingsIntent
    data object ApplyBreakReminder : SettingsIntent
    data object DisableBreakReminder : SettingsIntent
    data class SelectDndProfile(val profile: DndGamingProfile) : SettingsIntent
    data object OpenWhitelistPicker : SettingsIntent
    data object CloseWhitelistPicker : SettingsIntent
    data class UpdateWhitelistQuery(val value: String) : SettingsIntent
    data class AddWhitelistApp(val packageName: String) : SettingsIntent
    data class RemoveWhitelistApp(val packageName: String) : SettingsIntent
    data object AskClearWhitelist : SettingsIntent
    data object DismissClearWhitelist : SettingsIntent
    data object ConfirmClearWhitelist : SettingsIntent
    data object ManagePrivacy : SettingsIntent
    data object AllowAds : SettingsIntent
    data object RevokeConsent : SettingsIntent
    data object OpenLegalDialog : SettingsIntent
    data object CloseLegalDialog : SettingsIntent
    data object AcceptLegalTerms : SettingsIntent
    data object OpenLicensesDialog : SettingsIntent
    data object CloseLicensesDialog : SettingsIntent
}

sealed interface SettingsEffect : UiEffect {
    data object OpenNotificationSettings : SettingsEffect
}
