package com.thapp.gamebooster.ui.catalog

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.core.operation.OperationId
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.engines.authorization.AuthorizationInteractor
import com.thapp.gamebooster.engines.boost.BoostActionDispatcher
import com.thapp.gamebooster.engines.display.DisplayEngine
import com.thapp.gamebooster.engines.network.PingMeter
import com.thapp.gamebooster.engines.session.SessionTuningEngine
import com.thapp.gamebooster.engines.thermal.ThermalStatusLevel
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelOrchestrator
import com.thapp.gamebooster.monitor.SystemMonitor
import com.thapp.gamebooster.session.GameSessionManager
import com.thapp.gamebooster.session.SessionCoordinator
import com.thapp.gamebooster.session.SessionState
import com.thapp.gamebooster.session.detection.UsageStatsReader
import com.thapp.gamebooster.session.extras.GameSessionExtras
import com.thapp.gamebooster.session.profile.ActiveProfileBus
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val REFRESH_OPERATION_HZ = mapOf(
    OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE.legacyNumber to 120f,
    OperationId.FORZAR_90HZ_EQUILIBRADO.legacyNumber to 90f,
    OperationId.FORZAR_60HZ_AHORRO_TERMICO.legacyNumber to 60f,
)
private const val PING_HOST = "1.1.1.1"
private const val PING_PORT = 443
private const val PING_ATTEMPTS = 2
private const val PING_TIMEOUT_MILLIS = 1500
private const val PING_INTERVAL_MILLIS = 10_000L
private const val AUTH_REFRESH_INTERVAL_MILLIS = 15_000L
private const val TELEMETRY_INTERVAL_MILLIS = 5000L

/**
 * ViewModel transitorio (sustituye a `WorkspaceViewModel`): ejecuta acciones del catalogo, cambia el modo de
 * autorizacion y alimenta las metricas del Monitor. La Fase 13 lo reemplaza por el catalogo unificado.
 */
