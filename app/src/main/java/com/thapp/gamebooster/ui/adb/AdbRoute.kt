package com.thapp.gamebooster.ui.adb

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.permissions.PermissionId

@Composable
@Suppress("LongMethod")
fun AdbRoute(
    onNavigate: (AppRoute) -> Unit,
    onOpenSystemSettings: (PermissionId) -> Unit,
    viewModel: AdbSetupViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var wirelessEnabled by remember { mutableStateOf(wirelessDebuggingEnabled(context)) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                wirelessEnabled = wirelessDebuggingEnabled(context)
                viewModel.onIntent(AdbSetupIntent.Refresh)
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    var pendingLocalNetworkAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var localNetworkDenied by rememberSaveable { mutableStateOf(false) }
    val localNetworkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        val action = pendingLocalNetworkAction
        pendingLocalNetworkAction = null
        localNetworkDenied = !it
        if (it) action?.invoke()
    }
    val withLocalNetwork: (() -> Unit) -> Unit = { action ->
        if (Build.VERSION.SDK_INT < API_LOCAL_NETWORK_PERMISSION ||
            hasPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK)
        ) {
            action()
        } else {
            pendingLocalNetworkAction = action
            localNetworkLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!it) {
            viewModel.onIntent(AdbSetupIntent.NotificationPermissionDenied)
        } else if (viewModel.startNotificationPairing("")) {
            openDeveloperSettings(context)
        }
    }
    val setupState by viewModel.uiState.collectAsStateWithLifecycle()
    val state = setupState.copy(
        wirelessEnabled = wirelessEnabled,
        localNetworkDenied = localNetworkDenied,
    )
    val actions = remember(viewModel, onOpenSystemSettings, onNavigate) {
        AdbScreenActions(
            openDeveloperSettings = { openDeveloperSettings(context) },
            openNotificationSettings = { onOpenSystemSettings(PermissionId.NOTIFICATIONS) },
            pairFromNotification = {
                withLocalNetwork {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                    ) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else if (viewModel.startNotificationPairing("")) {
                        openDeveloperSettings(context)
                    }
                }
            },
            cancelNotification = { viewModel.onIntent(AdbSetupIntent.StopNotificationPairing) },
            pairManually = { port, code ->
                withLocalNetwork { viewModel.onIntent(AdbSetupIntent.Pair(port, code)) }
            },
            connect = { port -> withLocalNetwork { viewModel.onIntent(AdbSetupIntent.Connect(port)) } },
            stopTunnel = { viewModel.onIntent(AdbSetupIntent.StopTunnel) },
            onNavigate = onNavigate,
        )
    }
    AdbScreen(state, actions)
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun openDeveloperSettings(context: Context) {
    val opened = runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    }.isSuccess
    if (!opened) runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
}
