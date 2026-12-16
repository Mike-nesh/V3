package com.thapp.gamebooster.engines.vpn.policy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.thapp.gamebooster.engines.vpn.relay.NativeVpnCore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class HybridCertificationState(
    val certified: Boolean,
    val verifierReady: Boolean,
    val underlayReady: Boolean,
)

@Singleton
class HybridVpnRuntimeCertification @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun evaluateHybridCertification(): HybridCertificationState {
        val verifierReady = NativeVpnCore.isAvailable
        val underlayReady = hasValidatedPhysicalUnderlay(context)
        return HybridCertificationState(
            certified = verifierReady && underlayReady,
            verifierReady = verifierReady,
            underlayReady = underlayReady,
        )
    }

    private fun hasValidatedPhysicalUnderlay(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = runCatching { cm.activeNetwork }.getOrNull() ?: return false
        val caps = runCatching { cm.getNetworkCapabilities(active) }.getOrNull() ?: return false
        return !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
