package com.thapp.gamebooster.ui.navigation

import androidx.annotation.StringRes
import com.thapp.gamebooster.R
import com.thapp.gamebooster.presentation.ExternalDestination

/** Mapa unico de navegacion: 4 pestanas raiz y 8 subrutas. */
enum class AppRoute(
    val route: String,
    @param:StringRes val titleRes: Int,
    /** Texto en la barra de navegacion (solo difiere del titulo en Inicio). */
    @param:StringRes val labelRes: Int = titleRes,
) {
    Home("home", R.string.app_name, R.string.nav_home),
    Games("games", R.string.neon_nav_games),
    Network("network", R.string.neon_nav_network),
    System("system", R.string.nav_system),

    Monitor("monitor", R.string.shell_title_monitoring),
    Catalog("catalog", R.string.shell_title_catalog),
    Permissions("permissions", R.string.shell_title_permissions),
    Adb("adb", R.string.shell_title_adb),
    Daemon("daemon", R.string.adb_daemon_title),
    Diagnostics("diagnostics", R.string.shell_title_diagnostics),
    Rewards("rewards", R.string.neon_nav_rewards),
    Settings("settings", R.string.shell_title_settings),
    ;

    val isTab: Boolean get() = this in tabs

    /** Pestana que se marca en la barra. Ajustes se abre encima de cualquiera y no marca ninguna. */
    val tab: AppRoute?
        get() = when {
            isTab -> this
            this == Settings -> null
            else -> System
        }

    companion object {
        val tabs: List<AppRoute> by lazy { listOf(Home, Games, Network, System) }

        fun fromRoute(route: String?): AppRoute? = entries.firstOrNull { it.route == route }

        /** Destino de una notificacion o del Tile de Ajustes rapidos. */
        fun fromExternal(destination: ExternalDestination): AppRoute = when (destination) {
            ExternalDestination.HOME -> Home
            ExternalDestination.GAMES -> Games
            ExternalDestination.NETWORK -> Network
            ExternalDestination.SYSTEM -> System
            ExternalDestination.MONITOR -> Monitor
            ExternalDestination.ADB -> Adb
            ExternalDestination.PERMISSIONS -> Permissions
            ExternalDestination.SETTINGS -> Settings
        }
    }
}
