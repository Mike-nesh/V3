package com.thapp.gamebooster.ui.design.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.thapp.gamebooster.ui.design.tokens.ObsidianColors
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

enum class ButtonVariant { Primary, Tonal, Outline, Destructive, Ghost }

/** Accion declarativa (la usan heroes y banners para pintar botones consistentes). */
@Immutable
data class ObsidianAction(
    val label: String,
    val onClick: () -> Unit,
    val icon: ObsidianIcon? = null,
    val enabled: Boolean = true,
    val loading: Boolean = false,
)

internal const val DISABLED_ALPHA = 0.4f
private const val PRESSED_OVERLAY_ALPHA = 0.12f

/**
 * Base interactiva compartida por panel, boton, chip y fila: forma, fondo, borde, foco de
 * teclado y feedback de pulsacion (sin ripple: el fondo se tine con el color del contenido).
 * Sin `onClick` es un contenedor estatico.
 */
@Suppress("LongParameterList")
@Composable
internal fun ObsidianPressable(
    shape: Shape,
    container: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    border: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    role: Role? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val fill by animateColorAsState(
        targetValue = if (pressed) {
            contentColor.copy(alpha = PRESSED_OVERLAY_ALPHA).compositeOver(container)
        } else {
            container
        },
        animationSpec = ObsidianTheme.motion.fast(),
        label = "obsidianPressable",
    )
    val clickable = if (onClick != null) {
        Modifier.clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
    } else {
        Modifier
    }
    val outline = if (focused) ObsidianTheme.colors.Emerald else border
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .background(fill)
            .border(ObsidianTheme.dimens.BorderHairline, outline, shape)
            .then(clickable),
        contentAlignment = contentAlignment,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}

private class ButtonPalette(val container: Color, val content: Color, val border: Color)

private fun ButtonVariant.palette(colors: ObsidianColors): ButtonPalette = when (this) {
    ButtonVariant.Primary -> ButtonPalette(colors.Emerald, colors.TextOnAccent, Color.Transparent)
    ButtonVariant.Tonal -> ButtonPalette(colors.Elevated, colors.TextPrimary, colors.Border)
    ButtonVariant.Outline -> ButtonPalette(Color.Transparent, colors.TextPrimary, colors.BorderStrong)
    ButtonVariant.Destructive -> ButtonPalette(colors.Crimson, colors.TextOnAccent, Color.Transparent)
    ButtonVariant.Ghost -> ButtonPalette(Color.Transparent, colors.Emerald, Color.Transparent)
}

/**
 * Unico boton con texto. Alto minimo `ControlHeight` (48 dp). Con `loading` muestra un indicador
 * y no acepta pulsaciones; el texto se conserva para que el ancho no salte.
 */
@Composable
fun ObsidianButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ButtonVariant = ButtonVariant.Primary,
    icon: ObsidianIcon? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val dimens = ObsidianTheme.dimens
    val palette = variant.palette(ObsidianTheme.colors)
    ObsidianPressable(
        shape = ObsidianTheme.shapes.Control,
        container = palette.container,
        contentColor = palette.content,
        modifier = modifier.heightIn(min = dimens.ControlHeight),
        border = palette.border,
        onClick = if (loading) null else onClick,
        enabled = enabled,
        role = Role.Button,
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.Space16),
            horizontalArrangement = Arrangement.spacedBy(dimens.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(dimens.Space20),
                    color = palette.content,
                    strokeWidth = dimens.Space2,
                )
            } else if (icon != null) {
                ObsidianGlyph(icon = icon, contentDescription = null, size = dimens.Space20)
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

/** Unico boton de solo icono: objetivo tactil `TouchMin` x `TouchMin`; la descripcion es obligatoria. */
@Composable
fun ObsidianIconButton(
    icon: ObsidianIcon,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: PillTone = PillTone.Neutral,
) {
    val dimens = ObsidianTheme.dimens
    val tint = tone.toneColors(ObsidianTheme.colors).accent
    ObsidianPressable(
        shape = ObsidianTheme.shapes.Control,
        container = Color.Transparent,
        contentColor = tint,
        modifier = modifier.size(dimens.TouchMin),
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentAlignment = Alignment.Center,
    ) {
        ObsidianGlyph(icon = icon, contentDescription = contentDescription, size = dimens.Space24)
    }
}
