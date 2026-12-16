package com.thapp.gamebooster.ui.games.profile

import com.thapp.gamebooster.core.mvi.UiEffect
import com.thapp.gamebooster.core.mvi.UiIntent
import com.thapp.gamebooster.core.mvi.UiState
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.session.profile.GameProfile
import com.thapp.gamebooster.session.profile.createDefaultGameProfile

const val PROFILE_FPS_MIN = 30
const val PROFILE_FPS_MAX = 240

/** `catalogKey` es la clave que entiende `CatalogPresets.configureCatalogPreset`. */
enum class ProfilePreset(val catalogKey: String) {
    BALANCED("equilibrado"),
    COMPETITIVE("competitivo"),
    SAVER("ahorro"),
}

enum class VpnPolicyChoice { BYPASS, PRIORITY, NORMAL }

data class OptionSupport(val support: FeatureSupport, val reason: String) {
    val allowsSelection: Boolean
        get() = support != FeatureSupport.NOT_SUPPORTED && support != FeatureSupport.OEM_ONLY
}

fun OptionSupport?.isSelectable(): Boolean = this == null || allowsSelection

data class ProfileCapabilities(
    val gameMode: OptionSupport,
    val refresh: OptionSupport,
    val resolution: OptionSupport,
    val dns: OptionSupport,
    val dnd: OptionSupport,
    val refreshRatesHz: List<Float>?,
)

/** El preset se deduce del perfil guardado: no hay un campo propio en `GameProfile`. */
fun GameProfile.preset(): ProfilePreset = when {
    gameMode == GameProfile.GameMode.BATTERY -> ProfilePreset.SAVER
    thermalMode == GameProfile.ThermalMode.PERFORMANCE -> ProfilePreset.COMPETITIVE
    else -> ProfilePreset.BALANCED
}

object GameProfileContract {

    data class State(
        val profile: GameProfile = createDefaultGameProfile(),
        val capabilities: ProfileCapabilities? = null,
        val autoShield: Boolean = false,
        val vpnPolicy: VpnPolicyChoice = VpnPolicyChoice.BYPASS,
        val vpnCustomRule: Boolean = false,
        val statusMessage: String? = null,
        val storageError: String? = null,
        val showRecoveryConfirmation: Boolean = false,
    ) : UiState {
        val isTemplate: Boolean get() = profile.packageName == DEFAULT_PROFILE_PACKAGE_NAME
    }

    sealed interface Intent : UiIntent {
        data class ApplyPreset(val preset: ProfilePreset) : Intent
        data class SetTargetFps(val fps: Int?) : Intent
        data class SetRefreshRate(val hz: Float?) : Intent
        data class SetResolutionScale(val percent: Int?) : Intent
        data class SetDnd(val enabled: Boolean) : Intent
        data class SetPriority(val mode: GameProfile.ThermalMode) : Intent
        data class SetAutoShield(val enabled: Boolean) : Intent
        data class SetVpnPolicy(val choice: VpnPolicyChoice) : Intent
        data class SetDns(val hostname: String?) : Intent
        data object ResetToDefault : Intent
        data object RequestStorageRecovery : Intent
        data object CancelStorageRecovery : Intent
        data object ConfirmStorageRecovery : Intent
    }

    sealed interface Effect : UiEffect
}
