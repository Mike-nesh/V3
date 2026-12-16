package com.thapp.gamebooster.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.thapp.gamebooster.R
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianIconButton
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.navigation.AppRoute

@Composable
internal fun ShellTopBar(
    current: AppRoute,
    mode: ShellContract.Mode,
    vipActive: Boolean,
    onBack: () -> Unit,
    onSettings: () -> Unit,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Column(Modifier.fillMaxWidth().background(colors.Base).windowInsetsPadding(insets)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = dimens.TouchMin + dimens.Space16)
                .padding(horizontal = dimens.Space8, vertical = dimens.Space8),
            horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!current.isTab) {
                ObsidianIconButton(ObsidianIcon.Back, stringResource(R.string.common_back), onBack)
            }
            Column(
                Modifier.weight(1f).padding(start = if (current.isTab) dimens.Space8 else dimens.Space2),
                verticalArrangement = Arrangement.spacedBy(dimens.Space4),
            ) {
                Text(
                    text = stringResource(current.titleRes),
                    style = ObsidianTheme.typography.titleLarge,
                    color = colors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                ModePills(mode, vipActive)
            }
            ObsidianIconButton(
                icon = ObsidianIcon.Settings,
                contentDescription = stringResource(R.string.shell_title_settings),
                onClick = onSettings,
                tone = if (current == AppRoute.Settings) PillTone.Emerald else PillTone.Neutral,
            )
        }
        Box(Modifier.fillMaxWidth().height(dimens.BorderHairline).background(colors.Border))
    }
}

@Composable
private fun ModePills(mode: ShellContract.Mode, vipActive: Boolean) {
    val (label, tone) = when (mode) {
        ShellContract.Mode.Root -> stringResource(R.string.diagnostic_root) to PillTone.Crimson
        ShellContract.Mode.Adb -> stringResource(R.string.shell_mode_adb) to PillTone.Sky
        ShellContract.Mode.Normal -> stringResource(R.string.diagnostic_normal) to PillTone.Emerald
    }
    val vipLabel = stringResource(R.string.shell_mode_vip)
    val description = stringResource(
        R.string.shell_mode_description,
        if (vipActive) "$label, $vipLabel" else label,
    )
    Row(
        Modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4),
    ) {
        ObsidianPill(label, tone = tone)
        if (vipActive) ObsidianPill(vipLabel, tone = PillTone.Amber, icon = ObsidianIcon.Vip)
    }
}
