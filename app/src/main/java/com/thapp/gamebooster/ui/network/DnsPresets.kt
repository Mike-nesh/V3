package com.thapp.gamebooster.ui.network

import androidx.annotation.StringRes
import com.thapp.gamebooster.R

/** Proveedor de DNS privado (DoT) con su nombre de host y la etiqueta que se muestra. */
data class DnsPreset(val hostname: String, @param:StringRes val labelResource: Int)

/** Presets rápidos de DNS privado; los usan la pestaña DNS de Red y los perfiles de juego. */
object DnsPresets {
    val all: List<DnsPreset> = listOf(
        DnsPreset("one.one.one.one", R.string.catalog_cloudflare_145),
        DnsPreset("dns.quad9.net", R.string.catalog_quad9_147),
        DnsPreset("dns.adguard-dns.com", R.string.net_dns_preset_adguard),
        DnsPreset("dns.google", R.string.catalog_google_146),
    )
}
