package com.thapp.gamebooster.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.permissions.PermissionId
import com.thapp.gamebooster.ui.session.SessionHubContract.Effect
import com.thapp.gamebooster.ui.session.SessionHubViewModel
import kotlinx.coroutines.launch

@Composable
fun HomeRoute(
    onNavigate: (AppRoute) -> Unit,
    onOpenSystemSettings: (PermissionId) -> Unit,
    viewModel: SessionHubViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val navigate by rememberUpdatedState(onNavigate)
    val openSettings by rememberUpdatedState(onOpenSystemSettings)

    LaunchedEffect(viewModel) {
        viewModel.uiEffect.collect { effect ->
            when (effect) {
                Effect.OpenOverlayPermission -> openSettings(PermissionId.OVERLAY)
                Effect.OpenUsagePermission -> openSettings(PermissionId.USAGE_ACCESS)
                is Effect.NavigateTo -> navigate(effect.route)
                // En otra corrutina: el aviso no debe frenar los efectos siguientes.
                is Effect.ShowMessage -> launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(effect.text)
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        HomeScreen(state = state, onIntent = viewModel::onIntent, onNavigate = onNavigate)
        SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}
