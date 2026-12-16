@file:OptIn(ExperimentalLayoutApi::class)

package com.thapp.gamebooster.ui.permissions

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.privileged.AuthorizationChannelPolicy.PreferredChannel
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
internal fun PermissionsPreferredChannelSelector(
    selected: PreferredChannel,
    enabled: Boolean,
    onSelect: (PreferredChannel) -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val shell = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        PreferredChannel.SHELL_LEGACY
    } else {
        PreferredChannel.SHELL_TLS
    }

    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianSectionHeader(title = stringResource(R.string.settings_exec_channel))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                listOf(
                    PreferredChannel.AUTO to R.string.p6_dns_mode_auto,
                    PreferredChannel.NORMAL to R.string.diagnostic_normal,
                    shell to R.string.shell_mode_adb,
                    PreferredChannel.ROOT to R.string.diagnostic_root,
                ).forEach { (channel, title) ->
                    ObsidianFilterChip(
                        label = stringResource(title),
                        selected = selected == channel,
                        onClick = { onSelect(channel) },
                        enabled = enabled,
                    )
                }
            }
            Text(
                text = stringResource(R.string.settings_channel_root_hint),
                style = ObsidianTheme.typography.bodySmall,
                color = ObsidianTheme.colors.TextSecondary,
            )
        }
    }
}
