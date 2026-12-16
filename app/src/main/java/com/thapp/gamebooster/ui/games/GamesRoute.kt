package com.thapp.gamebooster.ui.games

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.session.profile.ActiveProfileBus
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.games.profile.GameProfileContent
import com.thapp.gamebooster.ui.games.profile.GameProfileSheet
import com.thapp.gamebooster.ui.games.profile.GameProfileViewModel
import com.thapp.gamebooster.ui.navigation.AppRoute
import kotlinx.coroutines.launch

private const val LIST_WEIGHT = 1.1f
private const val PANE_WEIGHT = 0.9f

@Composable
fun GamesRoute(
    twoPane: Boolean = false,
    onNavigate: (AppRoute) -> Unit = {},
    viewModel: GamesViewModel = hiltViewModel(),
    profileViewModel: GameProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val profileState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val pendingProfile by ActiveProfileBus.profileOpenRequest.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val selected = profileState.profile

    LaunchedEffect(viewModel) {
        viewModel.uiEffect.collect { effect ->
            when (effect) {
                is GamesContract.Effect.LaunchGamePackage -> {
                    val launch = context.packageManager.getLaunchIntentForPackage(effect.packageName)
                    val started = launch != null &&
                        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                    if (!started) viewModel.onIntent(GamesContract.Intent.GameLaunchFailed(effect.packageName))
                }
                is GamesContract.Effect.ShowMessage -> launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(effect.text)
                }
            }
        }
    }

    LaunchedEffect(pendingProfile, selected.packageName, twoPane) {
        val pending = pendingProfile
        if (pending != null && selected.packageName == pending) {
            if (!twoPane) viewModel.onIntent(GamesContract.Intent.ProfileShown(pending))
            ActiveProfileBus.consumeProfileOpenRequest(pending)
        }
    }

    val closeProfile = { viewModel.onIntent(GamesContract.Intent.ProfileClosed) }
    val selectedGame = state.allApps.firstOrNull { it.packageName == selected.packageName }
        ?: selected.takeIf { it.packageName != DEFAULT_PROFILE_PACKAGE_NAME }?.let {
            InstalledGame(packageName = it.packageName, label = it.displayName, isCategorizedAsGame = true)
        }
    val onPlay: (() -> Unit)? = selectedGame?.let { game ->
        {
            closeProfile()
            viewModel.onIntent(GamesContract.Intent.StartSessionAndLaunch(game))
        }
    }
    val onRequestDelete: (() -> Unit)? = selectedGame?.let { game ->
        { viewModel.onIntent(GamesContract.Intent.RequestDeleteProfile(game)) }
    }
    val screen: @Composable (Modifier) -> Unit = { modifier ->
        GamesScreen(
            state = state,
            onIntent = viewModel::onIntent,
            onOpenProfiles = if (twoPane) {
                null
            } else {
                { viewModel.onIntent(GamesContract.Intent.ProfileShown(selected.packageName)) }
            },
            loadIcon = viewModel::loadIcon,
            onNavigate = onNavigate,
            columns = if (twoPane) 1 else 2,
            modifier = modifier,
        )
    }

    Box(Modifier.fillMaxSize()) {
        if (twoPane) {
            Row(Modifier.fillMaxSize()) {
                screen(Modifier.weight(LIST_WEIGHT).fillMaxHeight())
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(ObsidianTheme.dimens.BorderHairline)
                        .background(ObsidianTheme.colors.Border),
                )
                Column(
                    Modifier
                        .weight(PANE_WEIGHT)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(ObsidianTheme.dimens.ScreenPadding),
                ) {
                    GameProfileContent(profileState, profileViewModel::onIntent, onPlay, onRequestDelete)
                }
            }
        } else {
            screen(Modifier)
        }
        SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }

    if (!twoPane && state.openProfilePackage != null) {
        GameProfileSheet(
            state = profileState,
            onIntent = profileViewModel::onIntent,
            onDismiss = closeProfile,
            onPlay = onPlay,
            onRequestDelete = onRequestDelete,
        )
    }
    if (state.showAddSheet) AddGameSheet(state, viewModel::onIntent)
    state.deleteProfileTarget?.let { game ->
        ObsidianDialog(
            title = stringResource(R.string.games_delete_profile_title),
            message = stringResource(R.string.games_delete_profile_message, game.label),
            confirmLabel = stringResource(R.string.games_delete_profile_confirm),
            onConfirm = { viewModel.onIntent(GamesContract.Intent.ConfirmDeleteProfile) },
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { viewModel.onIntent(GamesContract.Intent.DismissDeleteProfile) },
            destructive = true,
        )
    }
}
