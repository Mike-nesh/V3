package com.thapp.gamebooster.engines.vpn.policy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.thapp.gamebooster.core.net.PathMtuPolicy
import com.thapp.gamebooster.engines.vpn.relay.NativeVpnCore
import com.thapp.gamebooster.engines.vpn.relay.PhysicalUnderlayMtu
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class HybridCertificationState(
    val certified: Boolean,
    val verifierReady: Boolean,
    val underlayReady: Boolean,
)

/**
 * Certifica que el modo hibrido puede arrancar: motor nativo (Rust) cargado,
 * resolucion de propietario de conexiones disponible y una red fisica validada.
 * El plano de datos y el reenvio viven en Rust; aqui ya no hay verificador JVM.
 */
@Singleton
class HybridVpnRuntimeCertification @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ownerResolver: ConnectionOwnerResolver,
) {
    fun evaluateHybridCertification(): HybridCertificationState {
        val verifierReady = NativeVpnCore.isAvailable &&
            hasOwnPackage() &&
            ownerResolver.canResolveOwners()
        val underlayReady = hasValidatedPhysicalUnderlay()
        return HybridCertificationState(
            certified = verifierReady && underlayReady,
            verifierReady = verifierReady,
            underlayReady = underlayReady,
        )
    }

    private fun hasOwnPackage(): Boolean = try {
        context.packageManager.getPackagesForUid(android.os.Process.myUid())?.isNotEmpty() == true
    } catch (_: SecurityException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    private fun hasValidatedPhysicalUnderlay(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val networks = buildList {
            cm.activeNetwork?.let(::add)
            @Suppress("DEPRECATION")
            cm.allNetworks.forEach { if (it !in this) add(it) }
        }
        return networks.any { network ->
            val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                ?: return@any false
            val props = runCatching { cm.getLinkProperties(network) }.getOrNull()
                ?: return@any false
            val mtu = PhysicalUnderlayMtu.read(props) ?: PathMtuPolicy.IPV6_MIN_MTU
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                PathMtuPolicy.safeTunMtu(mtu, ipv6Required = true) != null
        }
    }
}
