@file:OptIn(ExperimentalLayoutApi::class)

package com.thapp.gamebooster.ui.network

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.thapp.gamebooster.R
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.engines.dns.PrivateDnsMode
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianStateKind
import com.thapp.gamebooster.ui.design.components.ObsidianStateView
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.components.fullSpanItem
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

/** Pestaña DNS: filtro local de dominios (túnel híbrido) y DNS privado (DoT) del sistema. */
internal fun LazyGridScope.dnsTab(
    state: NetworkContract.PrivateDnsState,
    session: NetworkContract.SessionState,
    onIntent: (NetworkContract.Intent) -> Unit,
    onNavigate: (AppRoute) -> Unit,
) {
    localDnsSection(state, session, onIntent)
    fullSpanItem(key = "dns_system_header") {
        ObsidianSectionHeader(
            title = stringResource(R.string.p6_dns_system_title),
            subtitle = stringResource(R.string.p6_dns_system_subtitle),
        )
    }
    if (!state.supportedByAndroid) {
        fullSpanItem(key = "dns_unsupported") {
            ObsidianStateView(
                kind = ObsidianStateKind.Unsupported,
                title = stringResource(R.string.p6_unsupported_device),
                message = stringResource(R.string.p6_dns_unsupported_android),
            )
        }
        return
    }
    fullSpanItem(key = "dns_observed") { ObservedDnsRow(state) }
    if (!state.canApplyDirectly) {
        fullSpanItem(key = "dns_privileged_notice") { PrivilegedNotice(state, onNavigate) }
    } else {
        fullSpanItem(key = "dns_system_controls") { SystemDnsControls(state, onIntent) }
    }
    state.systemFeedback?.let { feedback ->
        fullSpanItem(key = "dns_system_feedback") {
            ObsidianBanner(feedback, tone = if (state.systemFeedbackSuccess) BannerTone.Success else BannerTone.Caution)
        }
    }
    fullSpanItem(key = "dns_open_settings") {
        val context = LocalContext.current
        ObsidianButton(
            label = stringResource(R.string.p6_dns_open_system_settings),
            onClick = { openNetworkSettings(context) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
    }
}

@Composable
private fun ObservedDnsRow(state: NetworkContract.PrivateDnsState) {
    val context = LocalContext.current
    val mode = state.observed?.mode ?: PrivateDnsMode.UNKNOWN
    val tone = when (mode) {
        PrivateDnsMode.HOSTNAME, PrivateDnsMode.OPPORTUNISTIC -> PillTone.Emerald
        PrivateDnsMode.OFF -> PillTone.Neutral
        PrivateDnsMode.UNKNOWN -> PillTone.Amber
    }
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), contentPadding = ObsidianTheme.dimens.Space4) {
        ObsidianListRow(
            title = stringResource(R.string.p6_dns_current_label),
            subtitle = state.observed?.describe(context) ?: stringResource(R.string.common_unknown),
            badge = { ObsidianPill(stringResource(mode.labelRes), tone = tone) },
        )
    }
}

/** En modo Normal Android no deja escribir `Settings.Global`: hace falta ADB inalámbrico o Root. */
@Composable
private fun PrivilegedNotice(state: NetworkContract.PrivateDnsState, onNavigate: (AppRoute) -> Unit) {
    val support = state.feature?.support
    val message = when (support) {
        FeatureSupport.REQUIRES_SHELL -> R.string.net_dns_requires_adb
        FeatureSupport.REQUIRES_ROOT -> R.string.net_dns_requires_root
        FeatureSupport.UNVERIFIED -> R.string.profiles_enable_unverified
        else -> R.string.profiles_enable_none
    }
    val toAdb = support == FeatureSupport.REQUIRES_SHELL
    ObsidianBanner(
        message = stringResource(message),
        tone = BannerTone.Caution,
        actionLabel = if (toAdb) stringResource(R.string.common_open_adb) else null,
        onAction = if (toAdb) ({ onNavigate(AppRoute.Adb) }) else null,
    )
}

@Composable
private fun SystemDnsControls(state: NetworkContract.PrivateDnsState, onIntent: (NetworkContract.Intent) -> Unit) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                MODES.forEach { mode ->
                    ObsidianFilterChip(
                        label = stringResource(mode.labelRes),
                        selected = state.targetMode == mode,
                        onClick = { onIntent(NetworkContract.Intent.SelectPrivateDnsMode(mode)) },
                        enabled = !state.systemBusy,
                    )
                }
            }
            if (state.targetMode == PrivateDnsMode.HOSTNAME) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                    DnsPresets.all.forEach { preset ->
                        ObsidianFilterChip(
                            label = stringResource(preset.labelResource),
                            selected = state.selectedPreset == preset,
                            onClick = { onIntent(NetworkContract.Intent.SelectDnsPreset(preset)) },
                            enabled = !state.systemBusy,
                        )
                    }
                    ObsidianFilterChip(
                        label = stringResource(R.string.vpn_hybrid_custom),
                        selected = state.selectedPreset == null,
                        onClick = { onIntent(NetworkContract.Intent.SelectDnsPreset(null)) },
                        enabled = !state.systemBusy,
                    )
                }
                if (state.selectedPreset == null) {
                    ObsidianTextField(
                        value = state.hostnameDraft,
                        onValueChange = { onIntent(NetworkContract.Intent.UpdatePrivateDnsHostname(it)) },
                        label = stringResource(R.string.p6_dns_hostname_label),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                        enabled = !state.systemBusy,
                    )
                }
            }
            ObsidianButton(
                label = stringResource(R.string.p6_dns_apply_action),
                onClick = { onIntent(NetworkContract.Intent.ApplyPrivateDns) },
                modifier = Modifier.fillMaxWidth(),
                loading = state.systemBusy,
            )
            if (state.lastPlan != null) {
                ObsidianButton(
                    label = stringResource(R.string.p6_dns_restore_previous),
                    onClick = { onIntent(NetworkContract.Intent.RestorePrivateDns) },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                    enabled = !state.systemBusy,
                )
            }
        }
    }
}

private val MODES = listOf(PrivateDnsMode.OFF, PrivateDnsMode.OPPORTUNISTIC, PrivateDnsMode.HOSTNAME)

private val PrivateDnsMode.labelRes: Int
    get() = when (this) {
        PrivateDnsMode.OFF -> R.string.common_off
        PrivateDnsMode.OPPORTUNISTIC -> R.string.p6_dns_mode_auto
        PrivateDnsMode.HOSTNAME -> R.string.p6_dns_mode_hostname
        PrivateDnsMode.UNKNOWN -> R.string.common_unknown
    }

private fun openNetworkSettings(context: Context) {
    val opened = runCatching {
        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!opened) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
