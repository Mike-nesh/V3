package com.thapp.gamebooster.ui.daemon.commands

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.ipc.NativeIpcBridge
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianExpandableRow
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun DaemonCommandList(
    onNavigate: (AppRoute) -> Unit,
    viewModel: DaemonCommandsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var openCommand by rememberSaveable { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        ObsidianSectionHeader(
            title = stringResource(R.string.daemon_tools_title),
            subtitle = stringResource(R.string.daemon_tools_subtitle),
        )
        DaemonCommandStatusNotices(state = state, onNavigate = onNavigate)
        daemonTools.forEach { tool ->
            DaemonCommandCard(
                tool = tool,
                state = state,
                expanded = openCommand == tool.id,
                onExpandedChange = { expanded -> openCommand = if (expanded) tool.id else null },
                onSend = { values -> viewModel.onIntent(DaemonCommandsIntent.Send(tool, values)) },
            )
        }
    }
}

@Composable
private fun DaemonCommandStatusNotices(
    state: DaemonCommandsState,
    onNavigate: (AppRoute) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    when {
        !state.vipUnlocked -> {
            ObsidianBanner(
                message = stringResource(R.string.daemon_vip_required_status),
                tone = BannerTone.Caution,
            )
        }
        !state.connected -> {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                ObsidianPill(
                    label = stringResource(R.string.daemon_no_connection),
                    tone = PillTone.Amber,
                    icon = ObsidianIcon.Warning,
                )
                ObsidianBanner(
                    message = stringResource(R.string.daemon_connection_required),
                    tone = BannerTone.Caution,
                )
                ObsidianPanel(modifier = Modifier.fillMaxWidth(), contentPadding = dimens.Space4) {
                    ObsidianListRow(
                        title = stringResource(R.string.common_open_adb),
                        leadingIcon = ObsidianIcon.Adb,
                        trailing = ObsidianTrailing.Chevron,
                        onClick = { onNavigate(AppRoute.Adb) },
                    )
                }
            }
        }
        !state.rootReady -> {
            ObsidianBanner(
                message = stringResource(R.string.daemon_root_required),
                tone = BannerTone.Caution,
            )
        }
    }
}

@Composable
private fun DaemonCommandCard(
    tool: DaemonTool,
    state: DaemonCommandsState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSend: (Map<String, String>) -> Unit,
) {
    val requiresRoot = tool.opcode == NativeIpcBridge.CONTROL
    val rootBadge: (@Composable () -> Unit)? = if (requiresRoot) {
        {
            ObsidianPill(
                label = stringResource(R.string.hub_mode_root),
                tone = if (state.rootReady) PillTone.Emerald else PillTone.Amber,
                icon = if (state.rootReady) ObsidianIcon.Check else ObsidianIcon.Lock,
            )
        }
    } else {
        null
    }
    ObsidianPanel(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = ObsidianTheme.dimens.Space4,
    ) {
        ObsidianExpandableRow(
            title = stringResource(tool.title),
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            badge = rootBadge,
        ) {
            DaemonCommandRow(
                tool = tool,
                busy = state.busyId == tool.id,
                enabled = state.vipUnlocked && state.busyId == null && state.connected &&
                    (!requiresRoot || state.rootReady),
                result = state.results[tool.id],
                rootRequired = requiresRoot && !state.rootReady,
                onSend = onSend,
            )
        }
    }
}
