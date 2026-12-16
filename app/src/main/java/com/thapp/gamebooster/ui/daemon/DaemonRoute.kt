package com.thapp.gamebooster.ui.daemon

import androidx.compose.runtime.Composable
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.daemon.commands.DaemonCommandsViewModel

@Composable
@Suppress("FunctionNaming")
fun DaemonRoute(
    onNavigate: (AppRoute) -> Unit,
    statusViewModel: DaemonStatusViewModel = hiltViewModel(),
    commandsViewModel: DaemonCommandsViewModel = hiltViewModel(),
) {
    DaemonScreen(onNavigate, statusViewModel, commandsViewModel)
}
