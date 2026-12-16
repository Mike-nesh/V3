package com.thapp.gamebooster.ui.games

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianSearchBar
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.games.GamesContract.Intent
import com.thapp.gamebooster.ui.navigation.AppRoute

@Suppress("LongParameterList")
@Composable
fun GamesScreen(
    state: GamesContract.State,
    onIntent: (Intent) -> Unit,
    onOpenProfiles: (() -> Unit)?,
    loadIcon: suspend (String) -> ImageBitmap?,
    onNavigate: (AppRoute) -> Unit,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    ObsidianScreenFeed(modifier = modifier, columns = columns) {
        toolbar(state, onIntent, onOpenProfiles)
        notices(state, onIntent, onNavigate)
        emptyStates(state, onIntent)
        if (!state.isLoading) {
            items(state.displayedGames, key = { it.packageName }) { game ->
                GameItemPanel(game, state, onIntent, loadIcon)
            }
        }
        state.profileScope?.let { scope ->
            fullSpanItem(key = "scope") {
                Text(
                    text = scope.limitation,
                    style = ObsidianTheme.typography.bodySmall,
                    color = ObsidianTheme.colors.TextMuted,
                )
            }
        }
    }
}

private fun LazyGridScope.toolbar(
    state: GamesContract.State,
    onIntent: (Intent) -> Unit,
    onOpenProfiles: (() -> Unit)?,
) {
    fullSpanItem(key = "search") {
        ObsidianSearchBar(
            query = state.searchQuery,
            onQueryChange = { onIntent(Intent.UpdateSearchQuery(it)) },
            placeholder = stringResource(R.string.lib_search),
            onClear = { onIntent(Intent.UpdateSearchQuery("")) },
        )
    }
    fullSpanItem(key = "filters") {
        ChipRow {
            GameLibraryFilter.entries.forEach { filter ->
                ObsidianFilterChip(
                    label = stringResource(
                        when (filter) {
                            GameLibraryFilter.ALL -> R.string.lib_filter_all
                            GameLibraryFilter.WITH_PROFILE -> R.string.lib_filter_profile
                            GameLibraryFilter.PROTECTED -> R.string.lib_filter_protected
                        },
                    ),
                    selected = state.filter == filter,
                    onClick = { onIntent(Intent.SetFilter(filter)) },
                )
            }
        }
    }
    fullSpanItem(key = "sort") {
        ChipRow {
            GameLibrarySort.entries.forEach { sort ->
                ObsidianFilterChip(
                    label = stringResource(
                        if (sort == GameLibrarySort.RECENT) R.string.lib_sort_recent else R.string.lib_sort_name,
                    ),
                    selected = state.sort == sort,
                    onClick = { onIntent(Intent.SetSort(sort)) },
                )
            }
        }
    }
    fullSpanItem(key = "actions") {
        ChipRow {
            ObsidianButton(
                label = stringResource(R.string.ui_add_game),
                onClick = { onIntent(Intent.OpenAddSheet) },
                icon = ObsidianIcon.Add,
            )
            ObsidianButton(
                label = stringResource(R.string.ui_refresh_library),
                onClick = { onIntent(Intent.Refresh) },
                variant = ButtonVariant.Tonal,
                icon = ObsidianIcon.Refresh,
                enabled = !state.isLoading,
            )
            if (onOpenProfiles != null) {
                ObsidianButton(
                    label = stringResource(R.string.ui_action_profile_manager_4a107c),
                    onClick = onOpenProfiles,
                    variant = ButtonVariant.Ghost,
                )
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
    ) { content() }
}

private fun LazyGridScope.notices(
    state: GamesContract.State,
    onIntent: (Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    state.activeSessionPackage?.let { active ->
        fullSpanItem(key = "session") {
            val label = state.allApps.firstOrNull { it.packageName == active }?.label ?: active
            ObsidianBanner(
                message = stringResource(R.string.lib_session_active, label),
                tone = BannerTone.Success,
                actionLabel = stringResource(R.string.lib_end_session),
                onAction = { onIntent(Intent.StopActiveSession) },
            )
        }
    }
    if (!state.hasUsagePermission) {
        fullSpanItem(key = "usage") {
            ObsidianBanner(
                message = stringResource(
                    R.string.library_message_grant_usage_access_in_permissions_to_start_a_recoverabl_3,
                ),
                tone = BannerTone.Caution,
                actionLabel = stringResource(R.string.shell_title_permissions),
                onAction = { onNavigate(AppRoute.Permissions) },
            )
        }
    }
}

private fun LazyGridScope.emptyStates(state: GamesContract.State, onIntent: (Intent) -> Unit) {
    val filtering = state.searchQuery.isNotBlank() || state.filter != GameLibraryFilter.ALL
    when {
        state.isLoading -> fullSpanItem(key = "loading") {
            ObsidianStateView(
                kind = ObsidianStateKind.Loading,
                title = stringResource(R.string.library_message_scanning_game_library_8),
                message = stringResource(R.string.lib_loading_hint),
            )
        }
        state.displayedGames.isNotEmpty() -> Unit
        filtering -> fullSpanItem(key = "no_results") {
            ObsidianStateView(
                kind = ObsidianStateKind.Empty,
                title = stringResource(R.string.screen_no_matches),
                message = stringResource(R.string.screen_search_hint),
            )
        }
        else -> fullSpanItem(key = "empty") {
            ObsidianStateView(
                kind = ObsidianStateKind.Empty,
                title = stringResource(R.string.lib_empty_title),
                message = stringResource(R.string.screen_collection_hint),
                primaryActionLabel = stringResource(R.string.ui_add_game),
                onPrimaryAction = { onIntent(Intent.OpenAddSheet) },
            )
        }
    }
}
