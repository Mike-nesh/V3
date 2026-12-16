package com.thapp.gamebooster.presentation

import java.util.Locale

/** Intent extra that carries an [ExternalDestination] name from notifications, tiles and services into the UI. */
const val EXTRA_DESTINATION = "gamebooster.destination"

/**
 * Extra key written before the UI rebuild. Only the receiving activity reads it, so PendingIntents
 * created by an older build that are still alive in the system keep resolving to the right screen.
 */
const val LEGACY_EXTRA_DESTINATION = "com.thapp.gamebooster.extra.DESTINATION"

/** Screens that non-UI code (services, notifications, tile) may ask the app to open. */
enum class ExternalDestination {
    HOME,
    GAMES,
    NETWORK,
    SYSTEM,
    MONITOR,
    ADB,
    PERMISSIONS,
    SETTINGS,
    ;

    companion object {
        private val legacyAliases: Map<String, ExternalDestination> = mapOf(
            "TOOLS" to SYSTEM,
            "MONITORING" to MONITOR,
        )

        /** Accepts current names and the legacy ones (`TOOLS`, `MONITORING`), case-insensitively. */
        fun fromExternalValue(value: String?): ExternalDestination? {
            val key = value?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
            return legacyAliases[key] ?: entries.firstOrNull { it.name == key }
        }
    }
}
