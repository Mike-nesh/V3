package com.thapp.gamebooster.ui.rewards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.LocalWindowLayout
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.WindowLayoutClass
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun RewardsScreen(
    state: RewardsContract.State,
    onIntent: (RewardsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val columns = if (LocalWindowLayout.current == WindowLayoutClass.Expanded) 2 else 1
    ObsidianScreenFeed(
        modifier = modifier,
        columns = columns,
        header = { RewardsScreenHeader() },
    ) {
        state.dnsBlockDetectedHost?.let { host ->
            fullSpanItem(key = "dns_block_recovery") {
                RewardsDnsBlockedCard(dnsHost = host, onNavigate = onNavigate)
            }
        }
        fullSpanItem(key = "balance") {
            RewardsHero(state = state, onIntent = onIntent, onNavigate = onNavigate)
        }
        item(key = "benefits") {
            RewardsBenefitsCard(maxAdsPerDay = state.vipState.maxAdsPerDay)
        }
        item(key = "privacy_notice") {
            RewardsPrivacyNotice(consentStatus = state.consentStatus, onNavigate = onNavigate)
        }
    }
}

@Composable
private fun RewardsScreenHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        ObsidianPill(
            label = stringResource(R.string.ui_action_more_controls_4646cc),
            tone = PillTone.Neutral,
            icon = ObsidianIcon.Vip,
        )
        ObsidianSectionHeader(
            title = stringResource(R.string.ui_action_vip_pass_074ece),
            subtitle = stringResource(R.string.ui_action_access_advanced_settings_supported_by_your_8a4173),
        )
    }
}
