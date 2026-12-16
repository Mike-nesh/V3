package com.thapp.gamebooster.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
@Suppress("FunctionNaming")
fun SettingsRoute(
    twoPane: Boolean,
    onNavigate: (AppRoute) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onIntent(SettingsIntent.Refresh)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(viewModel) {
        viewModel.uiEffect.collect { effect ->
            when (effect) {
                SettingsEffect.OpenNotificationSettings -> onNavigate(AppRoute.Permissions)
            }
        }
    }

    val actions = remember(viewModel, onNavigate) {
        SettingsActions(
            onIntent = viewModel::onIntent,
            onNavigate = onNavigate,
            onOpenPermissions = { onNavigate(AppRoute.Permissions) },
        )
    }
    SettingsScreen(state, twoPane, actions)
}
