package com.thapp.gamebooster.ui.monitoring

import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.presentation.catalog.catalogText
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.ui.catalog.ActionCatalog
import com.thapp.gamebooster.ui.catalog.CatalogActionItem
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract.LiveMetrics
import com.thapp.gamebooster.ui.catalog.monitoringOperations
import com.thapp.gamebooster.ui.catalog.row.FunctionRow
import com.thapp.gamebooster.ui.catalog.row.FunctionRowCallbacks
import com.thapp.gamebooster.ui.catalog.row.FunctionRowEnvironment
import com.thapp.gamebooster.ui.design.components.LocalWindowLayout
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.WindowLayoutClass
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.components.sectionHeader
import com.thapp.gamebooster.ui.navigation.AppRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

private const val HERO_TEMP_WARN_C = 40f
private const val HERO_TEMP_CRIT_C = 45f
private const val EXPANDED_COLUMNS = 2

@Composable
fun MonitoringScreen(
    state: CatalogActionsContract.State,
    liveMetrics: StateFlow<LiveMetrics>,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit = {},
) {
    val context = LocalContext.current
    val localeTag = LocalConfiguration.current.locales.let {
        if (it.size() > 0) it[0].toLanguageTag() else ""
    }
    val catalog by produceState(ActionCatalog.peekCached(localeTag).orEmpty(), localeTag) {
        if (value.isEmpty()) {
            value = withContext(Dispatchers.Default) {
                ActionCatalog.cachedForLocale(localeTag, context::catalogText)
            }
        }
    }
    val actions = remember(catalog) {
        catalog.filter { it.number in monitoringOperations && it.isSupportedOnDevice }
    }
    val columns = if (LocalWindowLayout.current == WindowLayoutClass.Expanded) EXPANDED_COLUMNS else 1
    val metricsTitle = stringResource(R.string.home_status_title)
    val actionsTitle = stringResource(R.string.shell_title_monitoring)

    ObsidianScreenFeed(columns = columns) {
        fullSpanItem(key = "monitoring_hero") {
            MonitoringHero(liveMetrics = liveMetrics)
        }
        sectionHeader(
            key = "monitoring_metrics_header",
            title = metricsTitle,
        )
        fullSpanItem(key = "monitoring_metrics") {
            MonitoringMetrics(liveMetrics = liveMetrics)
        }
        fullSpanItem(key = "monitoring_overlay") {
            OverlayControlCard()
        }
        if (actions.isNotEmpty()) {
            sectionHeader(
                key = "monitoring_actions_header",
                title = actionsTitle,
            )
            items(
                items = actions,
                key = { "monitor_${it.number}" },
                contentType = { "monitoring_action" },
            ) { item ->
                MonitoringCatalogRow(
                    item = item,
                    state = state,
                    onIntent = onIntent,
                    onNavigate = onNavigate,
                )
            }
        }
        if (state.reports.isNotEmpty()) {
            fullSpanItem(key = "monitoring_reports") {
                MonitoringReports(reports = state.reports)
            }
        }
    }
}

@Composable
private fun MonitoringHero(liveMetrics: StateFlow<LiveMetrics>) {
    val live by liveMetrics.collectAsStateWithLifecycle()
    val statusLabel = live.thermalStatusRes?.let { stringResource(it) }
        ?: stringResource(R.string.home_status_title)
    val statusTone = monitoringThermalTone(live.liveTempCelsius, HERO_TEMP_WARN_C, HERO_TEMP_CRIT_C)
    ObsidianHero(
        title = stringResource(R.string.shell_title_monitoring),
        subtitle = stringResource(R.string.shell_tool_monitoring_desc),
        statusLabel = statusLabel,
        statusTone = statusTone,
    )
}

@Composable
private fun MonitoringCatalogRow(
    item: CatalogActionItem,
    state: CatalogActionsContract.State,
    onIntent: (CatalogActionsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val hasGame = state.packageName != DEFAULT_PROFILE_PACKAGE_NAME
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
