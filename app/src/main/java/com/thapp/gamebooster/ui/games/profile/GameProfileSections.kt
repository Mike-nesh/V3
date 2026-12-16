package com.thapp.gamebooster.ui.games.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.domain.models.compat.FeatureSupport
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianStepper
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.network.DnsPresets
import kotlin.math.abs

private const val FPS_STEP = 10
private const val REFRESH_TOLERANCE_HZ = 1f
private val FPS_CHOICES = listOf(30, 60, 90, 120)
private val REFRESH_CHOICES = listOf(60f, 90f, 120f)
private val RESOLUTION_CHOICES = listOf(85, 75)
private const val RESOLUTION_NATIVE = 100

@Composable
internal fun SupportBadge(option: OptionSupport?) {
    val badge = when (option?.support) {
        FeatureSupport.REQUIRES_SHELL -> R.string.profile_badge_adb to PillTone.Amber
        FeatureSupport.REQUIRES_ROOT -> R.string.profile_badge_root to PillTone.Amber
        FeatureSupport.UNVERIFIED -> R.string.profile_badge_unverified to PillTone.Neutral
        FeatureSupport.NOT_SUPPORTED, FeatureSupport.OEM_ONLY ->
            R.string.profile_badge_unavailable to PillTone.Crimson
        else -> null
    }
    if (badge != null) ObsidianPill(stringResource(badge.first), tone = badge.second)
}

@Composable
internal fun OptionLabel(title: String, option: OptionSupport?) {
    val dimens = ObsidianTheme.dimens
    Row(horizontalArrangement = Arrangement.spacedBy(dimens.Space8), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = ObsidianTheme.typography.titleSmall, color = ObsidianTheme.colors.TextPrimary)
        SupportBadge(option)
    }
}

@Composable
internal fun SupportNote(option: OptionSupport?) {
    val text = when (option?.support) {
        FeatureSupport.REQUIRES_SHELL -> R.string.profiles_enable_shell
        FeatureSupport.REQUIRES_ROOT -> R.string.profiles_enable_root
        FeatureSupport.UNVERIFIED -> R.string.profiles_enable_unverified
        FeatureSupport.NOT_SUPPORTED, FeatureSupport.OEM_ONLY -> R.string.profiles_enable_none
        else -> return
    }
    Hint(stringResource(text))
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = ObsidianTheme.typography.bodySmall, color = ObsidianTheme.colors.TextSecondary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Choices(content: @Composable () -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8),
    ) { content() }
}

