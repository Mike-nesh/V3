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
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianGlyph
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PanelTone
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

@Composable
fun PermissionRow(
    item: PermissionUiModel,
    onOpenSystemSettings: (PermissionId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = ObsidianTheme.dimens
    val colors = ObsidianTheme.colors
    val granted = item.status == PermissionStatus.GRANTED
    val statusBadge = permissionStatusBadge(item.status)

    ObsidianPanel(
        modifier = modifier.fillMaxWidth(),
        tone = if (granted) PanelTone.Surface else PanelTone.Elevated,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
            ) {
                ObsidianGlyph(
                    icon = permissionIcon(item.id),
                    contentDescription = null,
                    tint = if (granted) colors.Emerald else colors.TextSecondary,
                    size = dimens.Space20,
                )
                Text(
                    text = stringResource(item.titleRes),
                    style = ObsidianTheme.typography.titleMedium,
                    color = colors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                ObsidianPill(
                    label = stringResource(statusBadge.labelRes),
                    tone = statusBadge.tone,
                    icon = statusBadge.icon,
                )
            }
            Text(
                text = stringResource(item.descriptionRes),
                style = ObsidianTheme.typography.bodyMedium,
                color = colors.TextSecondary,
            )
            val actionLabelRes = if (granted) R.string.screen_review_permission else R.string.screen_open_settings
            ObsidianButton(
                label = stringResource(actionLabelRes),
                onClick = { onOpenSystemSettings(item.id) },
                modifier = Modifier.fillMaxWidth(),
                variant = if (granted) ButtonVariant.Outline else ButtonVariant.Primary,
                enabled = item.canOpenSystemSettings,
            )
        }
    }
}

private class PermissionBadgeSpec(
    val labelRes: Int,
    val tone: PillTone,
    val icon: ObsidianIcon,
)

private fun permissionStatusBadge(status: PermissionStatus): PermissionBadgeSpec = when (status) {
    PermissionStatus.GRANTED ->
        PermissionBadgeSpec(R.string.screen_granted, PillTone.Emerald, ObsidianIcon.Check)
    PermissionStatus.NOT_GRANTED ->
        PermissionBadgeSpec(R.string.screen_not_granted, PillTone.Amber, ObsidianIcon.Warning)
    PermissionStatus.NOT_AVAILABLE ->
        PermissionBadgeSpec(R.string.common_unavailable, PillTone.Neutral, ObsidianIcon.Info)
    PermissionStatus.REQUIRES_USER_ACTION ->
        PermissionBadgeSpec(R.string.screen_attention_needed, PillTone.Amber, ObsidianIcon.Warning)
}

private fun permissionIcon(id: PermissionId): ObsidianIcon = when (id) {
    PermissionId.OVERLAY -> ObsidianIcon.System
    PermissionId.USAGE_ACCESS -> ObsidianIcon.Diagnostics
    PermissionId.DO_NOT_DISTURB -> ObsidianIcon.Shield
    PermissionId.NOTIFICATIONS -> ObsidianIcon.Info
    PermissionId.BATTERY_OPTIMIZATION -> ObsidianIcon.Battery
    PermissionId.ACCESSIBILITY -> ObsidianIcon.Permissions
}
