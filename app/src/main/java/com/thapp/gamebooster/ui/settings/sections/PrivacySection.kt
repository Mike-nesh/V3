package com.thapp.gamebooster.ui.settings.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.PrivacyConsentStatus
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.settings.SettingsIntent
import com.thapp.gamebooster.ui.settings.SettingsUiState

@Composable
fun PrivacySection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        SettingsAdConsentPanel(state, onIntent)
        SettingsLegalPanel(state, onIntent)
    }
}

@Composable
private fun SettingsAdConsentPanel(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val statusRes = when {
        state.canRequestAds -> R.string.settings_consent_allowed
        state.consentStatus == PrivacyConsentStatus.DECLINED -> R.string.settings_consent_declined
        else -> R.string.settings_consent_pending
    }
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianPill(
                label = stringResource(statusRes),
                tone = if (state.canRequestAds) PillTone.Emerald else PillTone.Amber,
                icon = if (state.canRequestAds) ObsidianIcon.Check else ObsidianIcon.Warning,
            )
            Text(
                text = stringResource(R.string.ui_consent_form_explanation),
                color = colors.TextSecondary,
                style = ObsidianTheme.typography.bodyMedium,
            )
            ObsidianButton(
                label = stringResource(R.string.settings_consent_manage),
                onClick = { onIntent(SettingsIntent.ManagePrivacy) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Primary,
                enabled = !state.privacyBusy,
                loading = state.privacyBusy,
            )
            if (state.canRequestAds) {
                ObsidianButton(
                    label = stringResource(R.string.settings_consent_withdraw),
                    onClick = { onIntent(SettingsIntent.RevokeConsent) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                    enabled = !state.privacyBusy,
                )
            } else if (state.consentStatus == PrivacyConsentStatus.DECLINED) {
                ObsidianButton(
                    label = stringResource(R.string.settings_consent_allow),
                    onClick = { onIntent(SettingsIntent.AllowAds) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Tonal,
                    enabled = !state.privacyBusy,
                )
            }
        }
    }
}

@Composable
private fun SettingsLegalPanel(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val uriHandler = LocalUriHandler.current
    val policyUrl = stringResource(R.string.settings_privacy_policy_url)
    val accepted = state.legalState.isCurrentVersionAccepted
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Surface) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianPill(
                label = stringResource(
                    if (accepted) R.string.legal_status_accepted_for else R.string.legal_status_pending_for,
                    state.legalState.currentVersion.versionName,
                    state.legalState.currentVersion.versionCode,
                ),
                tone = if (accepted) PillTone.Emerald else PillTone.Amber,
                icon = if (accepted) ObsidianIcon.Check else ObsidianIcon.Warning,
            )
            ObsidianButton(
                label = stringResource(R.string.legal_open_privacy_terms),
                onClick = { onIntent(SettingsIntent.OpenLegalDialog) },
                modifier = Modifier.fillMaxWidth(),
                variant = if (accepted) ButtonVariant.Tonal else ButtonVariant.Primary,
                icon = ObsidianIcon.Lock,
            )
            ObsidianButton(
                label = stringResource(R.string.settings_open_source_licenses),
                onClick = { onIntent(SettingsIntent.OpenLicensesDialog) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
                icon = ObsidianIcon.Info,
            )
            if (policyUrl.isNotBlank()) {
                ObsidianButton(
                    label = stringResource(R.string.settings_privacy_policy),
                    onClick = { runCatching { uriHandler.openUri(policyUrl) } },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                )
            }
        }
    }
}
