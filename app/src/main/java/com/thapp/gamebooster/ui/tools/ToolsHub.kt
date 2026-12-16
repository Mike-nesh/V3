package com.thapp.gamebooster.ui.tools

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ObsidianGlyph
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianScreenFeed
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

private const val GRID_COLUMNS = 2
private const val DESCRIPTION_MAX_LINES = 3

private data class ToolEntry(
    val route: AppRoute,
    val icon: ObsidianIcon,
    @param:StringRes val descriptionRes: Int,
)

private val TOOL_ENTRIES = listOf(
    ToolEntry(AppRoute.Monitor, ObsidianIcon.Cpu, R.string.shell_tool_monitoring_desc),
    ToolEntry(AppRoute.Catalog, ObsidianIcon.Boost, R.string.shell_tool_catalog_desc),
    ToolEntry(AppRoute.Permissions, ObsidianIcon.Permissions, R.string.shell_tool_permissions_desc),
    ToolEntry(AppRoute.Adb, ObsidianIcon.Adb, R.string.shell_tool_adb_desc),
    ToolEntry(AppRoute.Daemon, ObsidianIcon.Daemon, R.string.adb_daemon_subtitle),
    ToolEntry(AppRoute.Diagnostics, ObsidianIcon.Diagnostics, R.string.shell_tool_diagnostics_desc),
    ToolEntry(AppRoute.Rewards, ObsidianIcon.Vip, R.string.shell_tool_rewards_desc),
)

@Composable
fun ToolsHub(
    onNavigate: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ToolsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ObsidianScreenFeed(
        modifier = modifier,
        columns = GRID_COLUMNS,
        header = {
            ObsidianSectionHeader(
                title = stringResource(R.string.neon_nav_tools),
                subtitle = stringResource(R.string.shell_tools_subtitle),
            )
        },
    ) {
        items(TOOL_ENTRIES, key = { it.route.route }) { entry ->
            ToolsEntryCard(
                entry = entry,
                statusBadge = state.statuses[entry.route],
                onClick = { onNavigate(entry.route) },
            )
        }
    }
}

@Composable
private fun ToolsEntryCard(
    entry: ToolEntry,
    statusBadge: ToolStatusBadge?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val iconTint = when (statusBadge?.tone) {
        PillTone.Emerald -> colors.Emerald
        PillTone.Sky -> colors.Sky
        PillTone.Amber -> colors.Amber
        PillTone.Crimson -> colors.Crimson
        PillTone.Neutral, null -> colors.TextSecondary
    }
    ObsidianPanel(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
        ) {
            ObsidianGlyph(
                icon = entry.icon,
                contentDescription = null,
                tint = iconTint,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(dimens.Space4),
            ) {
                Text(
                    text = stringResource(entry.route.titleRes),
                    style = ObsidianTheme.typography.titleSmall,
                    color = colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(entry.descriptionRes),
                    style = ObsidianTheme.typography.bodySmall,
                    color = colors.TextSecondary,
                    maxLines = DESCRIPTION_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                statusBadge?.let { badge ->
                    ToolsStatusPill(badge = badge)
                }
            }
            ObsidianGlyph(
                icon = ObsidianIcon.ChevronRight,
                contentDescription = null,
                tint = colors.TextMuted,
                size = dimens.Space20,
            )
        }
    }
}

@Composable
private fun ToolsStatusPill(badge: ToolStatusBadge) {
    val label = when {
        badge.arg1 != null && badge.arg2 != null ->
            stringResource(badge.labelRes, badge.arg1, badge.arg2)
        badge.arg1 != null -> stringResource(badge.labelRes, badge.arg1)
        else -> stringResource(badge.labelRes)
    }
    ObsidianPill(
        label = label,
        tone = badge.tone,
    )
}
