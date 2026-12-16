package com.thapp.gamebooster.ui.rewards

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
@Suppress("FunctionNaming")
fun RewardsRoute(onNavigate: (AppRoute) -> Unit, viewModel: RewardsViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RewardsScreen(state, viewModel::onIntent, onNavigate)
}
