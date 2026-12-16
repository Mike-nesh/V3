package com.thapp.gamebooster.ui.daemon

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianAction
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.components.ObsidianHero
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun DaemonStatusPanel(
    onNavigate: (AppRoute) -> Unit,
    viewModel: DaemonStatusViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
        DaemonStatusHero(state = state, onIntent = viewModel::onIntent)
        if (!state.vipUnlocked) {
            DaemonVipRequiredPanel(onNavigate = onNavigate)
        }
        if (!state.adbConnected && !state.rootAvailable) {
            DaemonConnectionRequiredNotice(onNavigate = onNavigate)
        }
        ObsidianBanner(
            message = state.status,
            tone = if (state.rootAvailable) BannerTone.Success else BannerTone.Info,
        )
        ObsidianSectionHeader(title = stringResource(R.string.adb_daemon_badge))
        DaemonStatusControls(state = state, onIntent = viewModel::onIntent)
    }

    state.pendingConfirmation?.let { action ->
        DaemonConfirmationDialog(action = action, onIntent = viewModel::onIntent)
    }
}

@Composable
private fun DaemonStatusHero(
    state: DaemonStatusState,
    onIntent: (DaemonStatusIntent) -> Unit,
) {
    val (statusRes, statusTone) = when {
        state.rootAvailable -> R.string.root_engine_verified to PillTone.Emerald
        state.adbConnected -> R.string.settings_adb_ready to PillTone.Sky
        else -> R.string.daemon_no_connection to PillTone.Amber
    }
    ObsidianHero(
        title = stringResource(R.string.adb_daemon_title),
        subtitle = stringResource(R.string.adb_daemon_subtitle),
        statusLabel = stringResource(statusRes),
        statusTone = statusTone,
        primaryAction = ObsidianAction(
            label = stringResource(R.string.adb_daemon_btn_root),
            onClick = { onIntent(DaemonStatusIntent.AskConfirmation(DaemonConfirmation.ROOT_START)) },
            icon = ObsidianIcon.Play,
            enabled = !state.working && state.vipUnlocked,
            loading = state.working,
        ),
        footer = {
            Text(
                text = stringResource(R.string.adb_daemon_note),
                style = ObsidianTheme.typography.bodySmall,
                color = ObsidianTheme.colors.TextSecondary,
            )
        },
    )
}

@Composable
private fun DaemonVipRequiredPanel(onNavigate: (AppRoute) -> Unit) {
    ObsidianPanel(modifier = Modifier.fillMaxWidth(), tone = PanelTone.Caution) {
        Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
            ObsidianSectionHeader(
                title = stringResource(R.string.daemon_vip_required_title),
                subtitle = stringResource(R.string.daemon_vip_required_body),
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
private fun DaemonConnectionRequiredNotice(onNavigate: (AppRoute) -> Unit) {
    val dimens = ObsidianTheme.dimens
    Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
        ObsidianBanner(
            message = stringResource(R.string.daemon_connection_required),
            tone = BannerTone.Caution,
        )
        ObsidianPanel(modifier = Modifier.fillMaxWidth(), contentPadding = dimens.Space4) {
            ObsidianListRow(
                title = stringResource(R.string.common_open_adb),
                leadingIcon = ObsidianIcon.Adb,
                trailing = ObsidianTrailing.Chevron,
                onClick = { onNavigate(AppRoute.Adb) },
            )
        }
    }
}

@Composable
private fun DaemonStatusControls(
    state: DaemonStatusState,
    onIntent: (DaemonStatusIntent) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
            ObsidianButton(
                label = stringResource(R.string.adb_daemon_btn_adb),
                onClick = { onIntent(DaemonStatusIntent.AskConfirmation(DaemonConfirmation.ADB_START)) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Tonal,
                icon = ObsidianIcon.Adb,
                enabled = !state.working && state.adbConnected && state.vipUnlocked,
            )
            ObsidianButton(
                label = stringResource(R.string.adb_daemon_btn_inspect),
                onClick = { onIntent(DaemonStatusIntent.Inspect) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Tonal,
                icon = ObsidianIcon.Refresh,
                enabled = !state.working,
            )
            ObsidianButton(
                label = stringResource(R.string.adb_daemon_btn_gbmd),
                onClick = { onIntent(DaemonStatusIntent.InspectProtocol) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
                icon = ObsidianIcon.Diagnostics,
                enabled = !state.working,
            )
            ObsidianButton(
                label = stringResource(R.string.adb_daemon_btn_stop),
                onClick = { onIntent(DaemonStatusIntent.AskConfirmation(DaemonConfirmation.STOP)) },
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Destructive,
                icon = ObsidianIcon.Stop,
                enabled = !state.working,
            )
        }
    }
}

@Composable
private fun DaemonConfirmationDialog(
    action: DaemonConfirmation,
    onIntent: (DaemonStatusIntent) -> Unit,
) {
    val spec = confirmationSpec(action)
    ObsidianDialog(
        title = stringResource(spec.title),
        message = stringResource(spec.message),
        confirmLabel = stringResource(spec.confirm),
        onConfirm = { onIntent(DaemonStatusIntent.ConfirmAction) },
        dismissLabel = stringResource(R.string.common_cancel),
        onDismiss = { onIntent(DaemonStatusIntent.DismissConfirmation) },
        destructive = spec.destructive,
        icon = spec.icon,
    )
}

private class DaemonConfirmationSpec(
    @param:StringRes val title: Int,
    @param:StringRes val message: Int,
    @param:StringRes val confirm: Int,
    val destructive: Boolean,
    val icon: ObsidianIcon,
)

private fun confirmationSpec(action: DaemonConfirmation): DaemonConfirmationSpec = when (action) {
    DaemonConfirmation.ROOT_START -> DaemonConfirmationSpec(
        title = R.string.adb_daemon_dialog_root_title,
        message = R.string.adb_daemon_dialog_root_body,
        confirm = R.string.adb_daemon_confirm_start,
        destructive = false,
        icon = ObsidianIcon.Daemon,
    )
    DaemonConfirmation.ADB_START -> DaemonConfirmationSpec(
        title = R.string.adb_daemon_dialog_adb_title,
        message = R.string.adb_daemon_dialog_adb_body,
        confirm = R.string.adb_daemon_confirm_start,
        destructive = false,
        icon = ObsidianIcon.Adb,
    )
    DaemonConfirmation.STOP -> DaemonConfirmationSpec(
        title = R.string.adb_daemon_dialog_stop_title,
        message = R.string.adb_daemon_dialog_stop_body,
        confirm = R.string.adb_daemon_confirm_stop,
        destructive = true,
        icon = ObsidianIcon.Stop,
    )
}
