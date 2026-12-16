package com.thapp.gamebooster.ui.daemon.commands

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianTextField
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
@Suppress("LongParameterList")
internal fun DaemonCommandRow(
    tool: DaemonTool,
    busy: Boolean,
    enabled: Boolean,
    result: String?,
    rootRequired: Boolean,
    onSend: (Map<String, String>) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val values = remember(tool.id) {
        mutableStateMapOf<String, String>().apply { tool.fields.forEach { put(it.key, it.default) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
        tool.fields.forEach { field ->
            ObsidianTextField(
                value = values[field.key].orEmpty(),
                onValueChange = { values[field.key] = it },
                label = field.key,
                singleLine = true,
                enabled = !busy,
            )
        }
        if (rootRequired) {
            ObsidianBanner(
                message = stringResource(R.string.daemon_root_required),
                tone = BannerTone.Caution,
            )
        }
        ObsidianButton(
            label = stringResource(if (busy) R.string.daemon_tools_sending else R.string.daemon_tools_send),
            onClick = { onSend(values.toMap()) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Tonal,
            icon = ObsidianIcon.Terminal,
            enabled = enabled,
            loading = busy,
        )
        result?.let { output ->
            ObsidianPanel(
                modifier = Modifier.fillMaxWidth(),
                tone = PanelTone.Elevated,
                contentPadding = dimens.Space12,
            ) {
                Text(
                    text = output,
                    style = ObsidianTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = ObsidianTheme.colors.TextSecondary,
                )
            }
        }
    }
}
