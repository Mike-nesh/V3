package com.thapp.gamebooster.ui.games

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.session.profile.GameProfile
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianExpandableRow
import com.thapp.gamebooster.ui.design.components.ObsidianGlyph
import com.thapp.gamebooster.ui.design.components.ObsidianIcon
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianPill
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.components.PillTone
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme
import com.thapp.gamebooster.ui.games.GamesContract.Intent
import kotlin.math.roundToInt

@Composable
internal fun GameItemPanel(
    game: InstalledGame,
    state: GamesContract.State,
    onIntent: (Intent) -> Unit,
    loadIcon: suspend (String) -> ImageBitmap?,
) {
    val dimens = ObsidianTheme.dimens
    val isProtected = game.packageName in state.neverOptimizePackages
    var expanded by rememberSaveable(game.packageName) { mutableStateOf(false) }
    val icon by produceState<ImageBitmap?>(null, game.packageName) { value = loadIcon(game.packageName) }

    ObsidianPanel(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val bitmap = icon
                if (bitmap == null) {
                    ObsidianGlyph(ObsidianIcon.Games, contentDescription = null, size = dimens.TouchMin)
                } else {
                    Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(dimens.TouchMin))
                }
                Column(verticalArrangement = Arrangement.spacedBy(dimens.Space4)) {
                    Text(
                        text = game.label,
                        style = ObsidianTheme.typography.titleMedium,
                        color = ObsidianTheme.colors.TextPrimary,
                    )
                    GamePills(game, state, isProtected)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                ObsidianButton(
                    label = stringResource(R.string.lib_play),
                    onClick = { onIntent(Intent.StartSessionAndLaunch(game)) },
                    modifier = Modifier.weight(1f),
                    icon = ObsidianIcon.Play,
                    enabled = !state.isLaunching,
                )
                ObsidianButton(
                    label = stringResource(R.string.lib_profile),
                    onClick = { onIntent(Intent.OpenProfile(game)) },
                    modifier = Modifier.weight(1f),
                    variant = ButtonVariant.Tonal,
                )
            }
            ObsidianExpandableRow(
                title = stringResource(R.string.ui_more_game_options),
                expanded = expanded,
                onExpandedChange = { expanded = it },
            ) {
                ObsidianListRow(
                    title = stringResource(R.string.games_open_game),
                    onClick = { onIntent(Intent.OpenGame(game.packageName)) },
                )
                ObsidianListRow(
                    title = stringResource(R.string.games_never_optimize),
                    subtitle = stringResource(R.string.games_never_optimize_hint),
                    trailing = ObsidianTrailing.Switch(isProtected) {
                        onIntent(Intent.SetNeverOptimize(game.packageName, it))
                    },
                )
                if (game.isManuallyAdded) {
                    ObsidianListRow(
                        title = stringResource(R.string.lib_remove_manual),
                        onClick = { onIntent(Intent.RemoveManualGame(game.packageName)) },
                    )
                }
                ObsidianListRow(
                    title = stringResource(R.string.ui_remove_from_collection),
                    onClick = { onIntent(Intent.HideGame(game.packageName)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GamePills(game: InstalledGame, state: GamesContract.State, isProtected: Boolean) {
    val profile: GameProfile? = state.profiles[game.packageName]
    val gap = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)
    FlowRow(horizontalArrangement = gap, verticalArrangement = gap) {
        if (state.activeSessionPackage == game.packageName) {
            ObsidianPill(label = stringResource(R.string.lib_pill_active), tone = PillTone.Emerald)
        }
        if (state.foregroundGamePackage == game.packageName) {
            ObsidianPill(label = stringResource(R.string.games_in_foreground), tone = PillTone.Emerald)
        }
        if (profile != null) {
            ObsidianPill(label = stringResource(R.string.lib_pill_profile), tone = PillTone.Sky)
            profile.preferredRefreshRateHz?.let {
                ObsidianPill(label = stringResource(R.string.lib_pill_hz, it.roundToInt()), tone = PillTone.Sky)
            }
            if (profile.preferredDns != null) {
                ObsidianPill(label = stringResource(R.string.lib_pill_dns), tone = PillTone.Sky)
            }
        }
        if (isProtected) ObsidianPill(label = stringResource(R.string.lib_pill_protected), tone = PillTone.Amber)
        if (game.isManuallyAdded) ObsidianPill(label = stringResource(R.string.lib_pill_manual))
    }
}