@HiltViewModel
@Suppress("LongParameterList")
class CatalogActionsViewModel @Inject constructor(
    @ApplicationContext internal val context: Context,
    internal val coordinator: SessionCoordinator,
    internal val tuning: SessionTuningEngine,
    internal val actions: BoostActionDispatcher,
    internal val authorization: AuthorizationInteractor,
    internal val adbTunnel: AdbTunnelOrchestrator,
    internal val vip: VipManager,
    private val monitor: SystemMonitor,
    private val usage: UsageStatsReader,
    private val gameExtras: GameSessionExtras,
    private val pingMeter: PingMeter,
    private val sessions: GameSessionManager,
    private val displayEngine: DisplayEngine,
) : MviViewModel<CatalogActionsContract.State, CatalogActionsContract.Intent, CatalogActionsContract.Effect>(
    CatalogActionsContract.State(
        gameLabel = context.getString(R.string.ui_choose_game),
        statusMessage = context.getString(R.string.boost_choose_game_and_mode),
    ),
) {
    private val mutableLiveMetrics = MutableStateFlow(CatalogActionsContract.LiveMetrics())
    val liveMetrics: StateFlow<CatalogActionsContract.LiveMetrics> = mutableLiveMetrics.asStateFlow()

    init {
        setState { copy(autoShieldEnabled = gameExtras.autoShieldEnabled, focusEnabled = gameExtras.focusEnabled) }
        viewModelScope.launch(Dispatchers.IO) {
            uiSubscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                if (visible) displayEngine.observeRefreshRateInfo().collect { updateRefreshInEffect() }
            }
        }
        viewModelScope.launch {
            ActiveProfileBus.selectedProfile.collectLatest { profile ->
                setState {
                    val sameGame = packageName == profile.packageName
                    copy(
                        packageName = profile.packageName,
                        gameLabel = profile.displayName,
                        actionReportsByNumber = if (sameGame) actionReportsByNumber else emptyMap(),
                        activeActionNumbers = if (sameGame) activeActionNumbers else emptySet(),
                        releasedActionNumbers = if (sameGame) releasedActionNumbers else emptySet(),
                    )
                }
                launch(Dispatchers.IO) { refreshActiveActions() }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            tuning.reports.collectLatest { reports ->
                setState { copy(reports = reports) }
                refreshActiveActions()
            }
        }
        viewModelScope.launch(Dispatchers.IO) { runTelemetryLoop() }
        viewModelScope.launch(Dispatchers.IO) { runPingLoop() }
    }

    override fun onIntent(intent: CatalogActionsContract.Intent) {
        when (intent) {
            is CatalogActionsContract.Intent.SetAutoShield -> {
                if (currentState.isWorking) return
                gameExtras.autoShieldEnabled = intent.enabled
                setState { copy(autoShieldEnabled = intent.enabled) }
            }
            is CatalogActionsContract.Intent.SetFocus -> {
                if (currentState.isWorking) return
                gameExtras.focusEnabled = intent.enabled
                setState { copy(focusEnabled = intent.enabled) }
            }
            else -> handleCatalogIntent(intent)
        }
    }

    private suspend fun runTelemetryLoop() {
        uiSubscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
            var lastAuthRefreshAt = 0L
            while (visible && currentCoroutineContext().isActive) {
                try {
                    val sessionActive = sessions.sessionState.value is SessionState.Active
                    val now = SystemClock.elapsedRealtime()
                    val auth = if (lastAuthRefreshAt == 0L ||
                        (!sessionActive && now - lastAuthRefreshAt >= AUTH_REFRESH_INTERVAL_MILLIS)) {
                        authorization.refresh(probeRoot = tuning.selectedMode == AuthorizationMode.ROOT_DIRECT)
                            .also { lastAuthRefreshAt = now }
                    } else {
                        null
                    }
                    val vipState = vip.refreshFromMemoryClock()
                    monitor.refreshSensors()
                    publishTelemetry(monitor.captureSnapshot(), sessionActive)
                    setState {
                        copy(
                            vipUnlocked = vipState.isUnlocked,
                            vipRemainingFormatted = vipState.remainingFormatted,
                            rootReady = auth?.isRootAvailable ?: rootReady,
                            shellReady = auth?.isShellAvailable ?: shellReady,
                            activeAuthorizationMode = tuning.selectedMode,
                            supportedRefreshRates = supportedRefreshRates.ifEmpty {
                                tuning.supportedRates().map { kotlin.math.round(it).toInt() }.distinct()
                            },
                        )
                    }
                    actions.expireTimedActions()
                    refreshActiveActions()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    mutableLiveMetrics.update { CatalogActionsContract.LiveMetrics(pingMillis = it.pingMillis) }
                    setState {
                        copy(
                            statusMessage = context.getString(
                                R.string.message_could_not_update_telemetry_will_retry_1_s_19,
                                error.message,
                            ),
                        )
                    }
                }
                delay(TELEMETRY_INTERVAL_MILLIS)
            }
        }
    }

    private fun publishTelemetry(sample: com.thapp.gamebooster.monitor.MonitorSnapshot, sessionActive: Boolean) {
        val frame = sample.frameRate?.takeIf { it.isReliable }
        mutableLiveMetrics.update {
            it.copy(
                liveTempCelsius = sample.battery?.temperatureCelsius,
                thermalStatusRes = sample.hardware?.thermalStatus
                    ?.let { status -> ThermalStatusLevel.fromAndroid(status).labelRes },
                liveRamFreeMb = sample.memory?.availableBytes?.div(1024L * 1024L),
                liveRamUsedPercent = sample.memory?.usedPercent,
                liveCpuTempC = sample.hardware?.cpuTemperaturesCelsius?.maxOrNull(),
                liveGpuTempC = sample.hardware?.gpuTemperaturesCelsius?.maxOrNull(),
                sensorsNeedPrivilege = monitor.sensorsNeedPrivilege(),
                liveBatteryPercent = sample.battery?.levelPercent,
                batteryCharging = sample.battery?.isCharging == true,
                liveFps = frame?.let { f -> kotlin.math.round(f.framesPerSecond).toInt() },
                fpsUnavailable = when {
                    !sessionActive -> CatalogActionsContract.FpsUnavailable.NO_GAME
                    tuning.selectedMode == AuthorizationMode.NORMAL ->
                        CatalogActionsContract.FpsUnavailable.NEEDS_PRIVILEGE
                    else -> CatalogActionsContract.FpsUnavailable.MEASURING
                },
            )
        }
    }

    private suspend fun runPingLoop() {
        uiSubscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
            while (visible && currentCoroutineContext().isActive) {
                if (sessions.sessionState.value !is SessionState.Active) {
                    val result = runCatching {
                        pingMeter.measure(PING_HOST, PING_ATTEMPTS, PING_TIMEOUT_MILLIS, PING_PORT)
                    }.getOrNull()
                    val average = result?.averageMillis?.let { kotlin.math.round(it).toLong() }
                    mutableLiveMetrics.update { it.copy(pingMillis = average, pingFailed = average == null) }
                }
                delay(PING_INTERVAL_MILLIS)
            }
        }
    }

    internal suspend fun publishAction(number: Int, pkg: String, report: OperationReport) {
        refreshActiveActions()
        setState {
            if (packageName != pkg) {
                this
            } else {
                copy(
                    actionReportsByNumber = actionReportsByNumber + (number to report),
                    releasedActionNumbers = releasedActionNumbers - number,
                    statusMessage = report.newState,
                    reports = listOf(report) + reports.take(19),
                )
            }
        }
    }

    private suspend fun refreshActiveActions() {
        val active = actions.activeActionNumbers(currentState.packageName)
        val pending = coordinator.hasPendingRecovery()
        setState { withRecovery(active, pending) }
        if (!currentState.isWorking && REFRESH_OPERATION_HZ.keys.none { it in active }) {
            displayEngine.requestRefreshRate(null)
        }
        updateRefreshInEffect()
    }

    private fun updateRefreshInEffect() {
        val requested = displayEngine.requestedRefreshRateHz.value
        val inEffect = REFRESH_OPERATION_HZ.filter { (number, hz) ->
            val custom = number == OperationId.FORZAR_120HZ_PEAK_MIN_REFRESH_RATE.legacyNumber
            displayEngine.isRefreshRateActive(if (custom) requested ?: hz else hz)
        }.keys
        setState { copy(refreshNumbersInEffect = inEffect) }
    }

    internal fun requireUsage() {
        check(usage.hasUsageAccess()) {
            context.getString(R.string.message_grant_usage_access_in_permissions_to_detect_when_the_ga_20)
        }
    }
}
