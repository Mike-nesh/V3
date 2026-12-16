package com.thapp.gamebooster.ui.games

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianSearchBar
import com.thapp.gamebooster.ui.design.components.ObsidianSheet
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.games.GamesContract.Intent

@Composable
internal fun AddGameSheet(state: GamesContract.State, onIntent: (Intent) -> Unit) {
    ObsidianSheet(
        title = stringResource(R.string.ui_add_game),
        onDismiss = { onIntent(Intent.DismissAddSheet) },
        scrollable = false,
    ) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            item(key = "search") {
                ObsidianSearchBar(
                    query = state.addQuery,
                    onQueryChange = { onIntent(Intent.UpdateAddQuery(it)) },
                    placeholder = stringResource(R.string.settings_whitelist_search),
                    onClear = { onIntent(Intent.UpdateAddQuery("")) },
                )
            }
            item(key = "package") {
                Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
                    ObsidianTextField(
                        value = state.packageInput,
                        onValueChange = { onIntent(Intent.UpdatePackageInput(it)) },
                        label = stringResource(R.string.ui_package_name),
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = stringResource(R.string.ui_example_game_package),
                    )
                    ObsidianButton(
                        label = stringResource(R.string.ui_add_package),
                        onClick = { onIntent(Intent.AddApp(state.packageInput)) },
                        modifier = Modifier.fillMaxWidth(),
                        variant = ButtonVariant.Tonal,
                        enabled = state.packageInput.contains('.'),
                    )
                }
            }
            if (state.addCandidates.isEmpty()) {
                item(key = "empty") {
                    ObsidianStateView(
                        kind = if (state.isLoading) ObsidianStateKind.Loading else ObsidianStateKind.Empty,
                        title = stringResource(R.string.screen_no_matches),
                        message = stringResource(
                            R.string.ui_action_no_apps_found_change_the_search_or_enter_a_24aa6c,
                        ),
                    )
                }
            }
            items(state.addCandidates, key = { it.packageName }) { app ->
                ObsidianListRow(
                    title = app.label,
                    subtitle = app.packageName,
                    trailing = ObsidianTrailing.Value(stringResource(R.string.ui_add_to_collection)),
                    onClick = { onIntent(Intent.AddApp(app.packageName)) },
                )
            }
        }
    }
}
