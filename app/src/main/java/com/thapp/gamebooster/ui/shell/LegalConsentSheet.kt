package com.thapp.gamebooster.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.legal.LegalPolicyState
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSheet
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

/**
 * Privacidad y Terminos. Con [mandatoryGate] es la compuerta del primer arranque (y de cada
 * version nueva): cerrarla equivale a rechazar. Sin ella es la consulta desde Ajustes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LegalConsentSheet(
    legalState: LegalPolicyState,
    mandatoryGate: Boolean,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val versionName = legalState.currentVersion.versionName
    val versionCode = legalState.currentVersion.versionCode
    var showTerms by rememberSaveable { mutableStateOf(false) }
    var checked by rememberSaveable(versionCode, versionName) {
        mutableStateOf(legalState.isCurrentVersionAccepted)
    }

    ObsidianSheet(
        title = stringResource(R.string.legal_open_privacy_terms),
        onDismiss = if (mandatoryGate) onDecline else onDismiss,
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
            verticalArrangement = Arrangement.spacedBy(dimens.Space8),
        ) {
            ObsidianPill(stringResource(R.string.legal_version_badge, versionName, versionCode), tone = PillTone.Sky)
            ObsidianPill(stringResource(R.string.legal_zero_data_badge), tone = PillTone.Emerald)
        }
        if (legalState.needsUpdateReconfirmation && !legalState.isCurrentVersionAccepted) {
            ObsidianPanel(tone = PanelTone.Caution) {
                Text(
                    stringResource(R.string.legal_update_notice, versionName, versionCode),
                    style = ObsidianTheme.typography.bodyMedium,
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            ObsidianFilterChip(stringResource(R.string.legal_tab_privacy), !showTerms, { showTerms = false })
            ObsidianFilterChip(stringResource(R.string.legal_tab_terms), showTerms, { showTerms = true })
        }
        if (showTerms) TermsClauses(versionName, versionCode) else PrivacyClauses(versionName, versionCode)

        if (mandatoryGate || !legalState.isCurrentVersionAccepted) {
            ObsidianListRow(
                title = stringResource(R.string.legal_accept_checkbox, versionName, versionCode),
                trailing = ObsidianTrailing.Switch(checked) { checked = it },
                titleMaxLines = Int.MAX_VALUE,
            )
            ObsidianButton(
                label = stringResource(R.string.legal_accept_continue),
                onClick = onAccept,
                modifier = Modifier.fillMaxWidth(),
                enabled = checked,
            )
            ObsidianButton(
                label = stringResource(
                    if (mandatoryGate) R.string.legal_decline_exit else R.string.settings_close,
                ),
                onClick = if (mandatoryGate) onDecline else onDismiss,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
            )
        } else {
            ObsidianPill(
                stringResource(R.string.legal_status_accepted_for, versionName, versionCode),
                tone = PillTone.Emerald,
            )
            ObsidianButton(
                label = stringResource(R.string.settings_close),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
            )
        }
    }
}

@Composable
private fun PrivacyClauses(versionName: String, versionCode: Long) {
    LegalClause(
        stringResource(R.string.legal_privacy_section_1_title),
        stringResource(R.string.legal_privacy_section_1_body),
    )
    LegalClause(
        stringResource(R.string.legal_privacy_section_2_title),
        stringResource(R.string.legal_privacy_section_2_body),
    )
    LegalClause(
        stringResource(R.string.legal_privacy_section_3_title),
        stringResource(R.string.legal_privacy_section_3_body),
    )
    LegalClause(
        stringResource(R.string.legal_privacy_section_4_title),
        stringResource(R.string.legal_privacy_section_4_body, versionName, versionCode),
    )
}

@Composable
private fun TermsClauses(versionName: String, versionCode: Long) {
    LegalClause(
        stringResource(R.string.legal_terms_section_1_title),
        stringResource(R.string.legal_terms_section_1_body),
    )
    LegalClause(
        stringResource(R.string.legal_terms_section_2_title),
        stringResource(R.string.legal_terms_section_2_body),
    )
    LegalClause(
        stringResource(R.string.legal_terms_section_3_title),
        stringResource(R.string.legal_terms_section_3_body, versionName, versionCode),
    )
}

@Composable
private fun LegalClause(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        Text(
            text = title,
            style = ObsidianTheme.typography.titleSmall,
            color = ObsidianTheme.colors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(body, style = ObsidianTheme.typography.bodySmall, color = ObsidianTheme.colors.TextSecondary)
    }
}
