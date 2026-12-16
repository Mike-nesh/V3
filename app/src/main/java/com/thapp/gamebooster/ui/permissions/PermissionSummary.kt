package com.thapp.gamebooster.ui.permissions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.domain.models.compat.AuthorizationMode
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
fun PermissionSummary(
    uiState: PermissionsUiState,
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
    showOwnerLink: Boolean = true,
) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val granted = uiState.items.count { it.status == PermissionStatus.GRANTED }
    val total = uiState.items.size
    val complete = total > 0 && granted == total
    val (modeLabel, modeTone) = when (uiState.authMode) {
        AuthorizationMode.ROOT_DIRECT -> R.string.diagnostic_root to PillTone.Crimson
        AuthorizationMode.SHELL_LEGACY, AuthorizationMode.SHELL_TLS -> R.string.shell_mode_adb to PillTone.Sky
        AuthorizationMode.NORMAL, AuthorizationMode.UNAVAILABLE -> R.string.diagnostic_normal to PillTone.Emerald
    }

    ObsidianPanel(
        modifier = modifier.fillMaxWidth(),
        tone = if (complete) PanelTone.Accent else PanelTone.Surface,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                Text(
                    text = stringResource(R.string.settings_exec_active_mode),
                    style = ObsidianTheme.typography.titleMedium,
                    color = colors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                ObsidianPill(label = stringResource(modeLabel), tone = modeTone)
            }
            ObsidianPill(
                label = stringResource(R.string.ui_action_permissions_granted_1_s_of_2_s_fdda5a, granted, total),
                tone = if (complete) PillTone.Emerald else PillTone.Amber,
                icon = if (complete) ObsidianIcon.Check else ObsidianIcon.Permissions,
            )
            if (showOwnerLink) {
                ObsidianListRow(
                    title = stringResource(R.string.shell_title_permissions),
                    leadingIcon = ObsidianIcon.Permissions,
                    trailing = ObsidianTrailing.Chevron,
                    onClick = { onNavigate(AppRoute.Permissions) },
                )
            }
        }
    }
}