@Composable
internal fun GraphicsBlock(state: GameProfileContract.State, onIntent: ProfileIntentHandler) {
    val profile = state.profile
    val caps = state.capabilities
    val fpsOk = caps?.resolution.isSelectable()
    val refreshOk = caps?.refresh.isSelectable()
    val resolutionOk = caps?.resolution.isSelectable()
    val rates = REFRESH_CHOICES.filter { hz ->
        caps?.refreshRatesHz?.any { abs(it - hz) < REFRESH_TOLERANCE_HZ } ?: true
    }
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        OptionLabel(stringResource(R.string.profile_fps_label), caps?.resolution)
        Choices {
            ObsidianFilterChip(
                label = stringResource(R.string.ui_no_extra_limit),
                selected = profile.targetFps == null,
                onClick = { onIntent(GameProfileContract.Intent.SetTargetFps(null)) },
            )
            FPS_CHOICES.forEach { fps ->
                ObsidianFilterChip(
                    label = stringResource(R.string.ui_action_1_s_fps_1e285c, fps),
                    selected = profile.targetFps == fps,
                    onClick = { if (fpsOk) onIntent(GameProfileContract.Intent.SetTargetFps(fps)) },
                )
            }
        }
        profile.targetFps?.let { fps ->
            ObsidianStepper(
                value = fps,
                onValueChange = { onIntent(GameProfileContract.Intent.SetTargetFps(it)) },
                label = stringResource(R.string.profile_fps_custom),
                unit = stringResource(R.string.profile_fps_unit),
                min = PROFILE_FPS_MIN,
                max = PROFILE_FPS_MAX,
                step = FPS_STEP,
                enabled = fpsOk,
            )
            Hint(stringResource(R.string.profile_fps_hint))
        }

        OptionLabel(stringResource(R.string.profile_refresh_label), caps?.refresh)
        Choices {
            ObsidianFilterChip(
                label = stringResource(R.string.profile_refresh_auto),
                selected = profile.preferredRefreshRateHz == null,
                onClick = { onIntent(GameProfileContract.Intent.SetRefreshRate(null)) },
            )
            rates.forEach { hz ->
                ObsidianFilterChip(
                    label = stringResource(R.string.p6_diag_hz_value, hz.toInt()),
                    selected = profile.preferredRefreshRateHz == hz,
                    onClick = { if (refreshOk) onIntent(GameProfileContract.Intent.SetRefreshRate(hz)) },
                )
            }
        }
        SupportNote(caps?.refresh)

        OptionLabel(stringResource(R.string.profile_resolution_label), caps?.resolution)
        Choices {
            val current = profile.preferredResolution ?: "$RESOLUTION_NATIVE%"
            ObsidianFilterChip(
                label = stringResource(R.string.ui_original_scale),
                selected = current == "$RESOLUTION_NATIVE%",
                onClick = { onIntent(GameProfileContract.Intent.SetResolutionScale(null)) },
            )
            RESOLUTION_CHOICES.forEach { scale ->
                ObsidianFilterChip(
                    label = stringResource(R.string.home_percent, scale),
                    selected = current == "$scale%",
                    onClick = { if (resolutionOk) onIntent(GameProfileContract.Intent.SetResolutionScale(scale)) },
                )
            }
        }
        SupportNote(caps?.resolution)
    }
}

@Composable
internal fun NetworkBlock(state: GameProfileContract.State, onIntent: ProfileIntentHandler) {
    val dnsOk = state.capabilities?.dns.isSelectable()
    val labels = listOf(
        VpnPolicyChoice.BYPASS to R.string.profile_vpn_bypass,
        VpnPolicyChoice.PRIORITY to R.string.profile_vpn_priority,
        VpnPolicyChoice.NORMAL to R.string.profile_vpn_normal,
    )
    val description = when (state.vpnPolicy) {
        VpnPolicyChoice.BYPASS -> R.string.profile_vpn_bypass_desc
        VpnPolicyChoice.PRIORITY -> R.string.profile_vpn_priority_desc
        VpnPolicyChoice.NORMAL -> R.string.profile_vpn_normal_desc
    }
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        OptionLabel(stringResource(R.string.profile_vpn_label), null)
        Choices {
            labels.forEach { (choice, label) ->
                ObsidianFilterChip(
                    label = stringResource(label),
                    selected = state.vpnPolicy == choice,
                    onClick = { if (!state.isTemplate) onIntent(GameProfileContract.Intent.SetVpnPolicy(choice)) },
                )
            }
        }
        Hint(stringResource(if (state.isTemplate) R.string.profile_vpn_pick_game else description))
        if (state.vpnCustomRule) Hint(stringResource(R.string.profile_vpn_custom_rule))

        OptionLabel(stringResource(R.string.profile_dns_label), state.capabilities?.dns)
        Choices {
            ObsidianFilterChip(
                label = stringResource(R.string.profile_dns_off),
                selected = state.profile.preferredDns == null,
                onClick = { onIntent(GameProfileContract.Intent.SetDns(null)) },
            )
            DnsPresets.all.forEach { provider ->
                ObsidianFilterChip(
                    label = stringResource(provider.labelResource),
                    selected = state.profile.preferredDns == provider.hostname,
                    onClick = { if (dnsOk) onIntent(GameProfileContract.Intent.SetDns(provider.hostname)) },
                )
            }
        }
        SupportNote(state.capabilities?.dns)
    }
}
