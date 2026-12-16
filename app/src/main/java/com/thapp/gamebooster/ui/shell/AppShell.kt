package com.thapp.gamebooster.ui.shell

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.thapp.gamebooster.presentation.ExternalDestination
import com.thapp.gamebooster.ui.design.components.LocalWindowLayout
import com.thapp.gamebooster.ui.design.components.WindowLayoutClass
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppNavHost
import com.thapp.gamebooster.ui.navigation.AppNavigator
import com.thapp.gamebooster.ui.navigation.AppRoute
import kotlinx.coroutines.flow.Flow

private const val TWO_PANE_MAX_FONT_SCALE = 1.3f

/**
 * Raiz visual: barra superior, contenido y navegacion (barra inferior en `Compact`,
 * rail en `Medium`/`Expanded`). Necesita `ObsidianTheme` y `ProvideWindowLayout` por encima.
 */
@Composable
fun AppShell(
    externalNavigation: Flow<ExternalDestination>,
    modifier: Modifier = Modifier,
    viewModel: ShellViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val navigator = remember(navController) { AppNavigator(navController) }
    val entry by navController.currentBackStackEntryAsState()
    val current = AppRoute.fromRoute(entry?.destination?.route) ?: AppRoute.Home
    val window = LocalWindowLayout.current
    val useRail = window != WindowLayoutClass.Compact
    val twoPane = window == WindowLayoutClass.Expanded && LocalDensity.current.fontScale < TWO_PANE_MAX_FONT_SCALE

    LaunchedEffect(externalNavigation, navigator) {
        externalNavigation.collect { navigator.open(AppRoute.fromExternal(it)) }
    }

    var barPx by remember { mutableIntStateOf(0) }
    val barHeight = with(LocalDensity.current) { barPx.toDp() }
    val sideInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

    Row(modifier.fillMaxSize().background(ObsidianTheme.colors.Base)) {
        if (useRail) ShellNavigationRail(current.tab, navigator::open)
        val consumedByRail = if (useRail) sideInsets.only(WindowInsetsSides.Start) else WindowInsets(0)
        Column(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(consumedByRail)) {
            ShellTopBar(
                current = current,
                mode = state.mode,
                vipActive = state.vipActive,
                onBack = navigator::back,
                onSettings = { navigator.open(AppRoute.Settings) },
            )
            // El teclado no debe sumar la altura de la barra inferior que ya tiene debajo.
            val bottomInsets = if (useRail) {
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            } else {
                Modifier.consumeWindowInsets(PaddingValues(bottom = barHeight)).imePadding()
            }
            val horizontalSides = if (useRail) WindowInsetsSides.End else WindowInsetsSides.Horizontal
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(sideInsets.only(horizontalSides))
                    .then(bottomInsets),
            ) {
                AppNavHost(
                    navController = navController,
                    twoPane = twoPane,
                    onNavigate = navigator::open,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (!useRail) {
                ShellNavigationBar(current.tab, navigator::open, Modifier.onSizeChanged { barPx = it.height })
            }
        }
    }

    if (!state.legal.isCurrentVersionAccepted) {
        val activity = LocalActivity.current
        LegalConsentSheet(
            legalState = state.legal,
            mandatoryGate = true,
            onAccept = { viewModel.onIntent(ShellContract.Intent.AcceptLegalTerms) },
            onDecline = { activity?.finish() },
            onDismiss = {},
        )
    }
}
