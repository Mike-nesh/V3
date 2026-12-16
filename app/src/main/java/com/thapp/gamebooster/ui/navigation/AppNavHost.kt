package com.thapp.gamebooster.ui.navigation

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.thapp.gamebooster.compat.oem.OemBackgroundGuide
import com.thapp.gamebooster.engines.dnd.buildPolicyAccessIntent
import com.thapp.gamebooster.ui.adb.AdbRoute
import com.thapp.gamebooster.ui.catalog.CatalogActionsContract
import com.thapp.gamebooster.ui.catalog.CatalogActionsViewModel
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

// Gesto/botón atrás mantenido: primero desaparece la pantalla actual y después aparece la anterior,
// para que nunca se vean encimadas (las pantallas no pintan fondo propio).
private const val BACK_FADE_OUT_MS = 100
private const val BACK_FADE_IN_MS = 200

private data class NavTransitions(
    val enter: EnterTransition,
    val exit: ExitTransition,
    val predictivePopEnter: EnterTransition,
    val predictivePopExit: ExitTransition,
)

/** Grafo único de navegación de la app (4 pestañas raíz y 8 subrutas bajo Obsidian Precision). */
@Composable
fun AppNavHost(
    navController: NavHostController,
    twoPane: Boolean,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val twoPaneState = rememberUpdatedState(twoPane)
    val currentOnNavigate by rememberUpdatedState(onNavigate)
    val currentContext by rememberUpdatedState(context)

    val stableNavigate = remember { { route: AppRoute -> currentOnNavigate(route) } }
    val stableOpenSettings = remember {
        { permissionId: PermissionId -> openSystemSettings(currentContext, permissionId) }
    }
    val transitions = navTransitions()

    NavHost(
        navController = navController,
        startDestination = AppRoute.Home.route,
        modifier = modifier,
        enterTransition = { transitions.enter },
        exitTransition = { transitions.exit },
        popEnterTransition = { transitions.enter },
        popExitTransition = { transitions.exit },
        // Sin esto Navigation 2.10 usa su animación por defecto, que encoge la pantalla al 70 %.
        predictivePopEnterTransition = { transitions.predictivePopEnter },
        predictivePopExitTransition = { transitions.predictivePopExit },
    ) {
        registerAppRoutes(
            twoPaneState = twoPaneState,
            onNavigate = stableNavigate,
            onOpenSystemSettings = stableOpenSettings,
        )
    }
}

@Composable
private fun activityViewModelStoreOwner(): ViewModelStoreOwner =
    (LocalActivity.current as? ViewModelStoreOwner)
        ?: checkNotNull(LocalViewModelStoreOwner.current) {
            "AppNavHost requiere un ViewModelStoreOwner activo."
        }

@Composable
private fun navTransitions(): NavTransitions {
    val motion = ObsidianTheme.motion
    if (motion.reduce) {
        return NavTransitions(
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            predictivePopEnter = EnterTransition.None,
            predictivePopExit = ExitTransition.None,
        )
    }
    return NavTransitions(
        enter = fadeIn(motion.standard()),
        exit = fadeOut(motion.fast()),
        predictivePopEnter = fadeIn(
            tween(durationMillis = BACK_FADE_IN_MS, delayMillis = BACK_FADE_OUT_MS),
        ),
        predictivePopExit = fadeOut(tween(durationMillis = BACK_FADE_OUT_MS)),
    )
}

private fun NavGraphBuilder.registerAppRoutes(
    twoPaneState: State<Boolean>,
    onNavigate: (AppRoute) -> Unit,
    onOpenSystemSettings: (PermissionId) -> Unit,
) {
    composable(AppRoute.Home.route) {
        HomeRoute(
            onNavigate = onNavigate,
            onOpenSystemSettings = onOpenSystemSettings,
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
        val catalogActions: CatalogActionsViewModel = hiltViewModel(activityViewModelStoreOwner())
        MonitoringRoute(onNavigate = onNavigate, viewModel = catalogActions)
    }
    composable(AppRoute.Catalog.route) {
        val catalogActions: CatalogActionsViewModel = hiltViewModel(activityViewModelStoreOwner())
        CatalogRoute(onNavigate = onNavigate, viewModel = catalogActions)
    }
    composable(AppRoute.Permissions.route) {
        val owner = activityViewModelStoreOwner()
        val catalogActions: CatalogActionsViewModel = hiltViewModel(owner)
        val permissionsViewModel: PermissionsViewModel = hiltViewModel(owner)
        // Recolectado únicamente en este destino para evitar mantenerlo observado en toda la app.
        val actionsState by catalogActions.uiState.collectAsStateWithLifecycle()
        PermissionsRoute(
            onNavigate = onNavigate,
            onOpenSystemSettings = onOpenSystemSettings,
            actionsState = actionsState,
            onSelectMode = { mode ->
                catalogActions.onIntent(
                    CatalogActionsContract.Intent.SelectAuthorizationMode(mode),
                )
            },
            viewModel = permissionsViewModel,
        )
    }
    composable(AppRoute.Adb.route) {
        AdbRoute(
            onNavigate = onNavigate,
            onOpenSystemSettings = onOpenSystemSettings,
        )
    }
    composable(AppRoute.Daemon.route) {
        DaemonRoute(onNavigate = onNavigate)
    }
    composable(AppRoute.Diagnostics.route) {
        val permissionsViewModel: PermissionsViewModel =
            hiltViewModel(activityViewModelStoreOwner())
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

private fun openSystemSettings(context: Context, permissionId: PermissionId) {
    if (permissionId == PermissionId.BATTERY_OPTIMIZATION) {
        val opened = try {
            OemBackgroundGuide.openBatteryOptimizationExemption(context)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (opened) return
    }

    for (intent in buildSettingsIntents(context, permissionId)) {
        if (context.tryStartActivity(intent)) return
    }
}

private fun buildSettingsIntents(context: Context, permissionId: PermissionId): List<Intent> {
    val packageUri = "package:${context.packageName}".toUri()
    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    val generalSettings = Intent(Settings.ACTION_SETTINGS)

    return buildList {
        when (permissionId) {
            PermissionId.OVERLAY -> {
                add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri))
                add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                add(appDetails)
            }
            PermissionId.USAGE_ACCESS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, packageUri))
                }
                add(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                add(appDetails)
            }
            PermissionId.DO_NOT_DISTURB -> {
                add(buildPolicyAccessIntent())
                add(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                add(appDetails)
            }
            PermissionId.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    add(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
                add(appDetails)
            }
            PermissionId.BATTERY_OPTIMIZATION -> {
                add(appDetails)
            }
            PermissionId.ACCESSIBILITY -> {
                add(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        add(generalSettings)
    }
}

private fun Context.tryStartActivity(intent: Intent): Boolean {
    val activeActivity = findActivity()?.takeUnless { it.isFinishing || it.isDestroyed }
    val targetIntent = Intent(intent).apply {
        if (activeActivity == null) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    val launcherContext = activeActivity ?: applicationContext ?: this
    return try {
        launcherContext.startActivity(targetIntent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}