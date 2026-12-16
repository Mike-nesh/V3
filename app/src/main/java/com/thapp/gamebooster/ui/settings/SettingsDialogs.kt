package com.thapp.gamebooster.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSearchBar
import com.thapp.gamebooster.ui.design.components.ObsidianSheet
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.shell.LegalConsentSheet

private const val SHEET_HEIGHT_FRACTION = 0.85f

@Composable
fun SettingsDialogs(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    if (state.languagePickerOpen) {
        SettingsLanguagePickerSheet(state.languageQuery, state.activeLanguageTag, onIntent)
    }
    state.pendingLanguageTag?.let { tag ->
        SettingsLanguageConfirmDialog(AppLanguages.displayName(tag), state.languageAdLoading, onIntent)
    }
    SettingsWhitelistDialogs(state, onIntent)
    if (state.legalDialogOpen) {
        LegalConsentSheet(
            legalState = state.legalState,
            mandatoryGate = false,
            onAccept = { onIntent(SettingsIntent.AcceptLegalTerms) },
            onDecline = { onIntent(SettingsIntent.CloseLegalDialog) },
            onDismiss = { onIntent(SettingsIntent.CloseLegalDialog) },
        )
    }
    if (state.licensesDialogOpen) {
        SettingsLicensesSheet(onDismiss = { onIntent(SettingsIntent.CloseLicensesDialog) })
    }
}

@Composable
private fun SettingsLanguagePickerSheet(
    query: String,
    activeTag: String,
    onIntent: (SettingsIntent) -> Unit,
) {
    val trimmed = query.trim()
    val languages = AppLanguages.selectable.filter {
        trimmed.isEmpty() ||
            it.displayName.contains(trimmed, ignoreCase = true) ||
            it.tag.contains(trimmed, ignoreCase = true)
    }

    ObsidianSheet(
        title = stringResource(R.string.settings_language_picker_title),
        onDismiss = { onIntent(SettingsIntent.CloseLanguagePicker) },
        modifier = Modifier.fillMaxHeight(SHEET_HEIGHT_FRACTION),
        scrollable = false,
    ) {
        ObsidianSearchBar(
            query = query,
            onQueryChange = { onIntent(SettingsIntent.UpdateLanguageQuery(it)) },
            placeholder = stringResource(R.string.settings_language_search),
            onClear = { onIntent(SettingsIntent.UpdateLanguageQuery("")) },
        )
        SettingsLanguagePickerBody(
            languages = languages,
            activeTag = activeTag,
            onSelect = { onIntent(SettingsIntent.SelectLanguage(it)) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        ObsidianButton(
            label = stringResource(R.string.common_cancel),
            onClick = { onIntent(SettingsIntent.CloseLanguagePicker) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
    }
}

@Composable
private fun SettingsLanguagePickerBody(
    languages: List<AppLanguage>,
    activeTag: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (languages.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ObsidianStateView(
                kind = ObsidianStateKind.Empty,
                title = stringResource(R.string.settings_language_no_match),
                message = stringResource(R.string.settings_language_search),
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4),
    ) {
        items(languages, key = { it.tag }) { language ->
            val active = language.tag == activeTag
            ObsidianListRow(
                title = language.displayName,
                badge = if (active) {
                    {
                        ObsidianPill(
                            label = stringResource(R.string.settings_language_current),
                            tone = PillTone.Emerald,
                            icon = ObsidianIcon.Check,
                        )
                    }
                } else {
                    null
                },
                trailing = if (active) null else ObsidianTrailing.Chevron,
                onClick = { onSelect(language.tag) },
            )
        }
    }
}

@Composable
private fun SettingsLanguageConfirmDialog(
    languageName: String,
    loading: Boolean,
    onIntent: (SettingsIntent) -> Unit,
) {
    ObsidianDialog(
        title = stringResource(R.string.settings_language_change),
        message = if (loading) {
            stringResource(R.string.rewards_message_loading_ad_3)
        } else {
            stringResource(R.string.settings_language_confirm_body, languageName)
        },
        confirmLabel = stringResource(R.string.settings_language_watch_ad),
        onConfirm = { if (!loading) onIntent(SettingsIntent.ConfirmLanguageChange) },
        dismissLabel = stringResource(R.string.common_cancel),
        onDismiss = { onIntent(SettingsIntent.CancelLanguageChange) },
        icon = ObsidianIcon.Dns,
    )
}

@Composable
private fun SettingsWhitelistDialogs(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    if (state.whitelistPickerOpen) {
        SettingsWhitelistPickerSheet(state, onIntent)
    }
    if (state.whitelistClearConfirmOpen) {
        ObsidianDialog(
            title = stringResource(R.string.settings_whitelist_clear_title),
            message = stringResource(R.string.settings_whitelist_clear_body),
            confirmLabel = stringResource(R.string.settings_whitelist_clear_confirm),
            onConfirm = { onIntent(SettingsIntent.ConfirmClearWhitelist) },
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { onIntent(SettingsIntent.DismissClearWhitelist) },
            destructive = true,
            icon = ObsidianIcon.Delete,
        )
    }
}

@Composable
private fun SettingsWhitelistPickerSheet(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val query = state.whitelistQuery.trim()
    val apps = state.whitelistCandidates.filter {
        query.isEmpty() ||
            it.label.contains(query, ignoreCase = true) ||
            it.packageName.contains(query, ignoreCase = true)
    }

    ObsidianSheet(
        title = stringResource(R.string.settings_whitelist_picker_title),
        onDismiss = { onIntent(SettingsIntent.CloseWhitelistPicker) },
        modifier = Modifier.fillMaxHeight(SHEET_HEIGHT_FRACTION),
        scrollable = false,
    ) {
        ObsidianSearchBar(
            query = state.whitelistQuery,
            onQueryChange = { if (!state.whitelistBusy) onIntent(SettingsIntent.UpdateWhitelistQuery(it)) },
            placeholder = stringResource(R.string.settings_whitelist_search),
            onClear = { if (!state.whitelistBusy) onIntent(SettingsIntent.UpdateWhitelistQuery("")) },
        )
        SettingsWhitelistPickerBody(
            loading = state.whitelistCandidatesLoading,
            apps = apps,
            busy = state.whitelistBusy,
            onAdd = { onIntent(SettingsIntent.AddWhitelistApp(it)) },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        ObsidianButton(
            label = stringResource(R.string.common_done),
            onClick = { onIntent(SettingsIntent.CloseWhitelistPicker) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
    }
}

@Composable
private fun SettingsWhitelistPickerBody(
    loading: Boolean,
    apps: List<WhitelistApp>,
    busy: Boolean,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        loading -> Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ObsidianStateView(
                kind = ObsidianStateKind.Loading,
                title = stringResource(R.string.settings_whitelist_loading),
                message = stringResource(R.string.settings_whitelist_picker_title),
            )
        }
        apps.isEmpty() -> Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ObsidianStateView(
                kind = ObsidianStateKind.Empty,
                title = stringResource(R.string.settings_whitelist_no_match),
                message = stringResource(R.string.settings_whitelist_search),
            )
        }
        else -> LazyColumn(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4),
        ) {
            items(apps, key = { it.packageName }) { app ->
                ObsidianListRow(
                    title = app.label,
                    subtitle = app.packageName,
                    leadingIcon = ObsidianIcon.Add,
                    enabled = !busy,
                    onClick = { onAdd(app.packageName) },
                )
            }
        }
    }
}
