package com.thapp.gamebooster.ui.daemon

import androidx.compose.runtime.Composable
import com.thapp.gamebooster.ui.daemon.commands.DaemonCommandList
import com.thapp.gamebooster.ui.daemon.commands.DaemonCommandsViewModel
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun DaemonScreen(
    onNavigate: (AppRoute) -> Unit,
    statusViewModel: DaemonStatusViewModel,
    commandsViewModel: DaemonCommandsViewModel,
) {
    ObsidianScreenFeed {
        fullSpanItem(key = "daemon_status") { DaemonStatusPanel(onNavigate, statusViewModel) }
        fullSpanItem(key = "daemon_commands") { DaemonCommandList(onNavigate, commandsViewModel) }
    }
}
