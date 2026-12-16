package com.thapp.gamebooster.ads.vip

import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.security.NativeSecurityBridge
import com.thapp.gamebooster.presentation.AppStrings
import javax.inject.Inject
import javax.inject.Singleton

data class VipPolicyConfig(
    val rewardIncrementMillis: Long = VipPolicy.REWARD_INCREMENT_MILLIS,
    val maxStackedMillis: Long = VipPolicy.MAX_STACKED_MILLIS,
    val minCooldownBetweenAdsMillis: Long = VipPolicy.MIN_COOLDOWN_BETWEEN_ADS_MILLIS,
    val maxAdsPerDay: Int = VipPolicy.MAX_ADS_PER_DAY,
    val requireTrustedClockForGrant: Boolean = true,
)

sealed interface VipGrantEvaluation {
    data class Allowed(
        val newExpiresAtMillis: Long,
        val addedMillis: Long,
        val cappedAtMax: Boolean,
        val updatedAdsWatchedToday: Int,
        val currentDayIndex: Long,
    ) : VipGrantEvaluation

    data class DeniedMaxReached(
        val currentRemainingMillis: Long,
        val reason: String,
    ) : VipGrantEvaluation

    data class DeniedCooldownActive(
        val remainingCooldownMillis: Long,
        val reason: String,
    ) : VipGrantEvaluation

    data class DeniedDailyLimitReached(
        val maxAdsPerDay: Int,
        val reason: String,
    ) : VipGrantEvaluation

    data class DeniedUntrustedClock(
        val reason: String,
    ) : VipGrantEvaluation

    data class DeniedGameSessionActive(
        val reason: String,
    ) : VipGrantEvaluation

    data class DeniedPendingReward(
        val reason: String,
    ) : VipGrantEvaluation
}

/**
 * Presentation mapper for VIP grant verdicts evaluated natively by Rust (`security::vip_engine`).
 */
@Singleton
class VipPolicy @Inject constructor(private val strings: AppStrings) {

    val config = VipPolicyConfig()

    fun evaluateNativeGrant(isGameSessionActive: Boolean): VipGrantEvaluation {
        val decision = NativeSecurityBridge.evaluateVipGrant(isGameSessionActive)
        return when (decision.verdictCode) {
            NativeSecurityBridge.GRANT_ALLOWED -> VipGrantEvaluation.Allowed(
                newExpiresAtMillis = decision.primaryValueMs,
                addedMillis = decision.addedMs,
                cappedAtMax = false,
                updatedAdsWatchedToday = decision.updatedAdsToday,
                currentDayIndex = decision.currentDayIndex,
            )
            NativeSecurityBridge.GRANT_DENIED_GAME_SESSION_ACTIVE ->
                VipGrantEvaluation.DeniedGameSessionActive(
                    reason = strings.get(
                        R.string.policy_message_a_game_session_is_active_ads_stay_paused_during_gamepla_0,
                    ),
                )
            NativeSecurityBridge.GRANT_DENIED_PENDING_REWARD ->
                VipGrantEvaluation.DeniedPendingReward(
                    reason = strings.get(
                        R.string.rewards_message_a_reward_is_pending_tap_refresh_to_retrieve_it_56,
                    ),
                )
            NativeSecurityBridge.GRANT_DENIED_COOLDOWN -> {
                val remainingMillis = decision.primaryValueMs
                val remainingSeconds = ((remainingMillis + ROUNDING_OFFSET_MS) / MILLIS_PER_SECOND)
                    .coerceAtLeast(1L)
                VipGrantEvaluation.DeniedCooldownActive(
                    remainingCooldownMillis = remainingMillis,
                    reason = strings.get(
                        R.string.policy_message_wait_1_s_s_before_requesting_another_rewarded_ad_at_lea_3,
                        remainingSeconds,
                    ),
                )
            }
            NativeSecurityBridge.GRANT_DENIED_DAILY_LIMIT ->
                VipGrantEvaluation.DeniedDailyLimitReached(
                    maxAdsPerDay = decision.maxAdsPerDay,
                    reason = strings.get(
                        R.string.policy_message_daily_limit_reached_1_s_rewards_or_pending_attempts_4,
                        decision.maxAdsPerDay,
                    ),
                )
            NativeSecurityBridge.GRANT_DENIED_MAX_REACHED ->
                VipGrantEvaluation.DeniedMaxReached(
                    currentRemainingMillis = decision.primaryValueMs,
                    reason = strings.get(R.string.gb3_vip_cap_reached),
                )
            else ->
                VipGrantEvaluation.DeniedUntrustedClock(
                    reason = strings.get(
                        R.string.policy_message_could_not_verify_the_reward_service_time_connect_to_the_2,
                    ),
                )
        }
    }

    companion object {
        const val REWARD_INCREMENT_MILLIS = 2L * 60L * 60L * 1000L
        const val MAX_STACKED_MILLIS = 24L * 60L * 60L * 1000L
        const val MIN_COOLDOWN_BETWEEN_ADS_MILLIS = 30L * 1000L
        const val MAX_ADS_PER_DAY = 12
        const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
        private const val MILLIS_PER_SECOND = 1_000L
        private const val ROUNDING_OFFSET_MS = 999L
    }
}
