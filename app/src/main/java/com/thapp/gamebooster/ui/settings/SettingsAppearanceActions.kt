package com.thapp.gamebooster.ui.settings

import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.LanguageAdResult
import kotlinx.coroutines.CancellationException

internal fun SettingsViewModel.selectLanguage(tag: String) {
    if (tag == currentState.activeLanguageTag) {
        setState { copy(languagePickerOpen = false, languageQuery = "") }
        return
    }
    if (AppLanguages.selectable.none { it.tag == tag }) return
    // Every language change (including returning to a previous language) requires 1 separate rewarded ad.
    setState {
        copy(
            languagePickerOpen = false,
            languageQuery = "",
            pendingLanguageTag = tag,
        )
    }
}

internal fun SettingsViewModel.cancelLanguageChange() {
    if (!currentState.languageAdLoading) setState { copy(pendingLanguageTag = null) }
}

internal fun SettingsViewModel.confirmLanguageChange() {
    val tag = currentState.pendingLanguageTag ?: return
    if (currentState.languageAdLoading) return
    setState { copy(languageAdLoading = true) }
    launchSettingsTask {
        try {
            when (adsManager.watchAdForLanguageChange()) {
                LanguageAdResult.Rewarded -> applyLanguageDirect(tag)
                LanguageAdResult.NoAdsOrConnection -> showMessage(R.string.settings_language_ad_unavailable)
                LanguageAdResult.ConsentMissing -> showMessage(R.string.settings_language_ad_consent)
                LanguageAdResult.Failed -> showMessage(R.string.settings_language_ad_failed)
                LanguageAdResult.ClosedWithoutReward -> showMessage(R.string.settings_language_ad_closed)
                LanguageAdResult.BlockedByGameSession -> showMessage(R.string.settings_language_ad_game)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            showMessage(R.string.settings_language_ad_failed)
        } finally {
            setState { copy(languageAdLoading = false, pendingLanguageTag = null) }
        }
    }
}

private fun SettingsViewModel.applyLanguageDirect(tag: String) {
    setState {
        copy(
            activeLanguageTag = tag,
            pendingLanguageTag = null,
            languageAdLoading = false,
            message = SettingsMessage.Res(R.string.settings_language_changed),
        )
    }
    AppLanguages.applyAppLanguage(tag)
}
