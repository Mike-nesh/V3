package com.thapp.gamebooster.ui.navigation

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.thapp.gamebooster.engines.dnd.buildPolicyAccessIntent
import com.thapp.gamebooster.ui.adb.AdbRoute
import com.thapp.gamebooster.ui.catalog.CatalogRoute
import com.thapp.gamebooster.ui.daemon.DaemonRoute
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.diagnostics.DiagnosticsRoute
import com.thapp.gamebooster.ui.games.GamesRoute
import com.thapp.gamebooster.ui.home.HomeRoute
import com.thapp.gamebooster.ui.monitoring.MonitoringRoute
import com.thapp.gamebooster.ui.network.NetworkRoute
import com.thapp.gamebooster.ui.permissions.PermissionId
import com.thapp.gamebooster.ui.permissions.PermissionsRoute
import com.thapp.gamebooster.ui.permissions.PermissionsViewModel
import com.thapp.gamebooster.ui.rewards.RewardsRoute
import com.thapp.gamebooster.ui.settings.SettingsRoute
import com.thapp.gamebooster.ui.tools.ToolsRoute
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract
import com.thapp.gamebooster.ui.catalog.CatalogActionsViewModel

// Gesto/boton atras mantenido: primero desaparece la pantalla actual y despues aparece la anterior,
// para que nunca se vean encimadas (las pantallas no pintan fondo propio).
private const val BACK_FADE_OUT_MS = 100
private const val BACK_FADE_IN_MS = 200

/** Grafo único de navegación de la app (4 pestañas raíz y 8 subrutas bajo Obsidian Precision). */
@Composable
@Suppress("LongMethod")
fun AppNavHost(
    navController: NavHostController,
    twoPane: Boolean,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val twoPaneState = rememberUpdatedState(twoPane)
    val activity = checkNotNull(LocalActivity.current) as ComponentActivity
    val catalogActions: CatalogActionsViewModel = hiltViewModel(activity)
    val actionsState by catalogActions.uiState.collectAsStateWithLifecycle()
    val permissionsViewModel: PermissionsViewModel = hiltViewModel(activity)
    val motion = ObsidianTheme.motion
    val enter = if (motion.reduce) EnterTransition.None else fadeIn(motion.standard())
    val exit = if (motion.reduce) ExitTransition.None else fadeOut(motion.fast())

    NavHost(
        navController = navController,
        startDestination = AppRoute.Home.route,
        modifier = modifier,
        enterTransition = { enter },
        exitTransition = { exit },
        popEnterTransition = { enter },
        popExitTransition = { exit },
        // Sin esto Navigation 2.10 usa su animacion por defecto, que encoge la pantalla al 70 %.
        predictivePopEnterTransition = {
            fadeIn(tween(durationMillis = BACK_FADE_IN_MS, delayMillis = BACK_FADE_OUT_MS))
        },
        predictivePopExitTransition = { fadeOut(tween(durationMillis = BACK_FADE_OUT_MS)) },
    ) {
        composable(AppRoute.Home.route) {
            HomeRoute(
                onNavigate = onNavigate,
                onOpenSystemSettings = { permissionId -> openSystemSettings(context, permissionId) },
            )
        }
        composable(AppRoute.Games.route) {
            GamesRoute(twoPane = twoPaneState.value, onNavigate = onNavigate)
        }
        composable(AppRoute.Network.route) {
            NetworkRoute(onNavigate = onNavigate)
        }
        composable(AppRoute.System.route) {
            ToolsRoute(onNavigate = onNavigate)
        }
        composable(AppRoute.Monitor.route) {
            MonitoringRoute(onNavigate = onNavigate, viewModel = catalogActions)
        }
        composable(AppRoute.Catalog.route) {
            CatalogRoute(onNavigate = onNavigate, viewModel = catalogActions)
        }
        composable(AppRoute.Permissions.route) {
            PermissionsRoute(
                onNavigate = onNavigate,
                onOpenSystemSettings = { permissionId -> openSystemSettings(context, permissionId) },
                actionsState = actionsState,
                onSelectMode = { mode ->
                    catalogActions.onIntent(CatalogActionsContract.Intent.SelectAuthorizationMode(mode))
                },
                viewModel = permissionsViewModel,
            )
        }
        composable(AppRoute.Adb.route) {
            AdbRoute(
                onNavigate = onNavigate,
                onOpenSystemSettings = { permissionId -> openSystemSettings(context, permissionId) },
            )
        }
        composable(AppRoute.Daemon.route) {
            DaemonRoute(onNavigate = onNavigate)
        }
        composable(AppRoute.Diagnostics.route) {
            DiagnosticsRoute(onNavigate = onNavigate, permissionsViewModel = permissionsViewModel)
        }
        composable(AppRoute.Rewards.route) {
            RewardsRoute(onNavigate = onNavigate)
        }
        composable(AppRoute.Settings.route) {
            SettingsRoute(
                twoPane = twoPaneState.value,
                onNavigate = onNavigate,
            )
        }
    }
}

private fun openSystemSettings(context: Context, permissionId: PermissionId) {
    if (permissionId == PermissionId.BATTERY_OPTIMIZATION) {
        com.thapp.gamebooster.compat.oem.OemBackgroundGuide.openBatteryOptimizationExemption(context)
        return
    }
    val intent = when (permissionId) {
        PermissionId.OVERLAY ->
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
        PermissionId.USAGE_ACCESS ->
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        PermissionId.DO_NOT_DISTURB ->
            buildPolicyAccessIntent()
        PermissionId.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
            }
        PermissionId.BATTERY_OPTIMIZATION,
        PermissionId.ACCESSIBILITY ->
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    if (runCatching { context.startActivity(intent) }.isSuccess) return

    val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(fallback) }
}
