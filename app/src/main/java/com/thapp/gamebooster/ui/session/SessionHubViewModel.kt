@file:Suppress("TooGenericExceptionCaught")

package com.thapp.gamebooster.ui.session

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.engines.authorization.AuthorizationInteractor
import com.thapp.gamebooster.engines.boost.BoostActionDispatcher
import com.thapp.gamebooster.engines.display.DisplayEngine
import com.thapp.gamebooster.engines.guard.PostOptimizeGuard
import com.thapp.gamebooster.engines.network.PingMeter
import com.thapp.gamebooster.engines.session.SessionTuningEngine
import com.thapp.gamebooster.engines.thermal.ThermalEngine
import com.thapp.gamebooster.engines.whitelist.NeverOptimizeList
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelOrchestrator
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelState
import com.thapp.gamebooster.infrastructure.persistence.normal.AppearancePreferences
import com.thapp.gamebooster.monitor.SystemMonitor
import com.thapp.gamebooster.session.GameSessionManager
import com.thapp.gamebooster.session.SessionCoordinator
import com.thapp.gamebooster.session.SessionState
import com.thapp.gamebooster.session.detection.UsageStatsReader
import com.thapp.gamebooster.session.extras.GameSessionExtras
import com.thapp.gamebooster.session.profile.ActiveProfileBus
import com.thapp.gamebooster.ui.navigation.AppRoute
import com.thapp.gamebooster.ui.session.SessionHubContract.Effect
import com.thapp.gamebooster.ui.session.SessionHubContract.Intent
import com.thapp.gamebooster.ui.session.SessionHubContract.KeyPermission
import com.thapp.gamebooster.ui.session.SessionHubContract.OnboardingState
import com.thapp.gamebooster.ui.session.SessionHubContract.SessionSummary
import com.thapp.gamebooster.ui.session.SessionHubContract.State
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val STATUS_INTERVAL_MILLIS = 5_000L
private const val PING_INTERVAL_MILLIS = 10_000L

/**
 * Estado de sesion compartido por Inicio, Juegos y Optimizar. Sustituye a `WorkspaceViewModel`.
 * Las acciones viven en `SessionHubActions.kt` y los refrescos en `SessionHubRefresh.kt`.
 */
