package com.thapp.gamebooster.ui.settings

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.AdsManager
import com.thapp.gamebooster.ads.ConsentManager
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.engines.dnd.DndEngine
import com.thapp.gamebooster.engines.whitelist.NeverOptimizeList
import com.thapp.gamebooster.infrastructure.persistence.normal.AppearancePreferences
import com.thapp.gamebooster.infrastructure.persistence.normal.NormalPreferencesStore
import com.thapp.gamebooster.legal.LegalConsentRepository
import com.thapp.gamebooster.session.reminders.BreakReminderEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
@Suppress("LongParameterList")
class SettingsViewModel @Inject constructor(
    internal val adsManager: AdsManager,
    internal val consentManager: ConsentManager,
    internal val neverOptimizeList: NeverOptimizeList,
    internal val breakReminderEngine: BreakReminderEngine,
    internal val preferences: NormalPreferencesStore,
    internal val legalConsent: LegalConsentRepository,
    internal val appearancePreferences: AppearancePreferences,
    internal val dispatcherProvider: DispatcherProvider,
    internal val dndEngine: DndEngine,
    @ApplicationContext internal val context: Context,
) : MviViewModel<SettingsUiState, SettingsIntent, SettingsEffect>(
    SettingsUiState(
        activeLanguageTag = AppLanguages.activeTag(context),
        fontScalePercent = appearancePreferences.state.value.fontScalePercent,
        reduceAnimations = appearancePreferences.state.value.reduceAnimations,
        breakReminderIntervalInput = SettingsUiState.REMINDER_DEFAULT_MINUTES.toString(),
        dndProfile = preferences.dndProfile(),
        legalState = legalConsent.state.value,
    ),
) {
    init {
        viewModelScope.launch {
            consentManager.consentStatus.collect { status ->
                setState { copy(consentStatus = status, canRequestAds = consentManager.canRequestAds) }
            }
        }
        viewModelScope.launch {
            legalConsent.state.collect { legal -> setState { copy(legalState = legal) } }
        }
        viewModelScope.launch {
            appearancePreferences.state.collect { prefs ->
                setState {
                    copy(
                        fontScalePercent = prefs.fontScalePercent,
                        reduceAnimations = prefs.reduceAnimations,
                    )
                }
            }
        }
        refresh()
    }

    override fun onIntent(intent: SettingsIntent) {
        when (intent) {
            SettingsIntent.Refresh -> refresh()
            SettingsIntent.DismissMessage -> setState { copy(message = null) }
            is SettingsIntent.SelectCategory -> setState { copy(selectedCategory = intent.category) }
            SettingsIntent.OpenLanguagePicker -> setState { copy(languagePickerOpen = true, languageQuery = "") }
            SettingsIntent.CloseLanguagePicker -> setState { copy(languagePickerOpen = false, languageQuery = "") }
            is SettingsIntent.UpdateLanguageQuery -> setState { copy(languageQuery = intent.value) }
            is SettingsIntent.SelectLanguage -> selectLanguage(intent.tag)
            SettingsIntent.CancelLanguageChange -> cancelLanguageChange()
            SettingsIntent.ConfirmLanguageChange -> confirmLanguageChange()
            is SettingsIntent.SelectFontScale -> appearancePreferences.setFontScalePercent(intent.percent)
            is SettingsIntent.ToggleReduceAnimations -> appearancePreferences.setReduceAnimations(intent.enabled)
            SettingsIntent.OpenNotificationSettings -> emitEffect(SettingsEffect.OpenNotificationSettings)
            is SettingsIntent.UpdateBreakReminderInterval -> updateBreakReminderInterval(intent.value)
            SettingsIntent.ApplyBreakReminder -> applyBreakReminder()
            SettingsIntent.DisableBreakReminder -> configureBreakReminder(0)
            is SettingsIntent.SelectDndProfile -> {
                preferences.saveDndProfile(intent.profile)
                setState { copy(dndProfile = preferences.dndProfile()) }
            }
            SettingsIntent.OpenWhitelistPicker -> openWhitelistPicker()
            SettingsIntent.CloseWhitelistPicker -> setState { copy(whitelistPickerOpen = false, whitelistQuery = "") }
            is SettingsIntent.UpdateWhitelistQuery -> setState { copy(whitelistQuery = intent.value) }
            is SettingsIntent.AddWhitelistApp -> changeWhitelist(null) {
                neverOptimizeList.updateAndVerify(intent.packageName, true)
            }
            is SettingsIntent.RemoveWhitelistApp -> changeWhitelist(null) {
                neverOptimizeList.updateAndVerify(intent.packageName, false)
            }
            SettingsIntent.AskClearWhitelist -> setState { copy(whitelistClearConfirmOpen = true) }
            SettingsIntent.DismissClearWhitelist -> setState { copy(whitelistClearConfirmOpen = false) }
            SettingsIntent.ConfirmClearWhitelist -> {
                setState { copy(whitelistClearConfirmOpen = false) }
                changeWhitelist(R.string.settings_whitelist_cleared) { neverOptimizeList.clearUserWhitelist() }
            }
            SettingsIntent.ManagePrivacy -> updateConsent { }
            SettingsIntent.AllowAds -> updateConsent { consentManager.grantConsent() }
            SettingsIntent.RevokeConsent -> updateConsent(showForm = false) { consentManager.revokeConsent() }
            SettingsIntent.OpenLegalDialog -> setState { copy(legalDialogOpen = true) }
            SettingsIntent.CloseLegalDialog -> setState { copy(legalDialogOpen = false) }
            SettingsIntent.AcceptLegalTerms -> {
                val updated = legalConsent.acceptCurrentVersion()
                setState { copy(legalState = updated, legalDialogOpen = false) }
            }
            SettingsIntent.OpenLicensesDialog -> setState { copy(licensesDialogOpen = true) }
            SettingsIntent.CloseLicensesDialog -> setState { copy(licensesDialogOpen = false) }
        }
    }

    internal fun launchSettingsTask(block: suspend CoroutineScope.() -> Unit) {
        viewModelScope.launch(block = block)
    }

    internal fun showMessage(id: Int) = setState { copy(message = SettingsMessage.Res(id)) }

    internal fun refresh() {
        refreshReminder()
        setState { copy(dndProfile = preferences.dndProfile(), dndState = dndEngine.readState()) }
        viewModelScope.launch(dispatcherProvider.io) {
            try {
                reloadWhitelist()
                val notificationsEnabled = areNotificationsEnabled()
                setState {
                    copy(
                        notificationsEnabled = notificationsEnabled,
                        canRequestAds = consentManager.canRequestAds,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                showMessage(R.string.settings_whitelist_save_failed)
            }
        }
    }

    internal fun areNotificationsEnabled(): Boolean = runCatching {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }.getOrDefault(false)

    internal suspend fun <T> onIo(block: suspend () -> T): T = withContext(dispatcherProvider.io) { block() }
}
