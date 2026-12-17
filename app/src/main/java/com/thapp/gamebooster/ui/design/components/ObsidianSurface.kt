package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.thapp.gamebooster.ui.design.tokens.ObsidianColors
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

enum class PanelTone { Surface, Elevated, Accent, Caution, Danger }

enum class BannerTone { Info, Success, Caution, Danger }

private const val TONE_BORDER_ALPHA = 0.4f

private fun tinted(tone: PillTone, colors: ObsidianColors): Pair<Color, Color> {
    val palette = tone.toneColors(colors)
    return palette.soft to palette.accent.copy(alpha = TONE_BORDER_ALPHA)
}

private fun panelColors(tone: PanelTone, colors: ObsidianColors): Pair<Color, Color> = when (tone) {
    PanelTone.Surface -> colors.Surface to colors.Border
    PanelTone.Elevated -> colors.Elevated to colors.Border
    PanelTone.Accent -> tinted(PillTone.Emerald, colors)
    PanelTone.Caution -> tinted(PillTone.Amber, colors)
    PanelTone.Danger -> tinted(PillTone.Crimson, colors)
}

@Composable
private fun PanelBase(
    modifier: Modifier,
    tone: PanelTone,
    shape: Shape,
    onClick: (() -> Unit)?,
    contentPadding: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ObsidianTheme.colors
    val (container, border) = panelColors(tone, colors)
    ObsidianPressable(
        shape = shape,
        container = container,
        contentColor = colors.TextPrimary,
        modifier = modifier,
        border = border,
        onClick = onClick,
        role = if (onClick != null) Role.Button else null,
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

/** Unico contenedor de tarjeta/panel de la app. Con `onClick` se vuelve pulsable. */
@Composable
fun ObsidianPanel(
    modifier: Modifier = Modifier,
    tone: PanelTone = PanelTone.Surface,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = ObsidianTheme.dimens.Space16,
    content: @Composable ColumnScope.() -> Unit,
) {
    PanelBase(modifier, tone, ObsidianTheme.shapes.Panel, onClick, contentPadding, content)
}

/** Cabecera de pantalla: estado, titulo opcional (null si lo muestra la barra), subtitulo, acciones y pie. */
@Suppress("LongParameterList")
@Composable
fun ObsidianHero(
    title: String?,
    subtitle: String,
    statusLabel: String,
    statusTone: PillTone,
    modifier: Modifier = Modifier,
    primaryAction: ObsidianAction? = null,
    secondaryAction: ObsidianAction? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    PanelBase(
        modifier = modifier.fillMaxWidth(),
        tone = PanelTone.Elevated,
        shape = ObsidianTheme.shapes.Hero,
        onClick = null,
        contentPadding = dimens.Space20,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(dimens.ItemGap)) {
            ObsidianPill(label = statusLabel, tone = statusTone)
            if (title != null) {
                Text(text = title, style = ObsidianTheme.typography.headlineMedium, color = colors.TextPrimary)
            }
            Text(text = subtitle, style = ObsidianTheme.typography.bodyMedium, color = colors.TextSecondary)
            if (primaryAction != null || secondaryAction != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                    primaryAction?.let {
                        ObsidianButton(
                            label = it.label,
                            onClick = it.onClick,
                            modifier = Modifier.weight(1f),
                            variant = ButtonVariant.Primary,
                            icon = it.icon,
                            enabled = it.enabled,
                            loading = it.loading,
                        )
                    }
                    secondaryAction?.let {
                        ObsidianButton(
                            label = it.label,
                            onClick = it.onClick,
                            modifier = Modifier.weight(1f),
                            variant = ButtonVariant.Tonal,
                            icon = it.icon,
                            enabled = it.enabled,
                            loading = it.loading,
                        )
                    }
                }
            }
            footer?.invoke()
        }
    }
}

/** Aviso en linea (reemplaza a los avisos sueltos). TalkBack lo anuncia al aparecer. */
@Composable
fun ObsidianBanner(
    message: String,
    modifier: Modifier = Modifier,
    tone: BannerTone = BannerTone.Info,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val dimens = ObsidianTheme.dimens
    val (pillTone, icon) = when (tone) {
        BannerTone.Info -> PillTone.Sky to ObsidianIcon.Info
        BannerTone.Success -> PillTone.Emerald to ObsidianIcon.Check
        BannerTone.Caution -> PillTone.Amber to ObsidianIcon.Warning
        BannerTone.Danger -> PillTone.Crimson to ObsidianIcon.Error
    }
    val palette = pillTone.toneColors(ObsidianTheme.colors)
    val hasAction = actionLabel != null && onAction != null
    ObsidianPressable(
        shape = ObsidianTheme.shapes.Control,
        container = palette.soft,
        contentColor = ObsidianTheme.colors.TextPrimary,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        border = palette.accent.copy(alpha = TONE_BORDER_ALPHA),
    ) {
        Row(
            modifier = Modifier.padding(start = dimens.Space12, top = dimens.Space8, bottom = dimens.Space8),
            horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ObsidianGlyph(icon = icon, contentDescription = null, tint = palette.accent, size = dimens.Space20)
            Text(
                text = message,
                style = ObsidianTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .then(if (hasAction) Modifier else Modifier.padding(end = dimens.Space12)),
            )
            if (actionLabel != null && onAction != null) {
                ObsidianButton(label = actionLabel, onClick = onAction, variant = ButtonVariant.Ghost)
            }
        }
    }
}
