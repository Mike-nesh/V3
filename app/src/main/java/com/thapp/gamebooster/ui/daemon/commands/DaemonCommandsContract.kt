package com.thapp.gamebooster.ui.daemon.commands

import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState

data class DaemonCommandsState(
    val results: Map<String, String> = emptyMap(),
    val busyId: String? = null,
    val connected: Boolean = false,
    val rootReady: Boolean = false,
    val vipUnlocked: Boolean = false,
) : UiState

sealed interface DaemonCommandsIntent : UiIntent {
    data class Send(val tool: DaemonTool, val values: Map<String, String>) : DaemonCommandsIntent
}

sealed interface DaemonCommandsEffect : UiEffect
