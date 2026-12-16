package com.thapp.gamebooster.ui.rewards

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ads.PrivacyConsentStatus
import com.thapp.gamebooster.ads.vip.VipState
import com.thapp.gamebooster.ads.vip.VipStatus
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianGlyph
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianMetricTile
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
internal fun RewardsHero(
    state: RewardsContract.State,
    onIntent: (RewardsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val vip = state.vipState
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Elevated) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            RewardsHeroStatusRow(vip = vip)
            Text(
                text = vip.remainingFormatted,
                style = ObsidianTheme.typography.metricHero,
                color = if (vip.isUnlocked) colors.Emerald else colors.TextPrimary,
            )
            RewardsProgressTrack(progress = vip.progressFraction, unlocked = vip.isUnlocked)
            RewardsMetricsRow(vip = vip)
            Text(
                text = stringResource(R.string.gb3_vip_max_24h),
                style = ObsidianTheme.typography.bodySmall,
                color = colors.TextSecondary,
            )
            Text(
                text = stringResource(R.string.ui_reward_history_explanation),
                style = ObsidianTheme.typography.bodySmall,
                color = colors.TextSecondary,
            )
            RewardsWatchAction(state = state, onIntent = onIntent, onNavigate = onNavigate)
        }
    }
}

@Composable
private fun RewardsHeroStatusRow(vip: VipState) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val (labelRes, tone) = when {
        vip.isUnlocked -> R.string.screen_vip_active to PillTone.Emerald
        vip.status == VipStatus.EXPIRED -> R.string.gb3_vip_expired_label to PillTone.Amber
        else -> R.string.screen_no_active_time to PillTone.Neutral
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
    ) {
        ObsidianGlyph(
            icon = ObsidianIcon.Vip,
            contentDescription = null,
            tint = if (vip.isUnlocked) colors.Emerald else colors.Amber,
            size = dimens.Space24,
        )
        Text(
            text = stringResource(R.string.ui_available_time),
            modifier = Modifier.weight(1f),
            style = ObsidianTheme.typography.titleMedium,
            color = colors.TextPrimary,
        )
        ObsidianPill(label = stringResource(labelRes), tone = tone)
    }
}

@Composable
private fun RewardsProgressTrack(progress: Float, unlocked: Boolean) {
    val colors = ObsidianTheme.colors
    val clamped = progress.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = ObsidianTheme.motion.standard(),
        label = "rewardsVipProgress",
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(ObsidianTheme.dimens.Space4)
            .clip(ObsidianTheme.shapes.Pill)
            .background(colors.Border)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(animated)
                .background(if (unlocked) colors.Emerald else colors.Amber),
        )
    }
}

@Composable
private fun RewardsMetricsRow(vip: VipState) {
    val quotaProgress = if (vip.maxAdsPerDay > 0) {
        vip.adsWatchedToday.toFloat() / vip.maxAdsPerDay.toFloat()
    } else {
        0f
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
    ) {
        ObsidianMetricTile(
            label = stringResource(R.string.p6_vip_quota_label),
            value = "${vip.adsWatchedToday}/${vip.maxAdsPerDay}",
            modifier = Modifier.weight(1f),
            tone = if (vip.canWatchMoreAdsToday) PillTone.Sky else PillTone.Amber,
            progress = quotaProgress,
        )
        ObsidianMetricTile(
            label = stringResource(R.string.p6_vip_cap_label),
            value = stringResource(R.string.p6_vip_cap_value),
            modifier = Modifier.weight(1f),
            tone = PillTone.Neutral,
        )
    }
}

@Composable
private fun RewardsWatchAction(
    state: RewardsContract.State,
    onIntent: (RewardsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val vip = state.vipState
    RewardsPrimarySlot(state = state, onIntent = onIntent, onNavigate = onNavigate)
    val feedback = state.feedbackMessage
    when {
        feedback != null -> ObsidianBanner(
            message = feedback,
            tone = if (vip.isUnlocked) BannerTone.Success else BannerTone.Info,
        )
        state.isAdLoadingOrShowing -> ObsidianBanner(
            message = stringResource(R.string.screen_preparing_ad),
            tone = BannerTone.Info,
        )
    }
    ObsidianButton(
        label = stringResource(R.string.ui_action_refresh_balance_2b9851),
        onClick = { onIntent(RewardsContract.Intent.Refresh) },
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Tonal,
        icon = ObsidianIcon.Refresh,
        enabled = !state.isAdLoadingOrShowing,
    )
}

@Composable
private fun RewardsPrimarySlot(
    state: RewardsContract.State,
    onIntent: (RewardsContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    val vip = state.vipState
    when {
        state.isGameSessionActive -> ObsidianBanner(
            message = stringResource(R.string.ui_action_end_the_game_session_to_watch_an_ad_e9b81a),
            tone = BannerTone.Caution,
        )
        state.consentStatus == PrivacyConsentStatus.UNKNOWN -> ObsidianBanner(
            message = stringResource(R.string.settings_consent_pending),
            tone = BannerTone.Caution,
            actionLabel = stringResource(R.string.settings_consent_manage),
            onAction = { onNavigate(AppRoute.Settings) },
        )
        state.consentStatus == PrivacyConsentStatus.DECLINED -> ObsidianBanner(
            message = stringResource(R.string.settings_consent_declined),
            tone = BannerTone.Caution,
            actionLabel = stringResource(R.string.settings_consent_manage),
            onAction = { onNavigate(AppRoute.Settings) },
        )
        vip.cooldownRemainingSeconds > 0 -> ObsidianBanner(
            message = stringResource(
                R.string.ui_action_you_can_watch_another_ad_in_1_s_s_68fb36,
                vip.cooldownRemainingSeconds,
            ),
            tone = BannerTone.Info,
        )
        !vip.canWatchMoreAdsToday -> ObsidianBanner(
            message = vip.statusMessage.ifBlank { stringResource(R.string.gb3_vip_max_24h) },
            tone = BannerTone.Caution,
        )
        else -> ObsidianButton(
            label = stringResource(
                if (state.isAdLoadingOrShowing) R.string.screen_preparing_ad else R.string.gb3_vip_watch_2h,
            ),
            onClick = { onIntent(RewardsContract.Intent.WatchRewardedAdForTwoHours) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Primary,
            icon = ObsidianIcon.Play,
            enabled = !state.isAdLoadingOrShowing && state.canShowWatchAdButton,
            loading = state.isAdLoadingOrShowing,
        )
    }
}
