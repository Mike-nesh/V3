package com.thapp.gamebooster.engines.vpn.relay

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mandatory Android SDK bridge tracking the active validated non-VPN underlay network
 * and pushing network handle + MTU transitions into the Rust VPN engine.
 */
class UnderlayConnectivityMonitor(
    context: Context,
    private val binder: VerifiedUnderlaySocketBinder,
    private val onUnderlayChanged: (network: Network?, observedMtu: Int?, validated: Boolean) -> Unit,
) : Closeable {
    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)
    private val registered = AtomicBoolean(false)
    private val trackedNetworks = ConcurrentHashMap<Network, TrackedLink>()
    @Volatile private var lastPublished: PublishedUnderlay? = null

    private data class TrackedLink(
        val validated: Boolean = false,
        val mtu: Int? = null,
        val priority: Int = 0,
    )

    private data class PublishedUnderlay(
        val networkHandle: Long?,
        val mtu: Int?,
        val validated: Boolean,
    )

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val priority = transportPriority(caps)
            trackedNetworks.compute(network) { _, prev ->
                TrackedLink(
                    validated = validated,
                    mtu = prev?.mtu ?: readMtu(network),
                    priority = priority,
                )
            }
            publishBestUnderlay()
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            val mtu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                linkProperties.mtu.takeIf { it > 0 }
            } else {
                null
            }
            trackedNetworks.computeIfPresent(network) { _, prev ->
                prev.copy(mtu = mtu)
            }
            publishBestUnderlay()
        }

        override fun onLost(network: Network) {
            trackedNetworks.remove(network)
            publishBestUnderlay()
        }
    }

    /** Returns true only when network-change callbacks are registered successfully. */
    fun start(): Boolean {
        val cm = connectivityManager ?: return false
        if (!registered.compareAndSet(false, true)) return registered.get()
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val callbackRegistered = runCatching {
            cm.registerNetworkCallback(request, callback)
            true
        }.getOrDefault(false)
        if (!callbackRegistered) {
            registered.set(false)
            return false
        }
        seedFromActiveNetwork(cm)
        return true
    }

    override fun close() {
        if (!registered.compareAndSet(true, false)) return
        runCatching { connectivityManager?.unregisterNetworkCallback(callback) }
        trackedNetworks.clear()
        lastPublished = null
        binder.updateUnderlayNetwork(null)
    }

    fun pushCurrentUnderlay() {
        publishBestUnderlay(force = true)
    }

    private fun seedFromActiveNetwork(cm: ConnectivityManager) {
        val candidates = linkedSetOf<Network>()
        runCatching { cm.activeNetwork }.getOrNull()?.let { candidates.add(it) }
        @Suppress("DEPRECATION")
        runCatching { cm.allNetworks }.getOrNull()?.forEach { candidates.add(it) }
        for (net in candidates) {
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            trackedNetworks[net] = TrackedLink(
                validated = validated,
                mtu = readMtu(net),
                priority = transportPriority(caps),
            )
        }
        if (trackedNetworks.isNotEmpty()) {
            publishBestUnderlay(force = false)
        }
    }

    private fun readMtu(network: Network): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            connectivityManager?.getLinkProperties(network)?.mtu?.takeIf { it > 0 }
        }.getOrNull()
    }

    private fun publishBestUnderlay(force: Boolean = false) {
        val best = trackedNetworks.entries
            .sortedWith(
                compareByDescending<Map.Entry<Network, TrackedLink>> { it.value.validated }
                    .thenByDescending { it.value.priority },
            )
            .firstOrNull()
        val network = best?.key
        val link = best?.value
        val validated = link?.validated == true
        val snapshot = PublishedUnderlay(
            networkHandle = network?.networkHandle,
            mtu = link?.mtu,
            validated = validated,
        )
        binder.updateUnderlayNetwork(if (validated) network else null)
        if (!force && snapshot == lastPublished) return
        lastPublished = snapshot
        onUnderlayChanged(network, link?.mtu, validated)
    }

    private fun transportPriority(caps: NetworkCapabilities): Int = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> 3
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 2
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> 1
        else -> 0
    }
}
