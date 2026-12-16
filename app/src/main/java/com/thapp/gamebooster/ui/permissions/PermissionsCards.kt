@file:OptIn(ExperimentalLayoutApi::class)

package com.thapp.gamebooster.ui.permissions

import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.assist.GameAssistAccessibilityService
import com.thapp.gamebooster.privileged.root.RootEngineCapability
import com.thapp.gamebooster.privileged.root.RootEngineState
import com.thapp.gamebooster.privileged.root.RootImplementation
import com.thapp.gamebooster.privileged.root.RootVerificationStatus
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val ROOT_UID = 0

@Composable
internal fun PermissionsRootAuthorizationCard(
    viewModel: RootAuthorizationViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val isConnecting = state.status == RootVerificationStatus.CONNECTING
    val verified = state.status == RootVerificationStatus.VERIFIED
    val (statusLabel, statusTone) = rootStatusBadge(state.status)

    ObsidianPanel(
        modifier = Modifier.fillMaxWidth(),
        tone = if (verified) PanelTone.Accent else PanelTone.Surface,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.root_engine_title),
                subtitle = stringResource(R.string.root_engine_description),
            )
            ObsidianPill(
                label = stringResource(statusLabel),
                tone = statusTone,
                icon = if (verified) ObsidianIcon.Check else ObsidianIcon.Terminal,
            )
            PermissionsRootVerifiedDetails(state)
            val noticeText = error ?: state.message
            if (noticeText.isNotBlank()) {
                val bannerTone = when {
                    error != null -> BannerTone.Danger
                    verified -> BannerTone.Success
                    else -> BannerTone.Info
                }
                ObsidianBanner(message = noticeText, tone = bannerTone)
            }
            ObsidianButton(
                label = stringResource(if (verified) R.string.root_engine_verify else R.string.root_engine_request),
                onClick = viewModel::verify,
                modifier = Modifier.fillMaxWidth(),
                variant = if (verified) ButtonVariant.Tonal else ButtonVariant.Primary,
                icon = ObsidianIcon.Terminal,
                enabled = !isConnecting,
                loading = isConnecting,
            )
            val canRelease = state.status != RootVerificationStatus.DISCONNECTED &&
                state.status != RootVerificationStatus.PROVIDER_NOT_FOUND
            if (canRelease) {
                ObsidianButton(
                    label = stringResource(R.string.root_engine_release),
                    onClick = viewModel::release,
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                    enabled = !isConnecting,
                )
            }
        }
    }
}

@Composable
private fun PermissionsRootVerifiedDetails(state: RootEngineState) {
    val colors = ObsidianTheme.colors
    val typography = ObsidianTheme.typography
    val dimens = ObsidianTheme.dimens
    if (state.uid != null) {
        Text(
            text = "${stringResource(R.string.root_engine_uid)}: ${state.uid}",
            color = colors.TextSecondary,
            style = typography.bodySmall,
        )
    }
    if (state.uid != ROOT_UID) return
    val provider = when (state.implementation) {
        RootImplementation.MAGISK -> "Magisk"
        RootImplementation.KERNEL_SU -> "KernelSU"
        RootImplementation.APATCH -> "APatch"
        RootImplementation.UNKNOWN -> stringResource(R.string.root_engine_provider_unknown)
    }
    Text(
        text = "${stringResource(R.string.root_engine_provider)}: $provider",
        color = colors.TextSecondary,
        style = typography.bodySmall,
    )
    state.selinuxMode?.let { selinux ->
        Text(
            text = "${stringResource(R.string.root_engine_selinux)}: $selinux",
            color = colors.TextSecondary,
            style = typography.bodySmall,
        )
    }
    Text(
        text = stringResource(R.string.root_engine_capabilities),
        color = colors.TextPrimary,
        style = typography.labelLarge,
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
        verticalArrangement = Arrangement.spacedBy(dimens.Space8),
    ) {
        state.capabilities.forEach { capability ->
            ObsidianPill(
                label = stringResource(capabilityLabel(capability)),
                tone = PillTone.Emerald,
                icon = ObsidianIcon.Check,
            )
        }
    }
}

private fun rootStatusBadge(status: RootVerificationStatus): Pair<Int, PillTone> = when (status) {
    RootVerificationStatus.DISCONNECTED -> R.string.root_engine_disconnected to PillTone.Neutral
    RootVerificationStatus.CONNECTING -> R.string.root_engine_connecting to PillTone.Sky
    RootVerificationStatus.VERIFIED -> R.string.root_engine_verified to PillTone.Emerald
    RootVerificationStatus.PROVIDER_NOT_FOUND -> R.string.root_engine_provider_missing to PillTone.Amber
    RootVerificationStatus.AUTHORIZATION_REQUIRED -> R.string.root_engine_authorization_required to PillTone.Amber
    RootVerificationStatus.WRONG_UID -> R.string.root_engine_wrong_uid to PillTone.Crimson
    RootVerificationStatus.ROOT_SERVICE_UNAVAILABLE -> R.string.root_engine_service_unavailable to PillTone.Amber
    RootVerificationStatus.ERROR -> R.string.root_engine_error to PillTone.Crimson
}

