package com.thapp.gamebooster.ui.monitoring

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.ui.catalog.CatalogActionsViewModel
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun MonitoringRoute(onNavigate: (AppRoute) -> Unit, viewModel: CatalogActionsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MonitoringScreen(
        state = state,
        liveMetrics = viewModel.liveMetrics,
        onIntent = viewModel::onIntent,
        onNavigate = onNavigate,
    )
}
