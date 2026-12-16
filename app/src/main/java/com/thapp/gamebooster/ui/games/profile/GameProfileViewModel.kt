package com.thapp.gamebooster.ui.games.profile

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.compat.engine.CompatibilityEngine
import com.thapp.gamebooster.compat.report.CompatibilityReport
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.core.net.AppNetPolicy
import com.thapp.gamebooster.core.net.AppNetRule
import com.thapp.gamebooster.core.result.OperationReport
import com.thapp.gamebooster.domain.models.compat.FeatureId
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.engines.vpn.policy.AppNetPolicyRepository
import com.thapp.gamebooster.engines.vpn.policy.GameTrafficQosController
import com.thapp.gamebooster.session.extras.GameSessionExtras
import com.thapp.gamebooster.session.profile.ActiveProfileBus
import com.thapp.gamebooster.session.profile.CatalogPresets
import com.thapp.gamebooster.session.profile.DEFAULT_PROFILE_PACKAGE_NAME
import com.thapp.gamebooster.session.profile.GameProfile
import com.thapp.gamebooster.session.profile.GameProfileRepository
import com.thapp.gamebooster.session.profile.createDefaultGameProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val DEFAULT_MAX_HZ = 120

@HiltViewModel
@Suppress("LongParameterList", "TooManyFunctions")
class GameProfileViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: GameProfileRepository,
    private val compatibility: CompatibilityEngine,
    private val extras: GameSessionExtras,
    private val netPolicies: AppNetPolicyRepository,
    private val qos: GameTrafficQosController,
) : MviViewModel<GameProfileContract.State, GameProfileContract.Intent, GameProfileContract.Effect>(
    initialState = GameProfileContract.State(profile = ActiveProfileBus.selectedProfile.value),
) {
    private val edits = Channel<GameProfileContract.Intent>(Channel.UNLIMITED)

    init {
        setState { copy(storageError = repository.storageError()) }
        viewModelScope.launch(Dispatchers.IO) { for (intent in edits) handleSafely(intent) }
        viewModelScope.launch(Dispatchers.IO) {
            val report = runCatching { compatibility.evaluateCompatibility() }.getOrNull()
            setState { copy(capabilities = report?.toCapabilities(), autoShield = extras.autoShieldEnabled) }
        }
        viewModelScope.launch(Dispatchers.IO) {
            ActiveProfileBus.selectedProfile.collectLatest { profile ->
                setState { copy(profile = profile) }
                refreshVpnPolicy(profile.packageName)
            }
        }
    }

    override fun onIntent(intent: GameProfileContract.Intent) {
        edits.trySend(intent)
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun handleSafely(intent: GameProfileContract.Intent) {
        try {
            handle(intent)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            setState { copy(statusMessage = error.message ?: context.getString(R.string.profile_vpn_failed)) }
        }
    }

    private suspend fun handle(intent: GameProfileContract.Intent) {
        val profile = currentState.profile
        when (intent) {
            is GameProfileContract.Intent.ApplyPreset -> applyPreset(profile, intent.preset)
            is GameProfileContract.Intent.SetTargetFps -> update { copy(targetFps = intent.fps) }
            is GameProfileContract.Intent.SetRefreshRate -> update { copy(preferredRefreshRateHz = intent.hz) }
            is GameProfileContract.Intent.SetResolutionScale ->
                update { copy(preferredResolution = intent.percent?.let { "$it%" }) }
            is GameProfileContract.Intent.SetDnd -> update { copy(doNotDisturbEnabled = intent.enabled) }
            is GameProfileContract.Intent.SetPriority -> update { copy(thermalMode = intent.mode) }
            is GameProfileContract.Intent.SetDns -> update { copy(preferredDns = intent.hostname) }
            is GameProfileContract.Intent.SetAutoShield -> {
                extras.autoShieldEnabled = intent.enabled
                setState { copy(autoShield = intent.enabled) }
            }
            is GameProfileContract.Intent.SetVpnPolicy -> setVpnPolicy(profile.packageName, intent.choice)
            GameProfileContract.Intent.ResetToDefault -> resetToDefault(profile)
            GameProfileContract.Intent.RequestStorageRecovery -> setState { copy(showRecoveryConfirmation = true) }
            GameProfileContract.Intent.CancelStorageRecovery -> setState { copy(showRecoveryConfirmation = false) }
            GameProfileContract.Intent.ConfirmStorageRecovery -> recoverStorage()
        }
    }

    private fun applyPreset(profile: GameProfile, preset: ProfilePreset) {
        val maxHz = currentState.capabilities?.refreshRatesHz?.maxOrNull()?.toInt() ?: DEFAULT_MAX_HZ
        val next = CatalogPresets.configureCatalogPreset(profile, preset.catalogKey, maxHz, null) {
            context.getString(R.string.profile_preset_unknown)
        }
        persist(next)
    }

    private fun resetToDefault(profile: GameProfile) {
        val template = createDefaultGameProfile(packageName = profile.packageName, displayName = profile.displayName)
        if (persist(template)) {
            setState {
                copy(statusMessage = context.getString(R.string.library_message_profile_reset_to_default_values_23))
            }
        }
    }

    private fun update(reducer: GameProfile.() -> GameProfile) {
        persist(currentState.profile.reducer())
    }

    private fun persist(profile: GameProfile): Boolean {
        val failure = when (val result = ActiveProfileBus.saveAndSelect(profile)) {
            is GameProfileRepository.ProfileSaveResult.Saved -> null
            GameProfileRepository.ProfileSaveResult.NotInitialized -> context.getString(R.string.profiles_not_ready)
            is GameProfileRepository.ProfileSaveResult.Invalid -> result.reason
            is GameProfileRepository.ProfileSaveResult.Failed -> result.reason
        }
        setState { copy(profile = if (failure == null) profile else this.profile, statusMessage = failure) }
        return failure == null
    }

    private fun recoverStorage() {
        try {
            val backup = repository.recoverDamagedStore()
            ActiveProfileBus.bindProfileRepository(repository)
            setState {
                copy(
                    storageError = null,
                    showRecoveryConfirmation = false,
                    statusMessage = context.getString(
                        R.string.library_message_profiles_reset_recovery_copy_retained_1_s_14,
                        backup,
                    ),
                )
            }
        } catch (error: IllegalStateException) {
            setState {
                copy(
                    showRecoveryConfirmation = false,
                    statusMessage = error.message
                        ?: context.getString(R.string.library_message_could_not_recover_the_file_15),
                )
            }
        }
    }

    private suspend fun refreshVpnPolicy(pkg: String) {
        if (pkg == DEFAULT_PROFILE_PACKAGE_NAME) {
            setState { copy(vpnPolicy = VpnPolicyChoice.BYPASS, vpnCustomRule = false) }
            return
        }
        val policy = runCatching { netPolicies.readAppNetRules()[pkg]?.policy }.getOrNull()
        val custom = policy == AppNetPolicy.THROTTLE || policy == AppNetPolicy.BLOCK
        val choice = when {
            policy == AppNetPolicy.ALLOW || custom -> VpnPolicyChoice.NORMAL
            qos.hasPendingQos() -> VpnPolicyChoice.PRIORITY
            else -> VpnPolicyChoice.BYPASS
        }
        setState { copy(vpnPolicy = choice, vpnCustomRule = custom) }
    }

    private suspend fun setVpnPolicy(pkg: String, choice: VpnPolicyChoice) {
        if (pkg == DEFAULT_PROFILE_PACKAGE_NAME) return
        val failure = try {
            applyVpnPolicy(pkg, choice)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IllegalArgumentException) {
            error.message
        }
        if (failure == null) refreshVpnPolicy(pkg)
        setState { copy(statusMessage = failure) }
    }

    private suspend fun applyVpnPolicy(pkg: String, choice: VpnPolicyChoice): String? {
        val failed = context.getString(R.string.profile_vpn_failed)
        if (choice != VpnPolicyChoice.PRIORITY && qos.hasPendingQos()) qos.restore()
        when (choice) {
            VpnPolicyChoice.BYPASS -> netPolicies.resetPackagesToBypass(setOf(pkg))
            VpnPolicyChoice.NORMAL -> netPolicies.setRule(AppNetRule(pkg, AppNetPolicy.ALLOW))
            VpnPolicyChoice.PRIORITY -> {
                val report = qos.prioritizeGameTraffic(pkg, true)
                if (report.execution == OperationReport.ExecutionOutcome.FAILED) return failed
            }
        }
        return null
    }

    private fun CompatibilityReport.toCapabilities(): ProfileCapabilities {
        fun option(id: FeatureId): OptionSupport = oemCompatibility.supportedFeatures[id]
            ?.let { OptionSupport(it.support, it.reason) }
            ?: OptionSupport(FeatureSupport.NOT_SUPPORTED, "")
        return ProfileCapabilities(
            gameMode = option(FeatureId.GAME_MODE_OTHER_APP),
            refresh = option(FeatureId.DISPLAY_REFRESH_PREFERENCE),
            resolution = option(FeatureId.GAME_MODE_OTHER_APP),
            dns = option(FeatureId.PRIVATE_DNS_CONTROL),
            dnd = option(FeatureId.DO_NOT_DISTURB),
            refreshRatesHz = displayCapabilities.supportedRatesHz.takeIf {
                displayCapabilities.readable && it.isNotEmpty()
            },
        )
    }
}
