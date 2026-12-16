package com.thapp.gamebooster.ui.network

import androidx.annotation.StringRes
import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.core.net.AppNetPolicy
import com.thapp.gamebooster.core.net.ThrottlePreset
import com.thapp.gamebooster.domain.models.compat.FeatureAvailability
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.engines.dns.PrivateDnsMode
import com.thapp.gamebooster.engines.dns.PrivateDnsPlan
import com.thapp.gamebooster.engines.dns.PrivateDnsState as ObservedPrivateDnsState
import com.thapp.gamebooster.engines.vpn.policy.HybridCertificationState
import com.thapp.gamebooster.infrastructure.system_apis.VpnFirewallStatus

enum class NetworkAppTab { USER, SYSTEM }

/** Pestañas de la pantalla Red. */
enum class NetworkTab { FIREWALL, APPS, DNS }

enum class NetworkMode { BLOCK_ONLY, HYBRID }

enum class AppPolicyFilter(@param:StringRes val labelRes: Int) {
    ALL(com.thapp.gamebooster.R.string.diagnostic_all),
    BLOCKED(com.thapp.gamebooster.R.string.p6_vpn_filter_blocked),
    THROTTLED(com.thapp.gamebooster.R.string.p6_vpn_filter_throttled),
    ALLOWED(com.thapp.gamebooster.R.string.vpn_hybrid_mode_allow),
    BYPASS(com.thapp.gamebooster.R.string.vpn_hybrid_mode_bypass),
}

data class NetworkApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val blockEligible: Boolean = false,
    val sharedUidPackageCount: Int = 1,
    val policy: AppNetPolicy = AppNetPolicy.BYPASS,
    val preset: ThrottlePreset = ThrottlePreset.KB64,
    val customBytesPerSecond: Int? = null,
) {
    val isBlocked: Boolean get() = policy == AppNetPolicy.BLOCK

    /** Límite vigente en KiB/s: el del preset, o el personalizado, o el valor por defecto. */
    val rateKibPerSecond: Int
        get() = (preset.bytesPerSecond ?: customBytesPerSecond ?: DEFAULT_RATE_BYTES) / BYTES_PER_KIB

    companion object {
        const val BYTES_PER_KIB = 1_024
        const val DEFAULT_RATE_BYTES = 64 * BYTES_PER_KIB
        const val MIN_RATE_KIB = 16
        const val MAX_RATE_KIB = 16 * 1_024
        const val RATE_STEP_KIB = 16
    }
}

object NetworkContract {
    data class LiveTraffic(
        val activeTcpConnections: Int = 0,
        val activeUdpFlows: Int = 0,
        val dnsCacheHits: Long = 0L,
        val dnsBlockedDomains: Long = 0L,
        val shapedUploadBytes: Long = 0L,
        val shapedDownloadBytes: Long = 0L,
        val limitedUidCount: Int = 0,
        val refusedConnections: Long = 0L,
        val droppedPackets: Long = 0L,
        val inspectedBytes: Long = 0L,
        val ipv4Packets: Long = 0L,
        val ipv6Packets: Long = 0L,
    )

    data class SessionState(
        val selectedTab: NetworkTab = NetworkTab.FIREWALL,
        val selectedMode: NetworkMode = NetworkMode.BLOCK_ONLY,
        val vpnActive: Boolean = false,
        val liveBlockedCount: Int = 0,
        val liveCapturedCount: Int = 0,
        val forwardingAvailable: Boolean = false,
        val bandwidthShapingAvailable: Boolean = false,
        /** `null` mientras no se haya evaluado la certificación híbrida en esta sesión. */
        val certification: HybridCertificationState? = null,
        val isGameSessionActive: Boolean = false,
        val vpnPermissionGranted: Boolean? = null,
        val statusMessage: String? = null,
        val thirdPartyVpnWarning: String? = null,
    ) : UiState {
        val hybridCertified: Boolean? get() = certification?.certified
        val hybridRunning: Boolean get() = vpnActive && forwardingAvailable

        /** Modo que se muestra seleccionado: el que corre si hay VPN activa, si no el elegido. */
        val effectiveMode: NetworkMode
            get() = when {
                !vpnActive -> selectedMode
                forwardingAvailable -> NetworkMode.HYBRID
                else -> NetworkMode.BLOCK_ONLY
            }
    }

