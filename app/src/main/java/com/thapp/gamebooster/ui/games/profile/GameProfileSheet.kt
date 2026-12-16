package com.thapp.gamebooster.ui.games.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.thapp.gamebooster.R
import com.thapp.gamebooster.session.profile.GameProfile
import com.thapp.gamebooster.ui.design.components.BannerTone
import com.thapp.gamebooster.ui.design.components.ButtonVariant
import com.thapp.gamebooster.ui.design.components.ObsidianBanner
import com.thapp.gamebooster.ui.design.components.ObsidianButton
import com.thapp.gamebooster.ui.design.components.ObsidianDialog
import com.thapp.gamebooster.ui.design.components.ObsidianFilterChip
import com.thapp.gamebooster.ui.design.components.ObsidianListRow
import com.thapp.gamebooster.ui.design.components.ObsidianPanel
import com.thapp.gamebooster.ui.design.components.ObsidianSectionHeader
import com.thapp.gamebooster.ui.design.components.ObsidianSheet
import com.thapp.gamebooster.ui.design.components.ObsidianTrailing
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

internal typealias ProfileIntentHandler = (GameProfileContract.Intent) -> Unit

/** Hoja del editor de perfil. En tablet el mismo contenido va en el panel lateral (`GameProfileContent`). */
@Composable
fun GameProfileSheet(
    state: GameProfileContract.State,
    onIntent: ProfileIntentHandler,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onPlay: (() -> Unit)? = null,
    onRequestDelete: (() -> Unit)? = null,
) {
    ObsidianSheet(title = state.profile.displayName, onDismiss = onDismiss, modifier = modifier) {
        GameProfileContent(state, onIntent, onPlay, onRequestDelete)
    }
}

@Composable
fun GameProfileContent(
    state: GameProfileContract.State,
    onIntent: ProfileIntentHandler,
    onPlay: (() -> Unit)? = null,
    onRequestDelete: (() -> Unit)? = null,
) {
    val dimens = ObsidianTheme.dimens
    if (state.showRecoveryConfirmation) {
        ObsidianDialog(
            title = stringResource(R.string.ui_recover_profiles),
            message = stringResource(R.string.ui_recover_profiles_explanation),
            confirmLabel = stringResource(R.string.ui_backup_and_reset),
            onConfirm = { onIntent(GameProfileContract.Intent.ConfirmStorageRecovery) },
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { onIntent(GameProfileContract.Intent.CancelStorageRecovery) },
            destructive = true,
        )
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(dimens.SectionGap)) {
        state.storageError?.let {
            ObsidianBanner(
                message = it,
                tone = BannerTone.Danger,
                actionLabel = stringResource(R.string.profile_storage_recover),
                onAction = { onIntent(GameProfileContract.Intent.RequestStorageRecovery) },
            )
        }
        if (state.isTemplate) {
            ObsidianBanner(message = stringResource(R.string.profiles_default_notice), tone = BannerTone.Info)
        }
        state.statusMessage?.let { ObsidianBanner(message = it, tone = BannerTone.Caution) }
        Block(R.string.profile_block_performance) { PerformanceBlock(state, onIntent) }
        Block(R.string.profile_block_graphics) { GraphicsBlock(state, onIntent) }
        Block(R.string.profile_block_network) { NetworkBlock(state, onIntent) }
        onPlay?.let { ObsidianButton(stringResource(R.string.profile_action_play), it, Modifier.fillMaxWidth()) }
        ObsidianButton(
            label = stringResource(R.string.profile_action_reset),
            onClick = { onIntent(GameProfileContract.Intent.ResetToDefault) },
            modifier = Modifier.fillMaxWidth(),
            variant = ButtonVariant.Tonal,
        )
        onRequestDelete?.let {
            ObsidianButton(
                label = stringResource(R.string.profile_action_delete),
                onClick = it,
                modifier = Modifier.fillMaxWidth(),
                variant = ButtonVariant.Destructive,
            )
        }
    }
}

@Composable
private fun Block(titleRes: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space8)) {
        ObsidianSectionHeader(title = stringResource(titleRes))
        ObsidianPanel(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) { content() }
        }
    }
}

@Composable
private fun PerformanceBlock(state: GameProfileContract.State, onIntent: ProfileIntentHandler) {
    val dnd = state.capabilities?.dnd
    PresetChoices(state.profile, onIntent)
    ObsidianListRow(
        title = stringResource(R.string.profile_dnd_title),
        subtitle = stringResource(R.string.profile_dnd_desc),
        badge = { SupportBadge(dnd) },
        enabled = dnd.isSelectable(),
        trailing = ObsidianTrailing.Switch(state.profile.doNotDisturbEnabled) {
            onIntent(GameProfileContract.Intent.SetDnd(it))
        },
    )
    SupportNote(dnd)
    ObsidianListRow(
        title = stringResource(R.string.profile_autoshield_title),
        subtitle = stringResource(R.string.profile_autoshield_desc),
        trailing = ObsidianTrailing.Switch(state.autoShield) { onIntent(GameProfileContract.Intent.SetAutoShield(it)) },
    )
    PriorityChoices(state.profile, onIntent)
}

@Composable
internal fun PriorityChoices(profile: GameProfile, onIntent: ProfileIntentHandler) {
    val options = listOf(
        GameProfile.ThermalMode.SYSTEM_DEFAULT to R.string.profile_priority_system,
        GameProfile.ThermalMode.BALANCED to R.string.profile_priority_balanced,
        GameProfile.ThermalMode.PERFORMANCE to R.string.profile_priority_high,
    )
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        OptionLabel(stringResource(R.string.profile_priority_label), null)
        Choices {
            options.forEach { (mode, label) ->
                ObsidianFilterChip(
                    label = stringResource(label),
                    selected = profile.thermalMode == mode,
                    onClick = { onIntent(GameProfileContract.Intent.SetPriority(mode)) },
                )
            }
        }
    }
}

@Composable
internal fun PresetChoices(profile: GameProfile, onIntent: ProfileIntentHandler) {
    val options = listOf(
        ProfilePreset.BALANCED to R.string.profile_preset_balanced,
        ProfilePreset.COMPETITIVE to R.string.profile_preset_competitive,
        ProfilePreset.SAVER to R.string.profile_preset_saver,
    )
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.ItemGap)) {
        OptionLabel(stringResource(R.string.profile_preset_label), null)
        Choices {
            options.forEach { (preset, label) ->
                ObsidianFilterChip(
                    label = stringResource(label),
                    selected = profile.preset() == preset,
                    onClick = { onIntent(GameProfileContract.Intent.ApplyPreset(preset)) },
                )
            }
        }
    }
}
