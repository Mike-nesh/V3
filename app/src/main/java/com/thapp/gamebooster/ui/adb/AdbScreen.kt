package com.thapp.gamebooster.ui.adb

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbTunnelState
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
internal fun AdbScreen(state: AdbSetupStepsState, actions: AdbScreenActions) {
    val done = state.stepsDone()
    val statuses = adbStepStatuses(done)
    ObsidianScreenFeed {
        fullSpanItem(key = "adb_hero") { AdbStatusHero(state, done, actions) }
        if (!state.vipUnlocked) {
            fullSpanItem(key = "adb_vip_gate") { AdbVipRequiredPanel(actions.onNavigate) }
        }
        if (state.tls) {
            fullSpanItem(key = "step_enable") { AdbTlsEnableStep(statuses[0], actions) }
            fullSpanItem(key = "step_pair") { AdbTlsPairStep(state, statuses[1], actions) }
            fullSpanItem(key = "step_connect") { AdbTlsConnectStep(state, statuses[2], actions) }
        } else {
            fullSpanItem(key = "step_legacy_enable") { AdbLegacyEnableStep(statuses[0]) }
            fullSpanItem(key = "step_legacy_connect") { AdbLegacyConnectStep(state, statuses[1], actions) }
        }
        fullSpanItem(key = "adb_daemon_link") { AdbDaemonLinkPanel(actions.onNavigate) }
        fullSpanItem(key = "adb_note") { AdbCompatibilityNote() }
    }
}

@Composable
private fun AdbStatusHero(state: AdbSetupStepsState, done: List<Boolean>, actions: AdbScreenActions) {
    ObsidianHero(
        title = stringResource(R.string.shell_title_adb),
        subtitle = stringResource(
            if (state.tls) R.string.adb_ui_subtitle_tls else R.string.adb_ui_subtitle_legacy,
        ),
        statusLabel = stringResource(adbCenterLabel(state.center)),
        statusTone = adbCenterTone(state.center),
        footer = { AdbHeroFooter(state = state, done = done, actions = actions) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdbHeroFooter(state: AdbSetupStepsState, done: List<Boolean>, actions: AdbScreenActions) {
    val dimens = ObsidianTheme.dimens
    val completed = done.count { it }
    val chipGap = Arrangement.spacedBy(dimens.Space8)
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        AdbProgressBar(completed = completed, total = done.size)
        FlowRow(horizontalArrangement = chipGap, verticalArrangement = chipGap) {
            AdbWirelessPill(state)
            ObsidianPill(
                label = adbPairingLabel(state.pairing),
                tone = adbPairingTone(state.pairing, state.verified),
            )
            ObsidianPill(
                label = adbTunnelLabel(state.tunnel),
                tone = adbTunnelTone(state.tunnel, state.tunnelActive),
            )
        }
        if (state.tunnelActive || state.tunnel is AdbTunnelState.RestorationPending) {
            ObsidianButton(
                label = stringResource(R.string.adb_ui_btn_stop_tunnel),
                onClick = actions.stopTunnel,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Destructive,
                icon = ObsidianIcon.Stop,
            )
        }
        ObsidianBanner(message = state.message, tone = adbMessageBannerTone(state))
        if (state.localNetworkDenied) {
            ObsidianBanner(
                message = stringResource(R.string.adb_ui_local_network_denied),
                tone = BannerTone.Caution,
            )
        }
    }
}

@Composable
private fun AdbProgressBar(completed: Int, total: Int) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val allDone = completed == total
    val target = if (total > 0) (completed.toFloat() / total).coerceIn(0f, 1f) else 0f
    val fraction by animateFloatAsState(
        targetValue = target,
        animationSpec = ObsidianTheme.motion.standard(),
        label = "adbStepProgress",
    )
    val progressText = if (allDone) {
        stringResource(R.string.adb_ui_progress_done)
    } else {
        stringResource(R.string.adb_ui_progress, completed + 1, total)
    }
    Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.adb_ui_status_title),
                style = ObsidianTheme.typography.labelMedium,
                color = colors.TextSecondary,
            )
            Text(
                text = progressText,
                style = ObsidianTheme.typography.labelMedium,
                color = if (allDone) colors.Emerald else colors.Sky,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(dimens.Space4)
                .clip(ObsidianTheme.shapes.Pill)
                .background(colors.Border)
                .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(if (allDone) colors.Emerald else colors.Sky),
            )
        }
    }
}

@Composable
private fun AdbWirelessPill(state: AdbSetupStepsState) {
    val labelRes = when {
        !state.tls -> R.string.adb_ui_wireless_legacy_required
        state.wirelessEnabled -> R.string.adb_ui_wireless_on
        else -> R.string.adb_ui_wireless_off
    }
    val enabled = state.tls && state.wirelessEnabled
    ObsidianPill(
        label = stringResource(labelRes),
        tone = if (enabled) PillTone.Emerald else PillTone.Amber,
        icon = if (enabled) ObsidianIcon.Check else ObsidianIcon.Warning,
    )
}

@Composable
private fun AdbVipRequiredPanel(onNavigate: (AppRoute) -> Unit) {
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Caution) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.adb_vip_required_title),
                subtitle = stringResource(R.string.adb_vip_required_body),
            )
            ObsidianButton(
                label = stringResource(R.string.adb_vip_open_rewards),
                onClick = { onNavigate(AppRoute.Rewards) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Primary,
                icon = ObsidianIcon.Lock,
            )
        }
    }
}

@Composable
private fun AdbDaemonLinkPanel(onNavigate: (AppRoute) -> Unit) {
    ObsidianPanel {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.adb_daemon_title),
                subtitle = stringResource(R.string.adb_daemon_subtitle),
            )
            ObsidianListRow(
                title = stringResource(R.string.daemon_tools_title),
                leadingIcon = ObsidianIcon.Daemon,
                trailing = ObsidianTrailing.Chevron,
                onClick = { onNavigate(AppRoute.Daemon) },
            )
        }
    }
}

@Composable
private fun AdbCompatibilityNote() {
    ObsidianPanel {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.adb_ui_info_footer_title),
                subtitle = stringResource(R.string.adb_ui_info_footer_subtitle),
            )
            Text(
                text = stringResource(R.string.adb_ui_info_footer_body),
                color = ObsidianTheme.colors.TextSecondary,
                style = ObsidianTheme.typography.bodySmall,
            )
        }
    }
}
