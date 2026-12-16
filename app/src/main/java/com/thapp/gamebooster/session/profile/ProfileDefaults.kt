package com.thapp.gamebooster.session.profile

object ProfileDefaults {
    fun createDefaultProfile(
        packageName: String,
        displayName: String,
    ): GameProfile = GameProfile(
        packageName = packageName,
        displayName = displayName,
        targetFps = null,
        preferredRefreshRateHz = null,
        preferredResolution = null,
        thermalMode = GameProfile.ThermalMode.BALANCED,
        preferredDns = null,
        doNotDisturbEnabled = false,
    )
}
