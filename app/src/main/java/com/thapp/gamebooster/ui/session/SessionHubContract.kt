package com.thapp.gamebooster.ui.session

import androidx.annotation.StringRes
import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.engines.boost.BoostReport
import com.thapp.gamebooster.engines.guard.PostOptimizeGuardState
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.ui.navigation.AppRoute

/** Estado compartido de sesion: juego elegido, optimizacion, telemetria y onboarding. */
object SessionHubContract {
    enum class SessionMode {
        NORMAL, ADB, ROOT;

        companion object {
            fun from(mode: AuthorizationMode): SessionMode = when (mode) {
                AuthorizationMode.ROOT_DIRECT -> ROOT
                AuthorizationMode.SHELL_LEGACY, AuthorizationMode.SHELL_TLS -> ADB
                AuthorizationMode.NORMAL, AuthorizationMode.UNAVAILABLE -> NORMAL
            }
        }
    }

    enum class FpsUnavailable { NO_GAME, NEEDS_PRIVILEGE, MEASURING }
    enum class StepStatus { PENDING, RUNNING, DONE }
    enum class StepOutcome { APPLIED, FAILED, NEEDS_PRIVILEGE, NEEDS_VIP, NOT_SUPPORTED }
    enum class KeyPermission { OVERLAY, USAGE }

    data class SessionSummary(
        val packageName: String = DEFAULT_PROFILE_PACKAGE_NAME,
        val gameLabel: String = "",
        val neverOptimize: Boolean = false,
        val activeSessionPackage: String? = null,
        val mode: SessionMode = SessionMode.NORMAL,
        val rootReady: Boolean = false,
        val shellReady: Boolean = false,
        val adbTunnelReady: Boolean = false,
        val vipUnlocked: Boolean = false,
        val autoShield: Boolean = false,
        val focus: Boolean = false,
        val refreshRateHz: Int? = null,
        val supportedRefreshRates: List<Int> = emptyList(),
    ) {
        val hasGame: Boolean get() = packageName != DEFAULT_PROFILE_PACKAGE_NAME
        val sessionActive: Boolean get() = activeSessionPackage != null
        val selectedGameActive: Boolean get() = hasGame && activeSessionPackage == packageName
        val modeReady: Boolean
            get() = when (mode) {
                SessionMode.NORMAL -> true
                SessionMode.ADB -> shellReady || adbTunnelReady
                SessionMode.ROOT -> rootReady
            }
    }

    data class OptimizeStep(
        val number: Int,
        val title: String,
        val status: StepStatus = StepStatus.PENDING,
        val outcome: StepOutcome? = null,
        val detail: String? = null,
    )

    data class OptimizeState(
        val running: Boolean = false,
        val steps: List<OptimizeStep> = emptyList(),
        val report: BoostReport? = null,
        val notes: List<String> = emptyList(),
        val restore: OperationReport? = null,
        val hasPendingRecovery: Boolean = false,
        val guard: PostOptimizeGuardState = PostOptimizeGuardState.Idle,
    )

    data class TelemetrySnapshot(
        val fps: Int? = null,
        val fpsUnavailable: FpsUnavailable = FpsUnavailable.NO_GAME,
        val tempCelsius: Float? = null,
        @param:StringRes val thermalStatusRes: Int? = null,
        val ramFreeMb: Long? = null,
        val ramUsedPercent: Int? = null,
        val batteryPercent: Int? = null,
        val batteryCharging: Boolean = false,
        val pingMillis: Long? = null,
        val pingFailed: Boolean = false,
        val sensorsNeedPrivilege: Boolean = false,
        /** Error de lectura no bloqueante: la pantalla sigue usable y se reintenta sola. */
        val readError: String? = null,
    )

    data class OnboardingState(
        val completed: Boolean = true,
        val hasOverlayPermission: Boolean = false,
        val hasUsagePermission: Boolean = false,
    )

    data class State(
        val session: SessionSummary = SessionSummary(),
        val optimize: OptimizeState = OptimizeState(),
        val telemetry: TelemetrySnapshot = TelemetrySnapshot(),
        val onboarding: OnboardingState = OnboardingState(),
        val isWorking: Boolean = false,
        val statusMessage: String = "",
    ) : UiState

    sealed interface Intent : UiIntent {
        data class SelectGame(val packageName: String, val label: String) : Intent
        data object LaunchSelectedGame : Intent
        data object StopSession : Intent
        data object RunQuickOptimize : Intent
        data object ToggleAutoShield : Intent
        data object ToggleFocus : Intent
        data object RestoreSnapshot : Intent
        data class SetRefreshRate(val hz: Int) : Intent
        data object DismissGuard : Intent
        data object RefreshTelemetry : Intent
        data object CompleteOnboarding : Intent

        /** Fase 06: la tarjeta de proteccion necesita Mantener/Revertir ademas de Descartar. */
        data object KeepOptimization : Intent
        data object RevertOptimization : Intent
        data class RequestPermission(val permission: KeyPermission) : Intent
    }

    sealed interface Effect : UiEffect {
        data object OpenOverlayPermission : Effect
        data object OpenUsagePermission : Effect
        data class ShowMessage(val text: String) : Effect
        data class NavigateTo(val route: AppRoute) : Effect
    }
}