    data class AppsState(
        val isLoading: Boolean = true,
        val savingRules: Boolean = false,
        val selectedTab: NetworkAppTab = NetworkAppTab.USER,
        val searchQuery: String = "",
        val filter: AppPolicyFilter = AppPolicyFilter.ALL,
        val allApps: List<NetworkApp> = emptyList(),
        /** Límites (KiB/s) pulsados en el stepper y aún no guardados; evita perder toques rápidos. */
        val rateDrafts: Map<String, Int> = emptyMap(),
        val statusMessage: String? = null,
    ) : UiState {
        val displayedApps: List<NetworkApp>
            get() {
                val wantSystem = selectedTab == NetworkAppTab.SYSTEM
                val query = searchQuery.trim()
                return allApps.filter { app ->
                    val filterMatches = when (filter) {
                        AppPolicyFilter.ALL -> true
                        AppPolicyFilter.BLOCKED -> app.policy == AppNetPolicy.BLOCK
                        AppPolicyFilter.THROTTLED -> app.policy == AppNetPolicy.THROTTLE
                        AppPolicyFilter.ALLOWED -> app.policy == AppNetPolicy.ALLOW
                        AppPolicyFilter.BYPASS -> app.policy == AppNetPolicy.BYPASS
                    }
                    app.isSystem == wantSystem && filterMatches &&
                        (query.isEmpty() || app.label.contains(query, true) || app.packageName.contains(query, true))
                }
            }

        val requestedAllowCount: Int get() = allApps.count { it.policy == AppNetPolicy.ALLOW }
        val requestedThrottleCount: Int get() = allApps.count { it.policy == AppNetPolicy.THROTTLE }
        val requestedBlockCount: Int get() = allApps.count { it.policy == AppNetPolicy.BLOCK }
        val configuredCapturedCount: Int get() = allApps.count { it.policy != AppNetPolicy.BYPASS }
        val hasAnyHybridRule: Boolean get() = configuredCapturedCount > 0
        val requiresHybridTransport: Boolean
            get() = requestedAllowCount > 0 || requestedThrottleCount > 0
    }

    data class PrivateDnsState(
        val localEnabled: Boolean = false,
        val localDomains: List<String> = emptyList(),
        val localInput: String = "",
        val localInputError: Boolean = false,
        val localSaving: Boolean = false,
        val localFeedback: String? = null,
        val supportedByAndroid: Boolean = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P,
        val observed: ObservedPrivateDnsState? = null,
        val feature: FeatureAvailability? = null,
        val targetMode: PrivateDnsMode = PrivateDnsMode.OPPORTUNISTIC,
        val hostnameDraft: String = DnsPresets.all.first().hostname,
        /** `true` si el usuario eligió "Personalizado" o escribió el host a mano. */
        val customHostname: Boolean = false,
        val lastPlan: PrivateDnsPlan? = null,
        val systemBusy: Boolean = false,
        val systemFeedback: String? = null,
        val systemFeedbackSuccess: Boolean = false,
    ) : UiState {
        val canApplyDirectly: Boolean
            get() = supportedByAndroid && feature?.support == FeatureSupport.SUPPORTED

        /** Preset que coincide con el host elegido; `null` si es personalizado. */
        val selectedPreset: DnsPreset?
            get() = if (customHostname) null else DnsPresets.all.firstOrNull { it.hostname.equals(hostnameDraft, true) }
    }

    data class State(
        val session: SessionState = SessionState(),
        val apps: AppsState = AppsState(),
        val privateDns: PrivateDnsState = PrivateDnsState(),
    ) : UiState

    sealed interface Intent : UiIntent {
        data object RefreshStatus : Intent
        data class SelectNetworkTab(val tab: NetworkTab) : Intent
        data class SelectMode(val mode: NetworkMode) : Intent
        data class ToggleMasterVpn(val enable: Boolean) : Intent
        data object RequestVpnPermission : Intent
        data object OnVpnPermissionGranted : Intent
        data object OnVpnPermissionDenied : Intent

        data object RefreshApps : Intent
        data class SelectTab(val tab: NetworkAppTab) : Intent
        data class UpdateSearch(val query: String) : Intent
        data class SelectFilter(val filter: AppPolicyFilter) : Intent
        data class SetAppPolicy(val packageName: String, val policy: AppNetPolicy) : Intent
        data class SetThrottleRate(val packageName: String, val kibPerSecond: Int) : Intent
        data object ClearAllBlocks : Intent

        data class SetLocalDnsEnabled(val enabled: Boolean) : Intent
        data class UpdateLocalDnsInput(val input: String) : Intent
        data object AddLocalDnsDomain : Intent
        data class RemoveLocalDnsDomain(val domain: String) : Intent
        data object RefreshPrivateDns : Intent
        data class SelectPrivateDnsMode(val mode: PrivateDnsMode) : Intent
        data class UpdatePrivateDnsHostname(val hostname: String) : Intent

        /** `null` selecciona "Personalizado". */
        data class SelectDnsPreset(val preset: DnsPreset?) : Intent
        data object ApplyPrivateDns : Intent
        data object RestorePrivateDns : Intent
    }

    sealed interface Effect : UiEffect {
        data object RequestVpnPermission : Effect
    }
}

/** Contadores en vivo del motor Rust; se publican aparte para no recomponer la lista de apps. */
internal fun VpnFirewallStatus.toLiveTraffic() = NetworkContract.LiveTraffic(
    activeTcpConnections = activeTcpConnections,
    activeUdpFlows = activeUdpFlows,
    dnsCacheHits = dnsCacheHits,
    dnsBlockedDomains = dnsBlockedDomains,
    shapedUploadBytes = shapedUploadBytes,
    shapedDownloadBytes = shapedDownloadBytes,
    limitedUidCount = limitedUidCount,
    refusedConnections = refusedConnections,
    droppedPackets = droppedPackets,
    inspectedBytes = inspectedBytes,
    ipv4Packets = ipv4Packets,
    ipv6Packets = ipv6Packets,
)
