package com.thapp.gamebooster.ui.navigation

import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController

/** Unica politica de back stack de la app. */
class AppNavigator(private val navController: NavHostController) {

    private val current: AppRoute?
        get() = AppRoute.fromRoute(navController.currentDestination?.route)

    fun open(target: AppRoute) {
        if (current == target) return
        when {
            target.isTab -> openTab(target)
            else -> openDetail(target)
        }
    }

    fun back() {
        if (!navController.popBackStack()) open(AppRoute.Home)
    }

    private fun openTab(tab: AppRoute) {
        // Ajustes no se guarda con la pestana: si no, al volver a ella reapareceria encima.
        // Se quita Ajustes y todo lo que se haya abierto desde alli.
        navController.popBackStack(AppRoute.Settings.route, inclusive = true)
        // La pestana ya esta en la pila (volver a tocarla, o Inicio): se vuelve a su raiz.
        // Para Inicio se guarda lo que habia encima, para restaurarlo al volver a esa pestana.
        if (navController.popBackStack(tab.route, inclusive = false, saveState = tab == AppRoute.Home)) return
        if (current == tab) return
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /**
     * Las subrutas se apilan sobre la pantalla actual: "atras" vuelve a donde estaba el usuario.
     * Si la subruta ya esta en la pila, se regresa a ella para no duplicarla.
     */
    private fun openDetail(target: AppRoute) {
        if (navController.popBackStack(target.route, inclusive = false)) return
        navController.navigate(target.route) { launchSingleTop = true }
    }
}
