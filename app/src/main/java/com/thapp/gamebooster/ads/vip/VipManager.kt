package com.thapp.gamebooster.ads.vip

import android.content.Context
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.backend.RewardBackend
import com.thapp.gamebooster.ads.backend.RewardSnapshot
import com.thapp.gamebooster.ads.backend.RewardTicket
import com.thapp.gamebooster.core.dispatchers.DispatcherProvider
import com.thapp.gamebooster.core.session.GameSessionGate
import com.thapp.gamebooster.core.time.TrustedClock
import com.thapp.gamebooster.infrastructure.security.NativeSecurityBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reactive UI state coordinator for the 24h VIP pass.
 * Holds zero mutable entitlement or clock state in JVM heap; all receipt verification,
 * vault persistence, monotonic `CLOCK_BOOTTIME` expiration, and grant policy decisions
 * execute exclusively inside the Rust `security::vip_engine` module.
 */
@Singleton
class VipManager @Inject constructor(
    @param:ApplicationContext internal val context: Context,
    internal val backend: RewardBackend,
    internal val vipPolicy: VipPolicy,
    internal val gameSessionManager: GameSessionGate,
    internal val dispatcherProvider: DispatcherProvider,
    internal val scope: CoroutineScope,
    private val trustedClock: TrustedClock,
) {
    internal val mutex = Mutex()
    private val initialRestoreCompleted = CompletableDeferred<Unit>()
    @Volatile internal var lastMessage: String? = null

    internal val mutableVipState = MutableStateFlow(VipState.Initial)
    val vipState: StateFlow<VipState> = mutableVipState.asStateFlow()
    val isVipEffectiveForCurrentSession: Boolean
        get() = refreshFromMemoryClock().isUnlocked && NativeSecurityBridge.isVipUnlocked()
    val isBackendConfigured: Boolean get() = backend.isConfigured

    init {
        scope.launch(dispatcherProvider.io) {
            try {
                mutex.withLock {
                    backend.restoreCached()
                    refreshFromMemoryClock()
                }
            } finally {
                initialRestoreCompleted.complete(Unit)
            }
        }
    }

    suspend fun awaitInitialRestore(timeoutMillis: Long = INITIAL_RESTORE_TIMEOUT_MS): VipState {
        withTimeoutOrNull(timeoutMillis) {
            initialRestoreCompleted.await()
        }
        return refreshFromMemoryClock()
    }

    fun refreshFromMemoryClock(): VipState {
        val native = NativeSecurityBridge.evaluateVipState(backend.isConfigured)
        val status = when (native.statusCode) {
            NativeSecurityBridge.VIP_STATUS_ACTIVE -> VipStatus.ACTIVE
            NativeSecurityBridge.VIP_STATUS_EXPIRED -> VipStatus.EXPIRED
            else -> VipStatus.INACTIVE
        }
        val nativeMessage = messageForCode(native.messageCode)
        val effectiveMessage = when {
            !native.hasRecord -> lastMessage ?: nativeMessage
            native.remainingMs == 0L -> nativeMessage
            else -> lastMessage ?: nativeMessage
        }
        return VipState(
            status = status,
            expiresAtMillis = native.expiresAtMs,
            remainingMillis = native.remainingMs,
            totalAdsWatched = native.totalAds,
            adsWatchedToday = native.adsToday,
            maxAdsPerDay = native.maxAdsPerDay,
            cooldownRemainingSeconds = native.cooldownRemainingSecs,
            isClockTrusted = native.isClockTrusted,
            statusMessage = effectiveMessage,
        ).also { mutableVipState.value = it }
    }

    suspend fun synchronizeRewardState(intentId: String? = null): RewardSnapshot = withContext(dispatcherProvider.io) {
        mutex.withLock {
            backend.readRewardStatus(intentId).also {
                lastMessage = null
                refreshFromMemoryClock()
            }
        }
    }

    suspend fun prepareReward(): RewardTicket = withContext(dispatcherProvider.io) {
        mutex.withLock {
            backend.prepare().also {
                lastMessage = null
                refreshFromMemoryClock()
            }
        }
    }

    suspend fun markPresenting(ticket: RewardTicket) = withContext(dispatcherProvider.io) {
        mutex.withLock {
            backend.markPresenting(ticket)
            lastMessage = null
            refreshFromMemoryClock()
        }
    }

    suspend fun closePresentation(ticket: RewardTicket) = withContext(dispatcherProvider.io) {
        mutex.withLock {
            backend.closePresentation(ticket)
            lastMessage = null
            refreshFromMemoryClock()
        }
    }

    suspend fun awaitReward(ticket: RewardTicket): Boolean = awaitConfirmation(ticket)

    suspend fun refreshOnVipScreenOpened(): VipState {
        try {
            if (backend.isConfigured) synchronizeRewardState()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            lastMessage = error.message ?: context.getString(
                R.string.rewards_message_could_not_check_the_vip_balance_52,
            )
        }
        if (!trustedClock.isNtpSynchronized()) trustedClock.nowTrustedOrSync()
        return refreshFromMemoryClock()
    }

    suspend fun isVipEffectiveAfterRestore(): Boolean {
        awaitInitialRestore()
        return refreshFromMemoryClock().isUnlocked && NativeSecurityBridge.isVipUnlocked()
    }

    suspend fun preflightCheckBeforeAd(): VipGrantEvaluation {
        if (!gameSessionManager.isSessionIdle()) {
            return VipGrantEvaluation.DeniedGameSessionActive(
                context.getString(R.string.rewards_message_ads_are_disabled_during_a_game_54),
            )
        }
        try {
            synchronizeRewardState()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return VipGrantEvaluation.DeniedUntrustedClock(
                error.message ?: context.getString(
                    R.string.rewards_message_could_not_reach_the_rewards_service_55,
                ),
            )
        }
        return vipPolicy.evaluateNativeGrant(isGameSessionActive = !gameSessionManager.isSessionIdle())
    }

    private fun messageForCode(code: Int): String = when (code) {
        NativeSecurityBridge.VIP_MSG_PENDING_CONFIRMATION ->
            context.getString(R.string.rewards_message_reward_awaiting_confirmation_tap_refresh_you_do_not_nee_47)
        NativeSecurityBridge.VIP_MSG_REBOOT_RESYNC_REQUIRED ->
            context.getString(
                R.string.rewards_message_vip_could_not_be_verified_after_a_restart_connect_to_the_internet_58,
            )
        NativeSecurityBridge.VIP_MSG_CLOCK_TAMPERED ->
            context.getString(R.string.policy_message_could_not_verify_the_reward_service_time_connect_to_the_2)
        NativeSecurityBridge.VIP_MSG_ACTIVE ->
            context.getString(R.string.gb3_vip_active_message)
        NativeSecurityBridge.VIP_MSG_EXPIRED ->
            context.getString(R.string.gb3_vip_expired_message)
        NativeSecurityBridge.VIP_MSG_INACTIVE ->
            context.getString(R.string.gb3_vip_inactive_message)
        else ->
            context.getString(R.string.rewards_message_connect_to_the_internet_to_check_your_vip_balance_46)
    }

    companion object {
        private const val INITIAL_RESTORE_TIMEOUT_MS = 3_000L
    }
}
