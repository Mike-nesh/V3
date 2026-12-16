package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import com.thapp.gamebooster.ui.design.tokens.ObsidianColors
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

/** Tonos funcionales compartidos por pills, metricas, iconos y heroes. Cada tono comunica un estado. */
enum class PillTone { Neutral, Emerald, Sky, Amber, Crimson }

/** Par acento + fondo suave de un [PillTone]. Unica tabla tono -> color del kit. */
@Immutable
internal class ToneColors(val accent: Color, val soft: Color)

internal fun PillTone.toneColors(colors: ObsidianColors): ToneColors = when (this) {
    PillTone.Neutral -> ToneColors(colors.TextSecondary, colors.Elevated)
    PillTone.Emerald -> ToneColors(colors.Emerald, colors.EmeraldSoft)
    PillTone.Sky -> ToneColors(colors.Sky, colors.SkySoft)
    PillTone.Amber -> ToneColors(colors.Amber, colors.AmberSoft)
    PillTone.Crimson -> ToneColors(colors.Crimson, colors.CrimsonSoft)
}

/** Unico badge / estado del kit. No es interactivo (por eso no exige 48 dp). */
@Composable
fun ObsidianPill(
    label: String,
    modifier: Modifier = Modifier,
    tone: PillTone = PillTone.Neutral,
    icon: ObsidianIcon? = null,
) {
    val dimens = ObsidianTheme.dimens
    val palette = tone.toneColors(ObsidianTheme.colors)
    Row(
        modifier = modifier
            .clip(ObsidianTheme.shapes.Pill)
            .background(palette.soft)
            .padding(horizontal = dimens.Space8, vertical = dimens.Space4),
        horizontalArrangement = Arrangement.spacedBy(dimens.Space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            ObsidianGlyph(icon = icon, contentDescription = null, tint = palette.accent, size = dimens.Space12)
        }
        Text(
            text = label,
            style = ObsidianTheme.typography.labelMedium,
            color = palette.accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Unico chip seleccionable (filtros, orden, politicas). Visualmente de `CompactControlHeight`,
 * pero reserva `TouchMin` de alto para cumplir el objetivo tactil de 48 dp.
 */
@Composable
fun ObsidianFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ObsidianIcon? = null,
    enabled: Boolean = true,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val content = if (selected) colors.Emerald else colors.TextSecondary
    Box(modifier = modifier.heightIn(min = dimens.TouchMin), contentAlignment = Alignment.Center) {
        ObsidianPressable(
            shape = ObsidianTheme.shapes.Pill,
            container = if (selected) colors.EmeraldSoft else colors.Surface,
            contentColor = content,
            modifier = Modifier
                .heightIn(min = dimens.CompactControlHeight)
                .semantics { toggleableState = ToggleableState(selected) },
            border = if (selected) colors.Emerald else colors.Border,
            onClick = onClick,
            enabled = enabled,
            role = Role.Checkbox,
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = dimens.Space12),
                horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    ObsidianGlyph(icon = icon, contentDescription = null, size = dimens.Space16)
                }
                Text(
                    text = label,
                    style = ObsidianTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
