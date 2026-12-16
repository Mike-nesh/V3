package com.thapp.gamebooster.ui.network

import android.os.Build
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ObsidianAction
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianMetricTile
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import java.text.NumberFormat
import kotlinx.coroutines.flow.StateFlow

/** Pestaña Firewall: estado del motor VPN, selector de modo y telemetría en vivo del núcleo Rust. */
@Suppress("LongParameterList")
internal fun LazyGridScope.firewallTab(
    session: NetworkContract.SessionState,
    apps: NetworkContract.AppsState,
    liveTraffic: StateFlow<NetworkContract.LiveTraffic>,
    onIntent: (NetworkContract.Intent) -> Unit,
    onRequestStart: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenBackgroundSettings: (() -> Unit)?,
) {
    fullSpanItem(key = "firewall_hero") {
        FirewallHero(session, busy = apps.savingRules, onIntent, onRequestStart)
    }
    firewallBanners(session, apps, onIntent, onRequestPermission)
    fullSpanItem(key = "mode_header") { ObsidianSectionHeader(stringResource(R.string.net_section_mode)) }
    fullSpanItem(key = "mode_selector") { ModeSelector(session, onIntent) }
    fullSpanItem(key = "live_header") { ObsidianSectionHeader(stringResource(R.string.net_section_live)) }
    fullSpanItem(key = "live_metrics") { LiveMetrics(liveTraffic) }
    if (onOpenBackgroundSettings != null) {
        fullSpanItem(key = "banner_oem_background") {
            ObsidianBanner(
                message = stringResource(R.string.neo_vpn_oem_body),
                actionLabel = stringResource(R.string.neo_vpn_oem_action),
                onAction = onOpenBackgroundSettings,
            )
        }
    }
}

@Composable
private fun FirewallHero(
    session: NetworkContract.SessionState,
    busy: Boolean,
    onIntent: (NetworkContract.Intent) -> Unit,
    onRequestStart: () -> Unit,
) {
    val (label, tone, subtitle) = when {
        session.hybridRunning ->
            Triple(R.string.net_state_hybrid_active, PillTone.Sky, R.string.vpn_hybrid_hybrid_active)
        session.vpnActive ->
            Triple(R.string.net_state_block_active, PillTone.Emerald, R.string.vpn_status_block_active)
        else -> Triple(R.string.net_state_inactive, PillTone.Neutral, R.string.vpn_subtitle)
    }
    val action = if (session.vpnActive) {
        ObsidianAction(
            label = stringResource(R.string.net_action_stop),
            onClick = { onIntent(NetworkContract.Intent.ToggleMasterVpn(false)) },
            enabled = !busy,
        )
    } else {
        ObsidianAction(label = stringResource(R.string.net_action_start), onClick = onRequestStart, enabled = !busy)
    }
    val footerText = when {
        session.hybridRunning ->
            stringResource(R.string.vpn_hybrid_active_subtitle, session.liveCapturedCount, session.liveBlockedCount)
        session.vpnActive -> stringResource(R.string.vpn_notification_body, session.liveBlockedCount)
        else -> null
    }
    ObsidianHero(
        title = stringResource(R.string.vpn_title),
        subtitle = stringResource(subtitle),
        statusLabel = stringResource(label),
        statusTone = tone,
        primaryAction = action,
        footer = footerText?.let { text ->
            {
                Text(text, style = ObsidianTheme.typography.labelMedium, color = ObsidianTheme.colors.TextSecondary)
            }
        },
    )
}

private fun LazyGridScope.firewallBanners(
    session: NetworkContract.SessionState,
    apps: NetworkContract.AppsState,
    onIntent: (NetworkContract.Intent) -> Unit,
    onRequestPermission: () -> Unit,
) {
    firewallPermissionAndConflictBanners(session, onRequestPermission)
    firewallModeAndRulesBanners(session, apps, onIntent)
    firewallStatusBanner(session)
}

private fun LazyGridScope.firewallPermissionAndConflictBanners(
    session: NetworkContract.SessionState,
    onRequestPermission: () -> Unit,
) {
    if (!session.vpnActive && session.vpnPermissionGranted == false) {
        fullSpanItem(key = "banner_permission") {
            ObsidianBanner(
                message = session.statusMessage ?: stringResource(R.string.vpn_err_android_not_authorized),
                tone = BannerTone.Caution,
                actionLabel = stringResource(R.string.vpn_local_disclosure_continue),
                onAction = onRequestPermission,
            )
        }
    }
    session.thirdPartyVpnWarning?.let { warning ->
        fullSpanItem(key = "banner_conflict") { ObsidianBanner(message = warning, tone = BannerTone.Danger) }
    }
}

