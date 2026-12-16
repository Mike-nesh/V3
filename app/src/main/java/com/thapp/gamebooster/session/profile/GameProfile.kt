package com.thapp.gamebooster.session.profile

import com.thapp.gamebooster.infrastructure.persistence.NativePersistenceBridge
import com.thapp.gamebooster.infrastructure.persistence.NativeProfileRecord

data class GameProfile(
    val packageName: String,
    val displayName: String,
    val targetFps: Int?,
    val preferredRefreshRateHz: Float?,
    val preferredResolution: String?,
    val thermalMode: ThermalMode,
    val preferredDns: String?,
    val doNotDisturbEnabled: Boolean,
    val gameMode: GameMode = GameMode.PERFORMANCE,
) {
    enum class GameMode(val systemValue: Int) { PERFORMANCE(2), BATTERY(3) }

    enum class ThermalMode {
        SYSTEM_DEFAULT,
        BALANCED,
        PERFORMANCE,
    }
}

internal fun GameProfile.toNativeRecord(): NativeProfileRecord = NativeProfileRecord(
    packageName = packageName,
    displayName = displayName,
    targetFps = targetFps,
    preferredRefreshRateHz = preferredRefreshRateHz,
    preferredResolution = preferredResolution,
    thermalMode = when (thermalMode) {
        GameProfile.ThermalMode.SYSTEM_DEFAULT -> NativePersistenceBridge.THERMAL_SYSTEM_DEFAULT
        GameProfile.ThermalMode.BALANCED -> NativePersistenceBridge.THERMAL_BALANCED
        GameProfile.ThermalMode.PERFORMANCE -> NativePersistenceBridge.THERMAL_PERFORMANCE
    },
    preferredDns = preferredDns,
    doNotDisturbEnabled = doNotDisturbEnabled,
    gameMode = gameMode.systemValue,
)

internal fun NativeProfileRecord.toGameProfile(): GameProfile = GameProfile(
    packageName = packageName,
    displayName = displayName,
    targetFps = targetFps,
    preferredRefreshRateHz = preferredRefreshRateHz,
    preferredResolution = preferredResolution,
    thermalMode = when (thermalMode) {
        NativePersistenceBridge.THERMAL_SYSTEM_DEFAULT -> GameProfile.ThermalMode.SYSTEM_DEFAULT
        NativePersistenceBridge.THERMAL_BALANCED -> GameProfile.ThermalMode.BALANCED
        NativePersistenceBridge.THERMAL_PERFORMANCE -> GameProfile.ThermalMode.PERFORMANCE
        else -> throw IllegalArgumentException("Unknown thermal mode ordinal: $thermalMode")
    },
    preferredDns = preferredDns,
    doNotDisturbEnabled = doNotDisturbEnabled,
    gameMode = when (gameMode) {
        GameProfile.GameMode.PERFORMANCE.systemValue -> GameProfile.GameMode.PERFORMANCE
        GameProfile.GameMode.BATTERY.systemValue -> GameProfile.GameMode.BATTERY
        else -> throw IllegalArgumentException("Unknown game mode value: $gameMode")
    },
)
