package com.thapp.gamebooster.ui.catalog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun CatalogRoute(onNavigate: (AppRoute) -> Unit, viewModel: CatalogActionsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    CatalogScreen(state, onIntent = viewModel::onIntent, onNavigate = onNavigate)
}
