package com.thapp.gamebooster.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.thapp.gamebooster.ui.design.components.ObsidianGlyph
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianPressable
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

/** Barra inferior de 4 pestanas (`Compact`). */
@Composable
internal fun ShellNavigationBar(
    selected: AppRoute?,
    onSelect: (AppRoute) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    Column(modifier.fillMaxWidth().background(colors.Surface)) {
        Box(Modifier.fillMaxWidth().height(dimens.BorderHairline).background(colors.Border))
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(insets)
                .padding(horizontal = dimens.Space8, vertical = dimens.Space4)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(dimens.Space4),
        ) {
            AppRoute.tabs.forEach { tab ->
                NavigationItem(tab, tab == selected, { onSelect(tab) }, Modifier.weight(1f))
            }
        }
    }
}

/** Rail lateral (`Medium`/`Expanded`). Se desplaza si la letra es muy grande. */
@Composable
internal fun ShellNavigationRail(selected: AppRoute?, onSelect: (AppRoute) -> Unit) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)
    Row(Modifier.fillMaxHeight().background(colors.Surface)) {
        Column(
            Modifier
                .windowInsetsPadding(insets)
                .width(dimens.NavRailWidth)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(dimens.Space4)
                .selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimens.Space8, Alignment.CenterVertically),
        ) {
            AppRoute.tabs.forEach { tab ->
                NavigationItem(tab, tab == selected, { onSelect(tab) }, Modifier.fillMaxWidth())
            }
        }
        Box(Modifier.fillMaxHeight().width(dimens.BorderHairline).background(colors.Border))
    }
}

@Composable
private fun NavigationItem(tab: AppRoute, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    ObsidianPressable(
        shape = ObsidianTheme.shapes.Control,
        container = if (isSelected) colors.EmeraldSoft else Color.Transparent,
        contentColor = if (isSelected) colors.Emerald else colors.TextSecondary,
        modifier = modifier
            .heightIn(min = dimens.TouchMin)
            .semantics { selected = isSelected },
        onClick = onClick,
        role = Role.Tab,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = dimens.Space2, vertical = dimens.Space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimens.Space4),
        ) {
            ObsidianGlyph(icon = tab.icon(), contentDescription = null)
            Text(
                text = stringResource(tab.labelRes),
                style = ObsidianTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun AppRoute.icon(): ObsidianIcon = when (this) {
    AppRoute.Home -> ObsidianIcon.Home
    AppRoute.Games -> ObsidianIcon.Games
    AppRoute.Network -> ObsidianIcon.Network
    else -> ObsidianIcon.System
}
