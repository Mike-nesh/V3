package com.thapp.gamebooster.ui.shell

import com.thapp.gamebooster.core.legal.LegalPolicyState
import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState

object ShellContract {
    enum class Mode { Normal, Adb, Root }

    data class State(
        val legal: LegalPolicyState,
        val mode: Mode = Mode.Normal,
        val vipActive: Boolean = false,
    ) : UiState

    sealed interface Intent : UiIntent {
        data object AcceptLegalTerms : Intent
    }

    sealed interface Effect : UiEffect
}