@HiltViewModel
@Suppress("LongParameterList")
class SessionHubViewModel @Inject constructor(
    @param:ApplicationContext internal val context: Context,
    internal val coordinator: SessionCoordinator,
    internal val sessions: GameSessionManager,
    internal val tuning: SessionTuningEngine,
    internal val actions: BoostActionDispatcher,
    internal val authorization: AuthorizationInteractor,
    internal val adbTunnel: AdbTunnelOrchestrator,
    monitor: SystemMonitor,
    thermalEngine: ThermalEngine,
    pingMeter: PingMeter,
    internal val postOptimizeGuard: PostOptimizeGuard,
    internal val gameExtras: GameSessionExtras,
    internal val usage: UsageStatsReader,
    internal val displayEngine: DisplayEngine,
    private val appearancePreferences: AppearancePreferences,
    internal val neverOptimize: NeverOptimizeList,
    internal val vip: VipManager,
) : MviViewModel<State, Intent, Effect>(
    State(
        session = SessionSummary(gameLabel = context.getString(R.string.ui_choose_game)),
        statusMessage = context.getString(R.string.boost_choose_game_and_mode),
        onboarding = OnboardingState(completed = appearancePreferences.state.value.onboardingCompleted),
    ),
) {
    internal val sampler = SessionTelemetrySampler(context, monitor, thermalEngine, pingMeter)
    internal val recovery = SessionRecoveryFormatter(context)
    internal val runner = SessionOptimizeRunner(
        context, coordinator, tuning, actions, gameExtras, postOptimizeGuard, neverOptimize, vip, usage,
    )

    @Volatile internal var lastAuthRefreshAt = 0L

    init {
        // Nada bloqueante en el hilo principal: todo se lee en IO y la telemetria solo corre con pantalla visible.
        collectOnIo(appearancePreferences.state) { prefs ->
            setState { copy(onboarding = onboarding.copy(completed = prefs.onboardingCompleted)) }
        }
        collectOnIo(postOptimizeGuard.state) { guard -> setState { copy(optimize = optimize.copy(guard = guard)) } }
        collectOnIo(sessions.sessionState) { state ->
            val active = (state as? SessionState.Active)?.packageName
            setState { copy(session = session.copy(activeSessionPackage = active)) }
        }
        collectOnIo(adbTunnel.state) { state ->
            setState { copy(session = session.copy(adbTunnelReady = state is AdbTunnelState.Ready)) }
        }
        collectOnIo(ActiveProfileBus.selectedProfile) { profile -> onProfileSelected(profile) }
        collectOnIo(tuning.reports) { refreshActiveActions() }
        onIo { loadInitialState() }
        whileVisible { displayEngine.observeRefreshRateInfo().collect { refreshActiveActions() } }
        whileVisible { while (true) { refreshStatus(); delay(STATUS_INTERVAL_MILLIS) } }
        whileVisible { while (true) { refreshPing(); delay(PING_INTERVAL_MILLIS) } }
    }

    override fun onIntent(intent: Intent) {
        when (intent) {
            is Intent.SelectGame -> runExclusive { selectGame(intent) }
            Intent.LaunchSelectedGame -> runExclusive { launchSelectedGame() }
            Intent.StopSession -> runExclusive { stopSession() }
            Intent.RunQuickOptimize -> runExclusive { runQuickOptimize() }
            Intent.RestoreSnapshot -> runExclusive { restoreSnapshot() }
            is Intent.SetRefreshRate -> runExclusive { setRefreshRate(intent.hz) }
            Intent.ToggleAutoShield -> toggleExtra(autoShield = true)
            Intent.ToggleFocus -> toggleExtra(autoShield = false)
            Intent.KeepOptimization -> onIo { postOptimizeGuard.confirmPostOptimizeGuard() }
            Intent.RevertOptimization -> onIo { postOptimizeGuard.revertNow() }
            Intent.DismissGuard -> onIo { postOptimizeGuard.reset() }
            Intent.RefreshTelemetry -> onIo { refreshStatus(); refreshPing() }
            Intent.CompleteOnboarding -> onIo { appearancePreferences.completeOnboarding() }
            is Intent.RequestPermission -> emitEffect(
                if (intent.permission == KeyPermission.OVERLAY) {
                    Effect.OpenOverlayPermission
                } else {
                    Effect.OpenUsagePermission
                },
            )
        }
    }

    private fun toggleExtra(autoShield: Boolean) {
        if (currentState.isWorking) return
        val before = currentState.session
        val next = if (autoShield) !before.autoShield else !before.focus
        setState {
            copy(session = if (autoShield) session.copy(autoShield = next) else session.copy(focus = next))
        }
        onIo {
            if (autoShield) {
                gameExtras.autoShieldEnabled = next
            } else {
                gameExtras.focusEnabled = next
            }
        }
    }

    internal fun requireGame(): Boolean {
        if (currentState.session.hasGame) return true
        showMessage(context.getString(R.string.message_select_an_installed_game_in_the_games_tab_first_10))
        emitEffect(Effect.NavigateTo(AppRoute.Games))
        return false
    }

    /** Mensaje persistente (`statusMessage`) mas aviso puntual (`ShowMessage`). */
    internal fun showMessage(message: String) {
        setState { copy(statusMessage = message) }
        emitEffect(Effect.ShowMessage(message))
    }

    /** Una sola operacion pesada a la vez; corre en IO y los errores se muestran en vez de propagarse. */
    private fun runExclusive(block: suspend () -> Unit) {
        if (currentState.isWorking || currentState.optimize.running) return
        setState { copy(isWorking = true) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    showMessage(
                        error.message ?: context.getString(R.string.message_could_not_complete_the_operation_14),
                    )
                }
                refreshActiveActions()
            } finally {
                setState { copy(isWorking = false) }
            }
        }
    }

    private fun onIo(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { block() }
    }

    private fun <T> collectOnIo(flow: Flow<T>, block: suspend (T) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { flow.collectLatest(block) }
    }

    /** Ejecuta [block] solo mientras la pantalla tiene suscriptores; al ocultarse se cancela. */
    private fun whileVisible(block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            uiSubscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                if (visible) block()
            }
        }
    }
}
