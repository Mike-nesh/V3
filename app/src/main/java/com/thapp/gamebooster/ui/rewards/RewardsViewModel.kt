package com.thapp.gamebooster.ui.rewards

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.AdsManager
import com.thapp.gamebooster.ads.ClaimVipFromAdResult
import com.thapp.gamebooster.ads.ConsentManager
import com.thapp.gamebooster.ads.vip.VipManager
import com.thapp.gamebooster.core.mvi.MviViewModel
import com.thapp.gamebooster.session.GameSessionManager
import com.thapp.gamebooster.session.SessionState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@HiltViewModel
class RewardsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vipManager: VipManager,
    private val adsManager: AdsManager,
    private val consentManager: ConsentManager,
    private val gameSessionManager: GameSessionManager,
) : MviViewModel<RewardsContract.State, RewardsContract.Intent, RewardsContract.Effect>(
    initialState = RewardsContract.State(),
) {
    init {
        observeFlows()
        startTicker()
        refreshAll()
    }

    override fun onIntent(intent: RewardsContract.Intent) {
        when (intent) {
            RewardsContract.Intent.Refresh -> refreshAll()
            RewardsContract.Intent.WatchRewardedAdForTwoHours -> claimVip()
        }
    }

    private fun observeFlows() {
        viewModelScope.launch {
            vipManager.vipState.collectLatest { state -> setState { copy(vipState = state) } }
        }
        viewModelScope.launch {
            consentManager.consentStatus.collectLatest { consent -> setState { copy(consentStatus = consent) } }
        }
        viewModelScope.launch {
            gameSessionManager.sessionState.collectLatest { session ->
                setState { copy(isGameSessionActive = session !is SessionState.Idle) }
            }
        }
    }

    private fun startTicker() {
        viewModelScope.launch {
            val tickerScope = this
            uiSubscriptionCount.collectLatest { subscribers ->
                if (subscribers > 0) while (tickerScope.isActive) {
                    vipManager.refreshFromMemoryClock()
                    delay(1000L)
                }
            }
        }
    }

    private fun refreshAll() {
        viewModelScope.launch {
            val vipState = vipManager.refreshOnVipScreenOpened()
            setState { copy(vipState = vipState) }
        }
    }

    private fun claimVip() {
        if (currentState.isAdLoadingOrShowing) return
        setState {
            copy(
                isAdLoadingOrShowing = true,
                dnsBlockDetectedHost = null,
                feedbackMessage = context.getString(R.string.screens_message_checking_rewards_and_requesting_an_ad_17),
            )
        }
        viewModelScope.launch {
            try {
                when (val result = adsManager.watchAdAndGrantVip(temporarilyPausePrivateDnsIfNeeded = false)) {
                    is ClaimVipFromAdResult.Success -> setState {
                        copy(
                            isAdLoadingOrShowing = false,
                            vipState = result.vipState,
                            dnsBlockDetectedHost = null,
                            feedbackMessage = result.message,
                        )
                    }
                    is ClaimVipFromAdResult.Pending -> {
                        setState { copy(isAdLoadingOrShowing = false, feedbackMessage = result.message) }
                    }
                    is ClaimVipFromAdResult.DnsBlocked -> setState {
                        copy(
                            isAdLoadingOrShowing = false,
                            dnsBlockDetectedHost = result.dnsHost
                                ?: context.getString(R.string.screens_message_private_dns_active_18),
                            feedbackMessage = result.message,
                        )
                    }
                    is ClaimVipFromAdResult.Failed -> {
                        setState { copy(isAdLoadingOrShowing = false, feedbackMessage = result.reason) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("RewardsViewModel", "VIP reward request failed; refresh needed", error)
                setState {
                    copy(feedbackMessage = context.getString(
                        R.string.screens_message_could_not_complete_the_request_tap_refresh_to_check_for_19,
                    ))
                }
            } finally {
                setState { copy(isAdLoadingOrShowing = false) }
            }
        }
    }
}
