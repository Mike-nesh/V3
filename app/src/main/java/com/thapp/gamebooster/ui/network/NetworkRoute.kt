package com.thapp.gamebooster.ui.network

import android.app.Activity
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
@Suppress("FunctionNaming")
fun NetworkRoute(
    onNavigate: (AppRoute) -> Unit,
    sessionViewModel: NetworkSessionViewModel = hiltViewModel(),
    appsViewModel: NetworkAppsViewModel = hiltViewModel(),
    privateDnsViewModel: PrivateDnsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val session by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val apps by appsViewModel.uiState.collectAsStateWithLifecycle()
    val privateDns by privateDnsViewModel.uiState.collectAsStateWithLifecycle()
    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        sessionViewModel.onIntent(
            if (result.resultCode == Activity.RESULT_OK) NetworkContract.Intent.OnVpnPermissionGranted
            else NetworkContract.Intent.OnVpnPermissionDenied,
        )
    }

    DisposableEffect(lifecycleOwner, sessionViewModel, privateDnsViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                sessionViewModel.onIntent(NetworkContract.Intent.RefreshStatus)
                privateDnsViewModel.onIntent(NetworkContract.Intent.RefreshPrivateDns)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(sessionViewModel) {
        sessionViewModel.uiEffect.collect { effect ->
            if (effect == NetworkContract.Effect.RequestVpnPermission) {
                val prepare = VpnService.prepare(context)
                if (prepare != null) vpnLauncher.launch(prepare)
                else sessionViewModel.onIntent(NetworkContract.Intent.OnVpnPermissionGranted)
            }
        }
    }

    NetworkScreen(
        state = NetworkContract.State(session = session, apps = apps, privateDns = privateDns),
        liveTraffic = sessionViewModel.liveTraffic,
        onSessionIntent = sessionViewModel::onIntent,
        onAppsIntent = appsViewModel::onIntent,
        onDnsIntent = privateDnsViewModel::onIntent,
        onNavigate = onNavigate,
    )
}
