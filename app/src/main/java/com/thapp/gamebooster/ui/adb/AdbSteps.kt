package com.thapp.gamebooster.ui.adb

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import com.thapp.gamebooster.R
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbNotificationPairingState
import com.thapp.gamebooster.infrastructure.adb_wireless.AdbPairingState
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianExpandableRow
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val CODE_DIGITS = 6
private const val DEFAULT_LEGACY_PORT = "5555"

internal enum class AdbStepStatus(val labelRes: Int, val tone: PillTone) {
    DONE(R.string.common_done, PillTone.Emerald),
    CURRENT(R.string.adb_ui_step_current, PillTone.Sky),
    PENDING(R.string.adb_ui_step_pending, PillTone.Neutral),
}

internal fun adbStepStatuses(done: List<Boolean>): List<AdbStepStatus> {
    val lastDone = done.indexOfLast { it }
    val current = (lastDone + 1).takeIf { it < done.size }
    return done.indices.map { index ->
        when {
            index <= lastDone -> AdbStepStatus.DONE
            index == current -> AdbStepStatus.CURRENT
            else -> AdbStepStatus.PENDING
        }
    }
}

@Composable
private fun AdbStepCard(
    title: String,
    subtitle: String,
    status: AdbStepStatus,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    var expanded by rememberSaveable(status) { mutableStateOf(status == AdbStepStatus.CURRENT) }
    val panelTone = if (status == AdbStepStatus.CURRENT) PanelTone.Elevated else PanelTone.Surface
    ObsidianPanel(tone = panelTone, contentPadding = dimens.Space4) {
        ObsidianExpandableRow(
            title = title,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            subtitle = if (expanded) null else subtitle,
            badge = {
                ObsidianPill(
                    label = stringResource(status.labelRes),
                    tone = status.tone,
                    icon = if (status == AdbStepStatus.DONE) ObsidianIcon.Check else null,
                )
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
                Text(
                    text = subtitle,
                    color = ObsidianTheme.colors.TextSecondary,
                    style = ObsidianTheme.typography.bodyMedium,
                )
                content()
            }
        }
    }
}

@Composable
internal fun AdbTlsEnableStep(status: AdbStepStatus, actions: AdbScreenActions) {
    AdbStepCard(
        title = stringResource(R.string.adb_ui_step1_tls_title),
        subtitle = stringResource(R.string.adb_ui_step1_tls_subtitle),
        status = status,
    ) {
        ObsidianButton(
            label = stringResource(R.string.adb_ui_btn_open_dev_settings),
            onClick = actions.openDeveloperSettings,
            modifier = Modifier.fillMaxWidth(),
            variant = if (status == AdbStepStatus.DONE) ButtonVariant.Tonal else ButtonVariant.Primary,
            icon = ObsidianIcon.Settings,
        )
        AdbStepNote(stringResource(R.string.adb_ui_step1_tls_note))
    }
}

@Composable
internal fun AdbTlsPairStep(state: AdbSetupStepsState, status: AdbStepStatus, actions: AdbScreenActions) {
    val notification = state.notification
    val listening = notification is AdbNotificationPairingState.Searching ||
        notification is AdbNotificationPairingState.Ready ||
        notification is AdbNotificationPairingState.Pairing
    AdbStepCard(
        title = stringResource(R.string.adb_ui_step2_title),
        subtitle = stringResource(R.string.adb_ui_step2_subtitle),
        status = status,
    ) {
        ObsidianButton(
            label = stringResource(R.string.adb_ui_btn_pair_notification),
            onClick = actions.pairFromNotification,
            modifier = Modifier.fillMaxWidth(),
            variant = if (status == AdbStepStatus.DONE) ButtonVariant.Tonal else ButtonVariant.Primary,
            icon = ObsidianIcon.Adb,
            enabled = state.vipUnlocked && !listening,
            loading = listening,
        )
        ObsidianPill(
            label = adbNotificationLabel(notification),
            tone = adbNotificationTone(notification),
        )
        if (listening) {
            ObsidianButton(
                label = stringResource(R.string.adb_ui_btn_cancel_notification),
                onClick = actions.cancelNotification,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Outline,
                icon = ObsidianIcon.Close,
            )
        }
        ObsidianButton(
            label = stringResource(R.string.adb_ui_btn_allow_notifications),
            onClick = actions.openNotificationSettings,
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Tonal,
            icon = ObsidianIcon.Permissions,
        )
        AdbStepNote(stringResource(R.string.adb_ui_step2_note))
        AdbManualPairing(
            pairing = state.pairing == AdbPairingState.Pairing,
            vipUnlocked = state.vipUnlocked,
            message = state.message,
            onPair = actions.pairManually,
        )
    }
}

