package com.thapp.gamebooster.ui.network

import android.content.Context
import android.os.Build
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.engine.CompatibilityEngine
import com.thapp.gamebooster.compat.engine.CompatibilityInvalidations
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.core.net.DnsDomainRules
import com.thapp.gamebooster.domain.models.compat.FeatureId
import com.thapp.gamebooster.engines.dns.DnsEngine
import com.thapp.gamebooster.engines.dns.PrivateDnsApplyResult
import com.thapp.gamebooster.engines.dns.PrivateDnsMode
import com.thapp.gamebooster.engines.vpn.dns.DnsPrivacyPolicyRepository
import com.thapp.gamebooster.infrastructure.system_apis.LoopbackVpnFirewallService
import com.thapp.gamebooster.privileged.PrivilegedExecutor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@HiltViewModel
@Suppress("LongParameterList")
class PrivateDnsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dnsEngine: DnsEngine,
    private val policies: DnsPrivacyPolicyRepository,
    private val privilegedExecutor: PrivilegedExecutor,
    policyLock: NetworkPolicyMutationLock,
    private val compatibilityEngine: CompatibilityEngine,
    private val invalidations: CompatibilityInvalidations,
    private val dispatchers: DispatcherProvider,
) : MviViewModel<NetworkContract.PrivateDnsState, NetworkContract.Intent, NetworkContract.Effect>(
    NetworkContract.PrivateDnsState(),
) {
    private val localMutation = policyLock.mutex
    private val systemMutation = Mutex()
    private val initializedDraft = AtomicBoolean(false)

    init {
        observeLocalDns()
        refreshPrivateDns()
        viewModelScope.launch {
            invalidations.events().collect { refreshPrivateDns() }
        }
    }

    override fun onIntent(intent: NetworkContract.Intent) {
        when (intent) {
            is NetworkContract.Intent.SetLocalDnsEnabled -> saveLocalDns { rules -> intent.enabled to rules.blocked }
            is NetworkContract.Intent.UpdateLocalDnsInput -> setState {
                copy(localInput = intent.input.take(MAX_DOMAIN_INPUT), localInputError = false, localFeedback = null)
            }
            NetworkContract.Intent.AddLocalDnsDomain -> addLocalDomain()
            is NetworkContract.Intent.RemoveLocalDnsDomain ->
                saveLocalDns { rules -> rules.active to (rules.blocked - intent.domain) }
            NetworkContract.Intent.RefreshPrivateDns -> refreshPrivateDns()
            is NetworkContract.Intent.SelectPrivateDnsMode -> {
                if (intent.mode != PrivateDnsMode.UNKNOWN) {
                    setState { copy(targetMode = intent.mode, systemFeedback = null) }
                }
            }
            is NetworkContract.Intent.UpdatePrivateDnsHostname -> setState {
                copy(
                    targetMode = PrivateDnsMode.HOSTNAME,
                    hostnameDraft = intent.hostname.trim(),
                    customHostname = true,
                    systemFeedback = null,
                )
            }
            is NetworkContract.Intent.SelectDnsPreset -> setState {
                copy(
                    targetMode = PrivateDnsMode.HOSTNAME,
                    hostnameDraft = intent.preset?.hostname ?: hostnameDraft,
                    customHostname = intent.preset == null,
                    systemFeedback = null,
                )
            }
            NetworkContract.Intent.ApplyPrivateDns -> applyPrivateDns()
            NetworkContract.Intent.RestorePrivateDns -> restorePrivateDns()
            else -> Unit
        }
    }

    private fun observeLocalDns() {
        viewModelScope.launch(dispatchers.io) {
            try {
                policies.policies.collectLatest { rules ->
                    setState { copy(localEnabled = rules.active, localDomains = rules.blocked.sorted()) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                setState { copy(localFeedback = context.getString(R.string.vpn_status_dns_read_error)) }
            }
        }
    }

    private fun addLocalDomain() {
        val raw = currentState.localInput.trim().substringAfter("://").substringBefore('/')
        val domain = runCatching { DnsDomainRules.normalize(raw) }.getOrNull()
        val known = currentState.localDomains
        when {
            raw.isEmpty() -> Unit
            domain == null -> setState { copy(localInputError = true) }
            domain in known -> setState {
                copy(localInput = "", localFeedback = context.getString(R.string.net_dns_domain_exists))
            }
            known.size >= DnsDomainRules.MAX_DOMAINS -> setState {
                copy(localFeedback = context.getString(R.string.net_dns_limit_reached, DnsDomainRules.MAX_DOMAINS))
            }
            else -> saveLocalDns(
                afterSave = { setState { copy(localInput = "") } },
                transform = { rules ->
                    if (domain in rules.blocked || rules.blocked.size >= DnsDomainRules.MAX_DOMAINS) {
                        rules.active to rules.blocked
                    } else {
                        rules.active to (rules.blocked + domain)
                    }
                },
            )
        }
    }

    /** Guarda al instante bajo [NetworkPolicyMutationLock] leyendo el estado vigente dentro del lock. */
    private fun saveLocalDns(
        afterSave: () -> Unit = {},
        transform: (DnsDomainRules) -> Pair<Boolean, Set<String>>,
    ) {
        viewModelScope.launch(dispatchers.io) {
            localMutation.withLock {
                setState { copy(localSaving = true, localFeedback = null) }
                try {
                    val (enabled, domains) = transform(policies.readDnsDomainRules())
                    policies.replace(enabledByUser = enabled, suffixes = domains)
                    val hybrid = LoopbackVpnFirewallService.status.value.let { it.running && it.forwardingSupported }
                    if (hybrid) LoopbackVpnFirewallService.reloadHybridDns(context)
                    afterSave()
                    val live = hybrid && enabled && domains.isNotEmpty()
                    val saved = if (live) R.string.vpn_status_dns_saved_active
                    else R.string.vpn_status_dns_saved_certified
                    setState { copy(localFeedback = context.getString(saved)) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    setState { copy(localFeedback = context.getString(R.string.vpn_status_dns_save_error)) }
                } finally {
                    setState { copy(localSaving = false) }
                }
            }
        }
    }

    fun refreshPrivateDns() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        viewModelScope.launch(dispatchers.io) {
            val observed = dnsEngine.readState()
            val feature = runCatching {
                val features = compatibilityEngine.evaluateCompatibility().oemCompatibility.supportedFeatures
                features[FeatureId.PRIVATE_DNS_CONTROL]
            }.getOrNull()
            val first = initializedDraft.compareAndSet(false, true)
            val seen = observed.specifier?.takeIf { first && it.isNotBlank() }
            val seenIsCustom = seen != null && DnsPresets.all.none { it.hostname.equals(seen, true) }
            setState {
                val mode = if (first && observed.mode != PrivateDnsMode.UNKNOWN) observed.mode else targetMode
                copy(
                    observed = observed,
                    feature = feature,
                    targetMode = mode,
                    hostnameDraft = seen ?: hostnameDraft,
                    customHostname = customHostname || seenIsCustom,
                )
            }
        }
    }

    private fun applyPrivateDns() {
        val snapshot = currentState
        if (snapshot.systemBusy || !snapshot.canApplyDirectly) return
        runSystemChange(isRestore = false) {
            when (val planned = dnsEngine.plan(snapshot.targetMode, snapshot.hostnameDraft)) {
                is PrivateDnsApplyResult.Applied -> dnsEngine.applyPrivateDns(privilegedExecutor, planned.plan)
                else -> planned
            }
        }
    }

    private fun restorePrivateDns() {
        val plan = currentState.lastPlan ?: return
        if (currentState.systemBusy) return
        runSystemChange(isRestore = true) { dnsEngine.restore(privilegedExecutor, plan) }
    }

    private fun runSystemChange(isRestore: Boolean, change: suspend () -> PrivateDnsApplyResult) {
        viewModelScope.launch(dispatchers.io) {
            systemMutation.withLock {
                setState { copy(systemBusy = true, systemFeedback = null) }
                try {
                    handleSystemOutcome(change(), isRestore)
                } finally {
                    setState { copy(systemBusy = false) }
                }
            }
        }
    }

    private fun handleSystemOutcome(result: PrivateDnsApplyResult, isRestore: Boolean) {
        val refreshed = dnsEngine.readState()
        val fail: (String) -> Unit = { message ->
            setState { copy(observed = refreshed, systemFeedback = message, systemFeedbackSuccess = false) }
        }
        when (result) {
            is PrivateDnsApplyResult.Applied -> setState {
                val verifiedHost = result.verified.specifier
                val isCustom = verifiedHost != null && DnsPresets.all.none { it.hostname.equals(verifiedHost, true) }
                copy(
                    observed = result.verified,
                    lastPlan = if (isRestore) null else result.plan,
                    targetMode = result.verified.mode.takeIf { it != PrivateDnsMode.UNKNOWN } ?: targetMode,
                    hostnameDraft = verifiedHost ?: hostnameDraft,
                    customHostname = if (verifiedHost != null) isCustom else false,
                    systemFeedback = context.getString(
                        if (isRestore) R.string.p6_dns_restored_ok else R.string.p6_dns_applied_ok,
                        result.verified.describe(context),
                    ),
                    systemFeedbackSuccess = true,
                )
            }
            is PrivateDnsApplyResult.Rejected -> fail(result.reason)
            is PrivateDnsApplyResult.ShellUnavailable -> fail(result.reason)
            is PrivateDnsApplyResult.CommandFailed ->
                fail(result.output.stderr.ifBlank { context.getString(R.string.p6_dns_apply_failed) })
            is PrivateDnsApplyResult.VerificationFailed ->
                fail(context.getString(R.string.p6_dns_verify_failed))
        }
    }
}

private const val MAX_DOMAIN_INPUT = 300
