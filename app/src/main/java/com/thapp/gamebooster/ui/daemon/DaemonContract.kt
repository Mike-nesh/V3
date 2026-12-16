package com.thapp.gamebooster.ui.daemon

import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState

enum class DaemonConfirmation { ROOT_START, ADB_START, STOP }

data class DaemonStatusState(
    val status: String,
    val working: Boolean = false,
    val adbConnected: Boolean = false,
    val rootAvailable: Boolean = false,
    val vipUnlocked: Boolean = false,
    val pendingConfirmation: DaemonConfirmation? = null,
) : UiState

sealed interface DaemonStatusIntent : UiIntent {
    data object Inspect : DaemonStatusIntent
    data object InspectProtocol : DaemonStatusIntent
    data class AskConfirmation(val action: DaemonConfirmation) : DaemonStatusIntent
    data object DismissConfirmation : DaemonStatusIntent
    data object ConfirmAction : DaemonStatusIntent
}

sealed interface DaemonStatusEffect : UiEffect