@Composable
private fun AdbManualPairing(
    pairing: Boolean,
    vipUnlocked: Boolean,
    message: String,
    onPair: (String, CharArray) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var port by rememberSaveable { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    ObsidianPanel(tone = PanelTone.Surface, contentPadding = ObsidianTheme.dimens.Space4) {
        ObsidianExpandableRow(
            title = stringResource(R.string.adb_ui_manual_pair_title),
            expanded = open,
            onExpandedChange = { open = it },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
                AdbStepNote(stringResource(R.string.adb_ui_manual_pair_hint))
                AdbPortSelector(
                    value = port,
                    onValueChange = { port = it },
                    labelRes = R.string.adb_ui_pair_port_label,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !pairing,
                )
                ObsidianTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(CODE_DIGITS) },
                    label = stringResource(R.string.adb_ui_pair_code_label),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isSecret = true,
                    enabled = !pairing,
                )
                ObsidianButton(
                    label = stringResource(
                        if (pairing) R.string.adb_ui_btn_pairing else R.string.adb_ui_btn_pair_manual,
                    ),
                    onClick = {
                        onPair(port, code.toCharArray())
                        code = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Primary,
                    icon = ObsidianIcon.Lock,
                    enabled = vipUnlocked && !pairing && port.isNotEmpty() && code.length == CODE_DIGITS,
                    loading = pairing,
                )
                ObsidianBanner(message = message, tone = BannerTone.Info)
            }
        }
    }
}

@Composable
internal fun AdbTlsConnectStep(state: AdbSetupStepsState, status: AdbStepStatus, actions: AdbScreenActions) {
    var port by rememberSaveable { mutableStateOf("") }
    AdbStepCard(
        title = stringResource(R.string.adb_ui_step3_title),
        subtitle = stringResource(R.string.adb_ui_step3_subtitle),
        status = status,
    ) {
        AdbPortSelector(
            value = port,
            onValueChange = { port = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.connecting,
        )
        ObsidianButton(
            label = stringResource(
                if (state.connecting) R.string.adb_ui_btn_verifying else R.string.adb_ui_btn_retry_connect,
            ),
            onClick = { actions.connect(port) },
            modifier = Modifier.fillMaxWidth(),
            variant = if (status == AdbStepStatus.CURRENT) ButtonVariant.Primary else ButtonVariant.Tonal,
            icon = ObsidianIcon.Refresh,
            enabled = state.vipUnlocked && !state.connecting,
            loading = state.connecting,
        )
        ObsidianBanner(
            message = state.connectionMessage,
            tone = if (state.verified) BannerTone.Success else BannerTone.Info,
        )
        AdbStepNote(stringResource(R.string.adb_ui_step3_note))
    }
}

@Composable
internal fun AdbLegacyEnableStep(status: AdbStepStatus) {
    AdbStepCard(
        title = stringResource(R.string.adb_ui_step1_legacy_title),
        subtitle = stringResource(R.string.adb_ui_step1_legacy_subtitle),
        status = status,
    ) {
        ObsidianPanel(tone = PanelTone.Surface) {
            Text(
                text = stringResource(R.string.adb_ui_step1_legacy_commands),
                color = ObsidianTheme.colors.Sky,
                fontFamily = FontFamily.Monospace,
                style = ObsidianTheme.typography.bodyMedium,
            )
        }
        AdbStepNote(stringResource(R.string.adb_ui_step1_legacy_note))
        ObsidianBanner(
            message = stringResource(R.string.adb_ui_step1_legacy_security),
            tone = BannerTone.Caution,
        )
    }
}

@Composable
internal fun AdbLegacyConnectStep(state: AdbSetupStepsState, status: AdbStepStatus, actions: AdbScreenActions) {
    var port by rememberSaveable { mutableStateOf(DEFAULT_LEGACY_PORT) }
    AdbStepCard(
        title = stringResource(R.string.adb_ui_step2_legacy_title),
        subtitle = stringResource(R.string.adb_ui_step2_legacy_subtitle),
        status = status,
    ) {
        AdbPortSelector(
            value = port,
            onValueChange = { port = it },
            labelRes = R.string.adb_ui_legacy_port_label,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.connecting,
        )
        ObsidianButton(
            label = stringResource(
                if (state.connecting) R.string.adb_ui_btn_verifying else R.string.adb_ui_btn_connect_legacy,
            ),
            onClick = { actions.connect(port) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Primary,
            icon = ObsidianIcon.Terminal,
            enabled = state.vipUnlocked && !state.connecting,
            loading = state.connecting,
        )
        ObsidianBanner(
            message = state.connectionMessage,
            tone = if (state.verified) BannerTone.Success else BannerTone.Info,
        )
    }
}

@Composable
private fun AdbStepNote(text: String) {
    Text(
        text = text,
        color = ObsidianTheme.colors.TextSecondary,
        style = ObsidianTheme.typography.bodySmall,
    )
}
