package com.thapp.gamebooster.engines.vpn.relay

import android.net.Network
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.util.concurrent.atomic.AtomicReference

/**
 * Mandatory Android SDK bridge for outbound socket protection and physical underlay binding.
 * Invoked exclusively from Rust when creating a new protected socket (never per packet).
 */
class VerifiedUnderlaySocketBinder(
    private val service: VpnService,
) {
    private val activeUnderlay = AtomicReference<Network?>(null)

    fun updateUnderlayNetwork(network: Network?) {
        activeUnderlay.set(network)
    }

    fun currentUnderlayHandle(): Long? = activeUnderlay.get()?.networkHandle

    fun protectAndBind(rawFd: Int): Boolean {
        if (rawFd < 0) return false
        if (!service.protect(rawFd)) return false
        val network = activeUnderlay.get() ?: return true
        // VpnService.protect(rawFd) already guarantees loop-free routing over the physical underlay.
        // Treat explicit Network.bindSocket as best-effort so a transient bind error never kills
        // an already-protected outbound connection.
        runCatching {
            // ParcelFileDescriptor.fromFd duplicates rawFd so closing `dup` preserves Rust's fd
            // while keeping the kernel struct sock fwmark applied by Network.bindSocket.
            ParcelFileDescriptor.fromFd(rawFd).use { dup ->
                network.bindSocket(dup.fileDescriptor)
            }
        }
        return true
    }
}
