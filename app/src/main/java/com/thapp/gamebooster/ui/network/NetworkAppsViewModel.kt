package com.thapp.gamebooster.ui.network

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.core.net.AppNetPolicy
import com.thapp.gamebooster.core.net.AppNetRule
import com.thapp.gamebooster.core.net.ThrottlePreset
import com.thapp.gamebooster.engines.vpn.policy.AppNetPolicyRepository
import com.thapp.gamebooster.infrastructure.system_apis.LoopbackVpnFirewallService
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

@HiltViewModel
class NetworkAppsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val policies: AppNetPolicyRepository,
    policyLock: NetworkPolicyMutationLock,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<NetworkContract.AppsState, NetworkContract.Intent, NetworkContract.Effect>(
    NetworkContract.AppsState(),
) {
    private val policyMutation = policyLock.mutex
    private val rateJobs = mutableMapOf<String, Job>()

    init {
        observePolicies()
        loadApps()
    }

    override fun onIntent(intent: NetworkContract.Intent) {
        when (intent) {
            NetworkContract.Intent.RefreshApps -> loadApps()
            is NetworkContract.Intent.SelectTab -> setState { copy(selectedTab = intent.tab) }
            is NetworkContract.Intent.UpdateSearch -> setState { copy(searchQuery = intent.query) }
            is NetworkContract.Intent.SelectFilter -> setState { copy(filter = intent.filter) }
            is NetworkContract.Intent.SetAppPolicy -> saveAppPolicy(intent.packageName, intent.policy)
            is NetworkContract.Intent.SetThrottleRate -> setThrottleRate(intent.packageName, intent.kibPerSecond)
            NetworkContract.Intent.ClearAllBlocks -> editPolicies { policies.setBlockedPackages(emptySet()) }
            else -> Unit
        }
    }

    private fun observePolicies() {
        viewModelScope.launch(dispatchers.io) {
            try {
                policies.rules.collectLatest { snapshot ->
                    val apps = currentState.allApps.map { app ->
                        val rule = snapshot[app.packageName]
                        app.copy(
                            policy = rule?.policy ?: AppNetPolicy.BYPASS,
                            preset = rule?.preset ?: ThrottlePreset.KB64,
                            customBytesPerSecond = rule?.customBytesPerSecond,
                        )
                    }
                    setState { copy(allApps = sortApps(apps)) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                setState { copy(statusMessage = context.getString(R.string.vpn_status_policies_read_error)) }
            }
        }
    }

    private fun loadApps() {
        viewModelScope.launch(dispatchers.io) {
            setState { copy(isLoading = true, statusMessage = null) }
            try {
                val installed = policies.visibleInternetApplications()
                val saved = policyMutation.withLock { policies.readAppNetRules() }
                val apps = installed.map { item ->
                    val rule = saved[item.packageName]
                    NetworkApp(
                        packageName = item.packageName,
                        label = item.label,
                        isSystem = item.systemApp,
                        blockEligible = item.blockEligible,
                        sharedUidPackageCount = item.sharedUidPackageCount,
                        policy = rule?.policy ?: AppNetPolicy.BYPASS,
                        preset = rule?.preset ?: ThrottlePreset.KB64,
                        customBytesPerSecond = rule?.customBytesPerSecond,
                    )
                }
                setState { copy(isLoading = false, allApps = sortApps(apps)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                setState {
                    copy(isLoading = false, statusMessage = context.getString(R.string.vpn_status_apps_load_error))
                }
            }
        }
    }

    private fun sortApps(apps: List<NetworkApp>): List<NetworkApp> =
        apps.sortedWith(compareBy<NetworkApp> { it.policy.sortOrder }.thenBy { it.label.lowercase() })

    private val AppNetPolicy.sortOrder: Int
        get() = when (this) {
            AppNetPolicy.BLOCK -> 0
            AppNetPolicy.THROTTLE -> 1
            AppNetPolicy.ALLOW -> 2
            AppNetPolicy.BYPASS -> SORT_ORDER_BYPASS
        }

    private fun eligibleApp(packageName: String): NetworkApp? {
        val app = currentState.allApps.firstOrNull { it.packageName == packageName }
        val problem = when {
            app == null -> R.string.vpn_status_app_unverified
            !app.blockEligible -> R.string.vpn_status_block_ineligible
            else -> null
        }
        problem?.let { setState { copy(statusMessage = context.getString(it)) } }
        return app.takeIf { problem == null }
    }

    private fun saveAppPolicy(packageName: String, policy: AppNetPolicy) {
        // Volver a BYPASS no exige que la app siga siendo elegible: siempre debe poder liberarse.
        if (policy != AppNetPolicy.BYPASS && eligibleApp(packageName) == null) return
        if (policy != AppNetPolicy.THROTTLE) {
            rateJobs.remove(packageName)?.cancel()
            setState { copy(rateDrafts = rateDrafts - packageName) }
        }
        editPolicies {
            val previous = policies.readAppNetRules()[packageName]
            if (policy == AppNetPolicy.BYPASS && previous?.customBytesPerSecond == null) {
                policies.removeRule(packageName)
            } else {
                policies.setRule(
                    AppNetRule(
                        packageName = packageName,
                        policy = policy,
                        preset = previous?.preset ?: ThrottlePreset.KB64,
                        customBytesPerSecond = previous?.customBytesPerSecond,
                    ),
                )
            }
        }
    }

    /** Guarda el límite tras una pausa corta para no escribir ni recargar el túnel en cada toque. */
    private fun setThrottleRate(packageName: String, kibPerSecond: Int) {
        if (eligibleApp(packageName) == null) return
        val kib = kibPerSecond.coerceIn(NetworkApp.MIN_RATE_KIB, NetworkApp.MAX_RATE_KIB)
        setState { copy(rateDrafts = rateDrafts + (packageName to kib)) }
        rateJobs.remove(packageName)?.cancel()
        rateJobs[packageName] = viewModelScope.launch {
            delay(RATE_DEBOUNCE_MS)
            val bytes = kib * NetworkApp.BYTES_PER_KIB
            val clearDraft = {
                setState { copy(rateDrafts = rateDrafts.filterNot { it.key == packageName && it.value == kib }) }
            }
            editPolicies(onFinished = clearDraft) {
                val preset = ThrottlePreset.entries.firstOrNull { it.bytesPerSecond == bytes } ?: ThrottlePreset.CUSTOM
                policies.setRule(AppNetRule(packageName, AppNetPolicy.THROTTLE, preset, bytes))
            }
        }
    }

    /**
     * Toda mutación pasa por [NetworkPolicyMutationLock]. Con el híbrido activo las reglas se
     * recargan en caliente (`ACTION_RELOAD_POLICIES`); con solo bloqueo se actualiza si cambia el conjunto bloqueado.
     */
    private fun editPolicies(onFinished: () -> Unit = {}, persist: suspend () -> Unit) {
        viewModelScope.launch(dispatchers.io) {
            policyMutation.withLock {
                val status = LoopbackVpnFirewallService.status.value
                val hybrid = status.running && status.forwardingSupported
                if (!hybrid && LoopbackVpnFirewallService.isTemporary(context)) {
                    onFinished()
                    setState { copy(statusMessage = context.getString(R.string.vpn_status_temp_session_active)) }
                    return@withLock
                }
                setState { copy(savingRules = true, statusMessage = null) }
                try {
                    val previousBlocked = policies.blockedPackages()
                    persist()
                    val rules = policies.readAppNetRules()
                    val blocked = rules.values.filter { it.policy == AppNetPolicy.BLOCK }
                        .mapTo(linkedSetOf()) { it.packageName }
                    LoopbackVpnFirewallService.saveBlocked(context, blocked)
                    val stillRunningBlock = status.running && !hybrid
                    when {
                        hybrid -> LoopbackVpnFirewallService.reloadHybridPolicies(context)
                        stillRunningBlock && blocked != previousBlocked ->
                            LoopbackVpnFirewallService.startOrUpdate(context, blocked)
                    }
                    val hasAnyCaptured = rules.values.any { it.policy != AppNetPolicy.BYPASS }
                    val saved = when {
                        hybrid && hasAnyCaptured -> R.string.vpn_status_rules_saved_hot
                        hybrid -> R.string.vpn_status_stopped
                        stillRunningBlock && blocked.isEmpty() -> R.string.vpn_status_stopped
                        stillRunningBlock -> R.string.vpn_status_rules_saved_block_active
                        else -> R.string.vpn_status_rules_saved_certified
                    }
                    setState { copy(statusMessage = context.getString(saved)) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    setState { copy(statusMessage = context.getString(R.string.vpn_status_rules_apply_error)) }
                } finally {
                    onFinished()
                    setState { copy(savingRules = false) }
                }
            }
        }
    }

    private companion object {
        const val RATE_DEBOUNCE_MS = 400L
        const val SORT_ORDER_BYPASS = 3
    }
}
