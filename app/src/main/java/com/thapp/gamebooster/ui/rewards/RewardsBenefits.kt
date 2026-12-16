package com.thapp.gamebooster.ui.rewards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.PrivacyConsentStatus
import com.thapp.gamebooster.ads.vip.VipPolicy
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute
import java.util.concurrent.TimeUnit

@Composable
internal fun RewardsBenefitsCard(maxAdsPerDay: Int) {
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    val incrementHours = TimeUnit.MILLISECONDS.toHours(VipPolicy.REWARD_INCREMENT_MILLIS).toInt()
    val maxStackedHours = TimeUnit.MILLISECONDS.toHours(VipPolicy.MAX_STACKED_MILLIS).toInt()
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(title = stringResource(R.string.ui_more_game_options))
            ObsidianPill(
                label = stringResource(R.string.ui_action_shell_root_9de0d4),
                tone = PillTone.Sky,
                icon = ObsidianIcon.Terminal,
            )
            Text(
                text = stringResource(R.string.ui_device_options_explanation),
                style = typography.bodyMedium,
                color = colors.TextPrimary,
            )
            Text(
                text = stringResource(R.string.ui_vip_not_permission),
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
            ObsidianSectionHeader(title = stringResource(R.string.ui_reward_confirmation))
            Text(
                text = stringResource(R.string.gb3_vip_description, maxAdsPerDay),
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
            Text(
                text = stringResource(R.string.settings_vip_policy, incrementHours, maxStackedHours),
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
            Text(
                text = stringResource(R.string.ui_reward_pending_explanation),
                style = typography.bodySmall,
                color = colors.TextSecondary,
            )
        }
    }
}

@Composable
internal fun RewardsDnsBlockedCard(dnsHost: String, onNavigate: (AppRoute) -> Unit) {
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Caution) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.p6_vip_dns_blocked_title),
                subtitle = stringResource(R.string.p6_vip_dns_blocked_body, dnsHost),
            )
            ObsidianPill(
                label = dnsHost,
                tone = PillTone.Amber,
                icon = ObsidianIcon.Dns,
            )
            ObsidianListRow(
                title = stringResource(R.string.neon_nav_network),
                leadingIcon = ObsidianIcon.Network,
                trailing = ObsidianTrailing.Chevron,
                onClick = { onNavigate(AppRoute.Network) },
            )
        }
    }
}

@Composable
internal fun RewardsPrivacyNotice(
    consentStatus: PrivacyConsentStatus,
    onNavigate: (AppRoute) -> Unit,
) {
    val (statusRes, bannerTone) = when (consentStatus) {
        PrivacyConsentStatus.OBTAINED, PrivacyConsentStatus.NOT_REQUIRED ->
            R.string.settings_consent_allowed to BannerTone.Success
        PrivacyConsentStatus.DECLINED -> R.string.settings_consent_declined to BannerTone.Caution
        PrivacyConsentStatus.UNKNOWN -> R.string.settings_consent_pending to BannerTone.Caution
    }
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(title = stringResource(R.string.ui_ads_privacy))
            ObsidianBanner(
                message = stringResource(statusRes),
                tone = bannerTone,
            )
            ObsidianListRow(
                title = stringResource(R.string.settings_consent_manage),
                leadingIcon = ObsidianIcon.Settings,
                trailing = ObsidianTrailing.Chevron,
                onClick = { onNavigate(AppRoute.Settings) },
            )
        }
    }
}
