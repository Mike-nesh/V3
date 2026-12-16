package com.thapp.gamebooster.ui.settings

import com.thapp.gamebooster.R
import kotlinx.coroutines.CancellationException

internal fun SettingsViewModel.updateConsent(showForm: Boolean = true, change: suspend () -> Unit) {
    if (currentState.privacyBusy) return
    setState { copy(privacyBusy = true) }
    launchSettingsTask {
        try {
            change()
            if (showForm) adsManager.showPrivacyOptions()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            showMessage(R.string.settings_privacy_failed)
        } finally {
            setState {
                copy(
                    privacyBusy = false,
                    consentStatus = consentManager.consentStatus.value,
                    canRequestAds = consentManager.canRequestAds,
                )
            }
        }
    }
}
