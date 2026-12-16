package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.thapp.gamebooster.ui.design.tokens.ObsidianColors
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

enum class ObsidianStateKind { Loading, Empty, Error, PermissionRequired, Unsupported }

private class StateBadge(val icon: ObsidianIcon, val accent: Color, val soft: Color)

private fun ObsidianStateKind.badge(colors: ObsidianColors): StateBadge? = when (this) {
    ObsidianStateKind.Loading -> null
    ObsidianStateKind.Empty -> StateBadge(ObsidianIcon.Search, colors.TextSecondary, colors.Elevated)
    ObsidianStateKind.Error -> StateBadge(ObsidianIcon.Error, colors.Crimson, colors.CrimsonSoft)
    ObsidianStateKind.PermissionRequired -> StateBadge(ObsidianIcon.Lock, colors.Amber, colors.AmberSoft)
    ObsidianStateKind.Unsupported -> StateBadge(ObsidianIcon.Info, colors.Sky, colors.SkySoft)
}

/**
 * Estado de pantalla o de seccion: nunca una caja en blanco ni un fallo silencioso.
 * Cada tipo trae icono y color propios; `Loading` muestra un indicador en lugar del icono.
 * Hasta dos acciones (la primaria suele ser reintentar o conceder el permiso). `Loading` y
 * `Error` se anuncian por TalkBack al aparecer. Sin alturas fijas: crece con la letra al 200%.
 */
@Suppress("LongParameterList")
@Composable
fun ObsidianStateView(
    kind: ObsidianStateKind,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val announces = kind == ObsidianStateKind.Loading || kind == ObsidianStateKind.Error
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(dimens.Space24),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = dimens.MaxSingleColumnWidth / 2)
                .semantics { if (announces) liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(dimens.ItemGap),
        ) {
            StateIndicator(kind)
            Text(
                text = title,
                style = ObsidianTheme.typography.titleLarge,
                color = colors.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = message,
                style = ObsidianTheme.typography.bodyMedium,
                color = colors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (primaryActionLabel != null && onPrimaryAction != null) {
                ObsidianButton(
                    label = primaryActionLabel,
                    onClick = onPrimaryAction,
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Primary,
                )
            }
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                ObsidianButton(
                    label = secondaryActionLabel,
                    onClick = onSecondaryAction,
                    modifier = Modifier.fillMaxWidth(),
                    variant = ButtonVariant.Outline,
                )
            }
        }
    }
}

@Composable
private fun StateIndicator(kind: ObsidianStateKind) {
    val dimens = ObsidianTheme.dimens
    val badge = kind.badge(ObsidianTheme.colors)
    if (badge == null) {
        CircularProgressIndicator(
            modifier = Modifier.size(dimens.Space32 * 2),
            color = ObsidianTheme.colors.Emerald,
            strokeWidth = dimens.Space4,
        )
    } else {
        Box(
            modifier = Modifier
                .size(dimens.Space32 * 2)
                .clip(ObsidianTheme.shapes.Pill)
                .background(badge.soft),
            contentAlignment = Alignment.Center,
        ) {
            // Decorativo: el titulo ya describe el estado.
            ObsidianGlyph(icon = badge.icon, contentDescription = null, tint = badge.accent, size = dimens.Space32)
        }
    }
}
