package com.thapp.gamebooster.ui.network

import android.content.Context
import android.net.VpnService
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.core.net.AppNetPolicy
import com.thapp.gamebooster.engines.network.VpnClashDetector
import com.thapp.gamebooster.engines.vpn.policy.AppNetPolicyRepository
import com.thapp.gamebooster.engines.vpn.policy.HybridCertificationState
import com.thapp.gamebooster.engines.vpn.policy.HybridVpnRuntimeCertification
import com.thapp.gamebooster.infrastructure.system_apis.LoopbackVpnFirewallService
import com.thapp.gamebooster.session.GameSessionManager
import com.thapp.gamebooster.session.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@HiltViewModel
@Suppress("LongParameterList", "TooManyFunctions")
class NetworkSessionViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val policies: AppNetPolicyRepository,
    private val sessions: GameSessionManager,
    private val clashDetector: VpnClashDetector,
    private val runtimeCertification: HybridVpnRuntimeCertification,
    policyLock: NetworkPolicyMutationLock,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<NetworkContract.SessionState, NetworkContract.Intent, NetworkContract.Effect>(
    NetworkContract.SessionState(),
) {
    private val policyMutation = policyLock.mutex
    private val mutableLiveTraffic = MutableStateFlow(NetworkContract.LiveTraffic())
    val liveTraffic: StateFlow<NetworkContract.LiveTraffic> = mutableLiveTraffic.asStateFlow()

    @Volatile private var pendingStart: NetworkMode? = null

    private fun str(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    init {
        viewModelScope.launch { observeBackend() }
        viewModelScope.launch {
            sessions.sessionState.collectLatest { setState { copy(isGameSessionActive = it !is SessionState.Idle) } }
        }
        refreshStatus()
    }

    override fun onIntent(intent: NetworkContract.Intent) {
        when (intent) {
            NetworkContract.Intent.RefreshStatus -> refreshStatus()
            is NetworkContract.Intent.SelectNetworkTab -> setState { copy(selectedTab = intent.tab) }
            is NetworkContract.Intent.SelectMode ->
                if (!currentState.vpnActive) setState { copy(selectedMode = intent.mode) }
            is NetworkContract.Intent.ToggleMasterVpn -> toggleVpn(intent.enable)
            NetworkContract.Intent.RequestVpnPermission -> {
                pendingStart = null
                emitEffect(NetworkContract.Effect.RequestVpnPermission)
            }
            NetworkContract.Intent.OnVpnPermissionGranted -> handlePermissionGranted()
            NetworkContract.Intent.OnVpnPermissionDenied -> {
                pendingStart = null
                setState {
                    copy(vpnPermissionGranted = false, statusMessage = str(R.string.vpn_status_permission_denied))
                }
            }
            else -> Unit
        }
    }

    private suspend fun observeBackend() {
        LoopbackVpnFirewallService.status.collectLatest { value ->
            val wasRunning = currentState.vpnActive.also { mutableLiveTraffic.value = value.toLiveTraffic() }
            setState {
                copy(
                    vpnActive = value.running, liveBlockedCount = value.blockedCount,
                    liveCapturedCount = value.capturedCount, forwardingAvailable = value.forwardingSupported,
                    bandwidthShapingAvailable = value.bandwidthThrottlingSupported,
                    statusMessage = value.error ?: when {
                        value.running && value.forwardingSupported -> str(
                            if (value.bandwidthThrottlingSupported) R.string.vpn_status_hybrid_active_full
                            else R.string.vpn_status_hybrid_active_allow_only,
                        )
                        value.running -> str(R.string.vpn_status_block_active)
                        else -> statusMessage
                    },
                )
            }
            if (!value.running && wasRunning) refreshStatus()
        }
    }

    private fun refreshStatus() {
        viewModelScope.launch(dispatchers.io) {
            val prepared = runCatching { VpnService.prepare(context) == null }.getOrDefault(false)
            val conflict = readClashWarning()
            val certification = readCertification()
            val running = LoopbackVpnFirewallService.status.value.running
            val warning = if (running) null else conflict
            setState {
                copy(vpnPermissionGranted = prepared, certification = certification, thirdPartyVpnWarning = warning)
            }
        }
    }

    private fun readCertification(): HybridCertificationState =
        runCatching { runtimeCertification.evaluateHybridCertification() }
            .getOrDefault(HybridCertificationState(false, false, false))

    private fun readClashWarning(): String? {
        val report = runCatching { clashDetector.detect() }.getOrNull() ?: return null
        if (!report.hasConflict || report.ownerPackageName == context.packageName) return null
        val owner = report.ownerPackageName ?: str(R.string.vpn_clash_unknown_owner)
        return str(R.string.vpn_clash_banner, owner)
    }

    private fun handlePermissionGranted() {
        setState { copy(vpnPermissionGranted = true) }
        val start = pendingStart ?: return
        pendingStart = null
        viewModelScope.launch(dispatchers.io) {
            guarded {
                if (start == NetworkMode.HYBRID) startHybridVpnInternal()
                else startVpnInternal(policies.blockedPackages())
            }
        }
    }

    private fun toggleVpn(enable: Boolean) {
        pendingStart = null
        if (enable) viewModelScope.launch(dispatchers.io) { guarded { startFromSelectedMode() } } else requestStop()
    }

    private suspend fun startFromSelectedMode() {
        val conflict = readClashWarning()
        val prepared = runCatching { VpnService.prepare(context) == null }.getOrDefault(false)
        setState { copy(vpnPermissionGranted = prepared, thirdPartyVpnWarning = conflict) }
        if (conflict != null) return setState { copy(statusMessage = conflict) }
        val blocked = policies.readAppNetRules().values.filter { it.policy == AppNetPolicy.BLOCK }
            .mapTo(linkedSetOf()) { it.packageName }
        when {
            currentState.selectedMode == NetworkMode.HYBRID -> requestHybridVpn(blocked)
            blocked.isEmpty() -> setState { copy(statusMessage = str(R.string.vpn_select_apps_first)) }
            else -> launchBlockOnly(blocked)
        }
    }

    private suspend fun launchBlockOnly(blocked: Set<String>) {
        val warning = readClashWarning()
        if (warning != null) return setState { copy(thirdPartyVpnWarning = warning, statusMessage = warning) }
        if (VpnService.prepare(context) != null) {
            pendingStart = NetworkMode.BLOCK_ONLY
            emitEffect(NetworkContract.Effect.RequestVpnPermission)
        } else {
            startVpnInternal(blocked)
        }
    }

    private suspend fun requestHybridVpn(blocked: Set<String>) {
        val certification = readCertification()
        setState { copy(certification = certification) }
        val busy = currentState.vpnActive || currentState.isGameSessionActive ||
            LoopbackVpnFirewallService.isTemporary(context)
        val warning = if (certification.certified && !busy) readClashWarning() else null
        when {
            !certification.certified && blocked.isEmpty() -> {
                val gate = if (certification.underlayReady) R.string.vpn_status_hybrid_pending_gate
                else R.string.vpn_service_error_hybrid_preconditions
                setState { copy(statusMessage = str(gate)) }
            }
            !certification.certified -> {
                // Degradación segura: sin certificación nunca se abre el transporte híbrido.
                val degraded = str(R.string.vpn_status_hybrid_degraded_block_only)
                setState { copy(selectedMode = NetworkMode.BLOCK_ONLY, statusMessage = degraded) }
                launchBlockOnly(blocked)
            }
            busy -> setState { copy(statusMessage = str(R.string.vpn_status_hybrid_stop_previous)) }
            warning != null -> setState { copy(thirdPartyVpnWarning = warning, statusMessage = warning) }
            VpnService.prepare(context) != null -> {
                pendingStart = NetworkMode.HYBRID
                emitEffect(NetworkContract.Effect.RequestVpnPermission)
            }
            else -> startHybridVpnInternal()
        }
    }

    private suspend fun startHybridVpnInternal() = withContext(dispatchers.io) {
        policyMutation.withLock {
            guarded({ it.message ?: str(R.string.vpn_status_hybrid_start_failed) }) {
                policies.pruneOrphanedRules()
                val rules = policies.readAppNetRules()
                require(rules.values.any { it.policy != AppNetPolicy.BYPASS }) {
                    str(R.string.vpn_status_hybrid_no_rules)
                }
                LoopbackVpnFirewallService.startHybridWhenValidated(context)
                setState { copy(statusMessage = str(R.string.vpn_status_hybrid_requested)) }
            }
        }
    }

    private suspend fun startVpnInternal(blocked: Set<String>) = withContext(dispatchers.io) {
        if (VpnService.prepare(context) != null) {
            return@withContext setState {
                copy(vpnPermissionGranted = false, statusMessage = str(R.string.vpn_err_android_not_authorized))
            }
        }
        guarded({ str(R.string.vpn_status_block_start_failed) }) {
            val saved = policies.blockedPackages()
            require(saved.isNotEmpty()) { str(R.string.vpn_status_no_blocked_apps) }
            require(saved == blocked) { str(R.string.vpn_status_list_changed) }
            LoopbackVpnFirewallService.startOrUpdate(context, saved)
            setState { copy(statusMessage = str(R.string.vpn_status_block_requested)) }
        }
    }

    private suspend fun guarded(
        message: (Exception) -> String = { str(R.string.vpn_status_rules_apply_error) },
        block: suspend () -> Unit,
    ) = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        setState { copy(statusMessage = message(error)) }
    }

    private fun requestStop() {
        setState { copy(statusMessage = str(R.string.vpn_status_stopping)) }
        viewModelScope.launch(dispatchers.io) {
            val stopped = LoopbackVpnFirewallService.stopAndAwait(context)
            if (!stopped) {
                setState { copy(statusMessage = str(R.string.vpn_status_stop_unconfirmed)) }
            } else if (!LoopbackVpnFirewallService.status.value.running) {
                setState { copy(statusMessage = str(R.string.vpn_status_stopped)) }
                refreshStatus()
            }
        }
    }
}
