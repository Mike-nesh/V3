package com.thapp.gamebooster.ui.catalog

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.presentation.catalog.catalogText
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.ui.catalog.row.FunctionRow
import com.thapp.gamebooster.ui.catalog.row.FunctionRowCallbacks
import com.thapp.gamebooster.ui.catalog.row.FunctionRowEnvironment
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SEARCH_DEBOUNCE_MS = 200L

@Composable
fun CatalogScreen(
    state: CatalogActionsContract.State,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf(ActionLevelFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf(query) }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val localeTag = configuration.locales.let { if (it.size() > 0) it[0].toLanguageTag() else "" }
    val catalog by produceState(ActionCatalog.peekCached(localeTag).orEmpty(), localeTag) {
        if (value.isEmpty()) {
            value = withContext(Dispatchers.Default) {
                ActionCatalog.cachedForLocale(localeTag, context::catalogText)
            }
        }
    }
    LaunchedEffect(query) {
        delay(SEARCH_DEBOUNCE_MS)
        searchQuery = query
    }
    val hasGame = state.packageName != DEFAULT_PROFILE_PACKAGE_NAME
    val actions = rememberCatalogActions(catalog, filter, searchQuery, state.activatedNumbers)
    ObsidianScreenFeed(columns = 1) {
        fullSpanItem("catalog_session") { CatalogSession(state, onIntent, onNavigate) }
        fullSpanItem("catalog_filters") {
            CatalogFilters(query, { query = it }, filter, { filter = it })
        }
        if (actions.isEmpty()) {
            fullSpanItem("catalog_empty") {
                CatalogEmptyState(
                    loading = catalog.isEmpty(),
                    hasFilters = query.isNotEmpty() || filter != ActionLevelFilter.ALL,
                    onClearFilters = {
                        query = ""
                        filter = ActionLevelFilter.ALL
                    },
                )
            }
        }
        items(actions, key = { "action_${it.number}" }, contentType = { "catalog_action" }) { item ->
            CatalogActionItemRow(item, state, hasGame, onIntent, onNavigate)
        }
    }
}

@Composable
private fun rememberCatalogActions(
    catalog: List<CatalogActionItem>,
    filter: ActionLevelFilter,
    searchQuery: String,
    activatedNumbers: Set<Int>,
): List<CatalogActionItem> = remember(catalog, filter, searchQuery, activatedNumbers) {
    val visible = catalog.filter {
        it.isSupportedOnDevice &&
            it.number !in monitoringOperations &&
            it.number != OperationId.GLOBAL_RESTORE.legacyNumber
    }
    ActionCatalog.filterActions(
        levelFilter = filter,
        query = searchQuery,
        actions = visible,
        activatedNumbers = if (filter == ActionLevelFilter.ACTIVATED) activatedNumbers else emptySet(),
    )
}

@Composable
private fun CatalogEmptyState(
    loading: Boolean,
    hasFilters: Boolean,
    onClearFilters: () -> Unit,
) {
    if (loading) {
        ObsidianStateView(
            kind = ObsidianStateKind.Loading,
            title = stringResource(R.string.shell_title_catalog),
            message = stringResource(R.string.controls_working),
        )
    } else {
        ObsidianStateView(
            kind = ObsidianStateKind.Empty,
            title = stringResource(R.string.screen_no_matches),
            message = stringResource(R.string.ui_action_no_tools_match_that_name_try_another_searc_2a9e30),
            primaryActionLabel = if (hasFilters) stringResource(R.string.net_apps_clear_filters) else null,
            onPrimaryAction = if (hasFilters) onClearFilters else null,
        )
    }
}

@Composable
private fun CatalogActionItemRow(
    item: CatalogActionItem,
    state: CatalogActionsContract.State,
    hasGame: Boolean,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val callbacks = remember(item, hasGame, onNavigate, onIntent) {
        FunctionRowCallbacks(
            onExecute = { value, confirmed ->
                onIntent(CatalogActionsContract.Intent.ExecuteCatalogAction(item.number, value, confirmed))
            },
            onTurnOff = { onIntent(CatalogActionsContract.Intent.TurnOffAction(item.number)) },
            onLockedClick = { onNavigate(AppRoute.Rewards) },
            onResolveRequirement = {
                onNavigate(if (!hasGame && item.requiresGame) AppRoute.Games else AppRoute.Permissions)
            },
        )
    }
    FunctionRow(
        item = item,
        environment = FunctionRowEnvironment(
            report = state.actionReportsByNumber[item.number],
            pendingRecovery = item.number in state.activeActionNumbers,
            released = item.number in state.releasedActionNumbers,
            isWorking = state.isWorking,
            working = state.workingActionNumber == item.number,
            vipUnlocked = state.vipUnlocked,
            enabled = hasGame || !item.requiresGame,
            activeMode = state.activeAuthorizationMode,
            rootReady = state.rootReady,
            shellReady = state.shellReady,
            supportedRefreshRates = state.supportedRefreshRates,
            refreshInEffect = item.number in state.refreshNumbersInEffect,
        ),
        callbacks = callbacks,
    )
}

internal val monitoringOperations = setOf(
    OperationId.LECTURA_COMPLETA_DE_SENSORES_TERMICOS.legacyNumber,
    OperationId.METRICAS_EXACTAS_DE_FRAMETIME_JANK_P95_P99.legacyNumber,
    OperationId.LECTURA_REAL_DE_PRIORIDADES_NICE_OOM_SCORE_ADJ.legacyNumber,
    OperationId.CONNECTION_DIAGNOSTIC.legacyNumber,
    OperationId.PERMISSION_DIAGNOSTIC.legacyNumber,
    OperationId.GAME_DIAGNOSTIC.legacyNumber,
    OperationId.THERMAL_DIAGNOSTIC.legacyNumber,
)