private fun capabilityLabel(capability: RootEngineCapability): Int = when (capability) {
    RootEngineCapability.UID_0_VERIFIED -> R.string.root_engine_capability_uid
    RootEngineCapability.LIBSU_SHELL -> R.string.root_engine_capability_shell
    RootEngineCapability.ROOT_SERVICE_BINDER -> R.string.root_engine_capability_service
    RootEngineCapability.SELINUX_INSPECTION -> R.string.root_engine_capability_selinux
}

@Composable
internal fun PermissionsAssistiveControlsCard(onOpenSystemSettings: (PermissionId) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences(GameAssistAccessibilityService.PREFS, Context.MODE_PRIVATE)
    }
    var consent by remember { mutableStateOf(prefs.getBoolean(GameAssistAccessibilityService.KEY_CONSENT, false)) }
    var overlay by remember { mutableStateOf(prefs.getBoolean(GameAssistAccessibilityService.KEY_OVERLAY, false)) }
    var disclosure by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var enabled by remember { mutableStateOf(isAssistServiceEnabled(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = isAssistServiceEnabled(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    PermissionsAssistiveControlsPanel(
        enabled = enabled,
        consent = consent,
        overlay = overlay,
        prefs = prefs,
        onReviewClick = { disclosure = true },
        onOverlayChange = { overlay = it },
        onRevoke = {
            consent = false
            overlay = false
        },
        onOpenSettings = { onOpenSystemSettings(PermissionId.ACCESSIBILITY) },
    )
    if (disclosure) {
        PermissionsAssistiveDisclosureDialog(
            onAccept = {
                prefs.edit { putBoolean(GameAssistAccessibilityService.KEY_CONSENT, true) }
                consent = true
                disclosure = false
                onOpenSystemSettings(PermissionId.ACCESSIBILITY)
            },
            onDismiss = { disclosure = false },
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun PermissionsAssistiveControlsPanel(
    enabled: Boolean,
    consent: Boolean,
    overlay: Boolean,
    prefs: SharedPreferences,
    onReviewClick: () -> Unit,
    onOverlayChange: (Boolean) -> Unit,
    onRevoke: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    ObsidianPanel(
        modifier = Modifier.fillMaxWidth(),
        tone = if (enabled) PanelTone.Accent else PanelTone.Surface,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.gb2_assist_title),
                subtitle = stringResource(R.string.gb2_assist_description),
            )
            ObsidianPill(
                label = stringResource(if (enabled) R.string.gb2_access_enabled else R.string.gb2_access_disabled),
                tone = if (enabled) PillTone.Emerald else PillTone.Amber,
                icon = if (enabled) ObsidianIcon.Check else ObsidianIcon.Permissions,
            )
            Text(
                text = stringResource(R.string.gb2_access_limitations),
                color = ObsidianTheme.colors.TextSecondary,
                style = ObsidianTheme.typography.bodySmall,
            )
            if (!consent) {
                ObsidianButton(
                    label = stringResource(R.string.gb2_access_review),
                    onClick = onReviewClick,
                    modifier = Modifier.fillMaxWidth(),
                    icon = ObsidianIcon.Shield,
                )
            } else {
                PermissionsAssistiveConsentControls(
                    enabled = enabled,
                    overlay = overlay,
                    prefs = prefs,
                    onOverlayChange = onOverlayChange,
                    onRevoke = onRevoke,
                    onOpenSettings = onOpenSettings,
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun PermissionsAssistiveConsentControls(
    enabled: Boolean,
    overlay: Boolean,
    prefs: SharedPreferences,
    onOverlayChange: (Boolean) -> Unit,
    onRevoke: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    ObsidianButton(
        label = stringResource(R.string.gb2_access_open_settings),
        onClick = onOpenSettings,
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Tonal,
    )
    ObsidianListRow(
        title = stringResource(R.string.gb2_assist_show_controls),
        trailing = ObsidianTrailing.Switch(
            checked = overlay,
            onCheckedChange = { checked ->
                onOverlayChange(checked)
                prefs.edit { putBoolean(GameAssistAccessibilityService.KEY_OVERLAY, checked) }
            },
        ),
        enabled = enabled,
    )
    ObsidianButton(
        label = stringResource(R.string.gb2_access_revoke_consent),
        onClick = {
            onRevoke()
            prefs.edit {
                putBoolean(GameAssistAccessibilityService.KEY_OVERLAY, false)
                putBoolean(GameAssistAccessibilityService.KEY_CONSENT, false)
            }
        },
        modifier = Modifier.fillMaxWidth(),
        variant = ButtonVariant.Outline,
    )
}

@Composable
private fun PermissionsAssistiveDisclosureDialog(onAccept: () -> Unit, onDismiss: () -> Unit) {
    ObsidianDialog(
        title = stringResource(R.string.gb2_access_disclosure_title),
        message = stringResource(R.string.gb2_access_disclosure),
        confirmLabel = stringResource(R.string.gb2_access_accept),
        onConfirm = onAccept,
        dismissLabel = stringResource(R.string.common_cancel),
        onDismiss = onDismiss,
        icon = ObsidianIcon.Shield,
    )
}

@SuppressLint("UseKtx")
private fun isAssistServiceEnabled(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java)
    return manager?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        ?.any {
            it.resolveInfo.serviceInfo.packageName == context.packageName &&
                it.resolveInfo.serviceInfo.name == GameAssistAccessibilityService::class.java.name
        } == true
}