private fun LazyGridScope.firewallModeAndRulesBanners(
    session: NetworkContract.SessionState,
    apps: NetworkContract.AppsState,
    onIntent: (NetworkContract.Intent) -> Unit,
) {
    val idle = !session.vpnActive
    if (idle && session.selectedMode == NetworkMode.HYBRID) {
        val certification = session.certification
        val notice = when {
            certification == null -> R.string.vpn_status_hybrid_pending_gate to BannerTone.Info
            !certification.underlayReady -> R.string.vpn_service_error_hybrid_preconditions to BannerTone.Caution
            !certification.verifierReady -> R.string.vpn_hybrid_not_certified_notice to BannerTone.Caution
            else -> null
        }
        notice?.let { (message, tone) ->
            fullSpanItem(key = "banner_hybrid_gate") { ObsidianBanner(stringResource(message), tone = tone) }
        }
    }
    if (idle && session.selectedMode == NetworkMode.BLOCK_ONLY && apps.requiresHybridTransport) {
        fullSpanItem(key = "banner_rules_need_hybrid") {
            ObsidianBanner(
                message = stringResource(R.string.net_banner_hybrid_rules),
                tone = BannerTone.Info,
                actionLabel = stringResource(R.string.net_mode_hybrid_rust),
                onAction = { onIntent(NetworkContract.Intent.SelectMode(NetworkMode.HYBRID)) },
            )
        }
    }
    val mixedLegacyRules = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && apps.requestedBlockCount > 0 &&
        (apps.requestedAllowCount > 0 || apps.requestedThrottleCount > 0)
    if (mixedLegacyRules) {
        fullSpanItem(key = "banner_legacy_rules") {
            ObsidianBanner(stringResource(R.string.vpn_legacy_mixed_rules_note), tone = BannerTone.Caution)
        }
    }
    if (apps.requestedThrottleCount > 0 && !session.bandwidthShapingAvailable && session.hybridCertified == true) {
        fullSpanItem(key = "banner_throttle_pending") {
            ObsidianBanner(stringResource(R.string.vpn_hybrid_mode_throttle_pending_notice), tone = BannerTone.Info)
        }
    }
}

private fun LazyGridScope.firewallStatusBanner(session: NetworkContract.SessionState) {
    val status = session.statusMessage
    val repeated = status == session.thirdPartyVpnWarning || session.vpnPermissionGranted == false
    if (status != null && !repeated) {
        fullSpanItem(key = "banner_status") {
            ObsidianBanner(status, tone = if (session.vpnActive) BannerTone.Success else BannerTone.Info)
        }
    }
}

@Composable
private fun ModeSelector(session: NetworkContract.SessionState, onIntent: (NetworkContract.Intent) -> Unit) {
    ObsidianPanel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
            listOf(
                NetworkMode.BLOCK_ONLY to R.string.net_mode_block_only,
                NetworkMode.HYBRID to R.string.net_mode_hybrid_rust,
            ).forEach { (mode, label) ->
                ObsidianFilterChip(
                    label = stringResource(label),
                    selected = session.effectiveMode == mode,
                    onClick = { onIntent(NetworkContract.Intent.SelectMode(mode)) },
                    enabled = !session.vpnActive,
                )
            }
        }
    }
}

@Composable
private fun LiveMetrics(liveTraffic: StateFlow<NetworkContract.LiveTraffic>) {
    val traffic by liveTraffic.collectAsStateWithLifecycle()
    val numbers = NumberFormat.getIntegerInstance()
    val controlled = Formatter.formatShortFileSize(LocalContext.current, traffic.inspectedBytes)
    val tiles = listOf(
        R.string.net_metric_ipv4 to numbers.format(traffic.ipv4Packets),
        R.string.net_metric_ipv6 to numbers.format(traffic.ipv6Packets),
        R.string.net_metric_refused to numbers.format(traffic.refusedConnections),
        R.string.neo_vpn_stat_dropped to numbers.format(traffic.droppedPackets),
        R.string.net_metric_tcp to numbers.format(traffic.activeTcpConnections),
        R.string.net_metric_udp to numbers.format(traffic.activeUdpFlows),
        R.string.net_metric_dns_blocked to numbers.format(traffic.dnsBlockedDomains),
        R.string.net_metric_controlled to controlled,
    )
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        tiles.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap),
            ) {
                pair.forEach { (label, value) ->
                    ObsidianMetricTile(
                        label = stringResource(label),
                        value = value,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }
        }
    }
}
