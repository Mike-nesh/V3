package com.thapp.gamebooster.compat.oem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri
import java.util.Locale

/** Vendor families that ship a dedicated autostart / background manager. UI-independent on purpose. */
enum class OemBackgroundVendor { XIAOMI, OPPO, SAMSUNG, HUAWEI, VIVO, OTHER }

object OemBackgroundGuide {
    private val BACKGROUND_GUIDE_KEYWORDS = listOf(
        "redmagic", "red magic", "nubia",
        "samsung", "xiaomi", "redmi", "poco",
        "oppo", "realme", "oneplus",
        "huawei", "honor", "vivo", "iqoo",
    )

    fun needsBackgroundGuide(): Boolean {
        val key = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase(Locale.ROOT)
        return BACKGROUND_GUIDE_KEYWORDS.any { it in key }
    }

    private fun candidates(vendor: OemBackgroundVendor): List<Pair<String, String>> = when (vendor) {
        OemBackgroundVendor.XIAOMI -> listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        OemBackgroundVendor.OPPO -> listOf(
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
        )
        OemBackgroundVendor.SAMSUNG -> listOf(
            "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
        )
        OemBackgroundVendor.HUAWEI -> listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        )
        OemBackgroundVendor.VIVO -> listOf(
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
        )
        else -> emptyList()
    }

    @Suppress("ReturnCount")
    fun openOemBackgroundSettings(context: Context, vendor: OemBackgroundVendor): Boolean {
        for ((pkg, cls) in candidates(vendor)) {
            if (tryStart(context, Intent().setComponent(ComponentName(pkg, cls)))) return true
        }
        return openBatteryOptimizationExemption(context)
    }

    @android.annotation.SuppressLint("BatteryLife")
    @Suppress("ReturnCount")
    fun openBatteryOptimizationExemption(context: Context): Boolean {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            "package:${context.packageName}".toUri(),
        )
        if (tryStart(context, direct)) return true
        if (tryStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return true
        return tryStart(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()),
        )
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: Exception) {
        false
    }
}
