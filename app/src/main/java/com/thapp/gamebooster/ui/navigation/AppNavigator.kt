package com.thapp.gamebooster.ui.navigation

import androidx.navigation.NavGraph
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController

/** Única política de back stack de la app. */
class AppNavigator(private val navController: NavHostController) {

    private val current: AppRoute?
        get() = AppRoute.fromRoute(navController.currentDestination?.route)

    /**
     * Navega hacia [target] aplicando la política de pestañas o subrutas según corresponda.
     * Ignora la acción si el grafo aún no está inicializado o si el destino ya está activo.
     */
    fun open(target: AppRoute) {
        val graph = currentGraphOrNull() ?: return
        if (current == target) return
        if (target.isTab) {
            openTab(target, graph)
        } else {
            openDetail(target)
        }
    }

    /**
     * Retrocede en el back stack de forma segura.
     * Evita expulsar la raíz (`Home`) cuando no existe pantalla previa y recupera `Home`
     * si el back stack quedara en un estado huérfano o vacío.
     */
    fun back() {
        val graph = currentGraphOrNull() ?: return
        if (navController.previousBackStackEntry == null) {
            if (current != AppRoute.Home) {
                navigateToHomeRoot(graph)
            }
            return
        }
        if (!navController.popBackStack() && current != AppRoute.Home) {
            navigateToHomeRoot(graph)
        }
    }

    private fun openTab(tab: AppRoute, graph: NavGraph) {
        // Ajustes no se guarda con la pestaña: si no, al volver a ella reaparecería encima.
        // Se quita Ajustes y todo lo que se haya abierto desde allí.
        navController.popBackStack(AppRoute.Settings.route, inclusive = true)
        if (current == tab) return

        // La pestaña ya está en la pila (volver a tocarla, o Inicio): se vuelve a su raíz.
        // Para Inicio se guarda lo que había encima, para restaurarlo al volver a esa pestaña.
        val saveStateOnPop = tab == AppRoute.Home
        if (navController.popBackStack(tab.route, inclusive = false, saveState = saveStateOnPop)) {
            return
        }

        // Recuperación si Inicio no estuviera presente en la pila actual.
        if (tab == AppRoute.Home) {
            navigateToHomeRoot(graph)
            return
        }

        navController.navigate(tab.route) {
            popUpTo(graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /**
     * Las subrutas se apilan sobre la pantalla actual: "atrás" vuelve a donde estaba el usuario.
     * Si la subruta ya está en la pila, se regresa a ella para no duplicarla.
     */
    private fun openDetail(target: AppRoute) {
        if (navController.popBackStack(target.route, inclusive = false)) return
        if (current == target) return
        navController.navigate(target.route) { launchSingleTop = true }
    }

    /** Restablece la pila dejando únicamente `Home` como destino raíz. */
    private fun navigateToHomeRoot(graph: NavGraph) {
        navController.navigate(AppRoute.Home.route) {
            popUpTo(graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    /** Obtiene el grafo activo sin lanzar [IllegalStateException] si aún no se ha adjuntado. */
    private fun currentGraphOrNull(): NavGraph? =
        try {
            navController.graph
        } catch (_: IllegalStateException) {
            null
        }
}