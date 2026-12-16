package com.thapp.gamebooster.ui.design.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val EXPANDED_ROTATION = 180f

/** Contenido de la derecha de una fila. */
sealed interface ObsidianTrailing {
    /** Boton tonal propio; la fila puede tener ademas su `onClick`. */
    data class Action(val label: String, val onClick: () -> Unit) : ObsidianTrailing

    /** Interruptor ON/OFF: toda la fila alterna el valor (sin boton "Aplicar"). */
    data class Switch(val checked: Boolean, val onCheckedChange: (Boolean) -> Unit) : ObsidianTrailing

    data object Chevron : ObsidianTrailing

    data class Value(val text: String) : ObsidianTrailing

    data class Custom(val content: @Composable () -> Unit) : ObsidianTrailing
}

/**
 * Unica fila de lista del kit. Alto minimo `TouchMin`. `badge` suele ser un `ObsidianPill`.
 * Con `trailing = Switch` la fila entera es el interruptor (rol y estado para TalkBack).
 */
@Suppress("LongParameterList")
@Composable
fun ObsidianListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ObsidianIcon? = null,
    badge: (@Composable () -> Unit)? = null,
    trailing: ObsidianTrailing? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    titleMaxLines: Int = 2,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val toggle = trailing as? ObsidianTrailing.Switch
    val rowClick = if (toggle != null) ({ toggle.onCheckedChange(!toggle.checked) }) else onClick
    val semanticsModifier = if (toggle != null) {
        Modifier.semantics { toggleableState = ToggleableState(toggle.checked) }
    } else {
        Modifier
    }
    ObsidianPressable(
        shape = ObsidianTheme.shapes.Control,
        container = Color.Transparent,
        contentColor = colors.TextPrimary,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = dimens.TouchMin)
            .then(semanticsModifier),
        onClick = rowClick,
        enabled = enabled,
        role = if (toggle != null) Role.Switch else Role.Button,
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = dimens.Space12, vertical = dimens.Space8),
            horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                ObsidianGlyph(icon = leadingIcon, contentDescription = null, tint = colors.TextSecondary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = ObsidianTheme.typography.titleSmall,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = ObsidianTheme.typography.bodySmall,
                        color = colors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            badge?.invoke()
            if (trailing != null) RowTrailing(trailing)
        }
    }
}

@Composable
private fun RowTrailing(trailing: ObsidianTrailing) {
    val colors = ObsidianTheme.colors
    when (trailing) {
        is ObsidianTrailing.Action ->
            ObsidianButton(trailing.label, trailing.onClick, variant = ButtonVariant.Tonal)
        is ObsidianTrailing.Switch -> Switch(
            checked = trailing.checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.TextOnAccent,
                checkedTrackColor = colors.Emerald,
                checkedBorderColor = colors.Emerald,
                uncheckedThumbColor = colors.TextMuted,
                uncheckedTrackColor = colors.Elevated,
                uncheckedBorderColor = colors.BorderStrong,
            ),
        )
        ObsidianTrailing.Chevron -> ObsidianGlyph(
            icon = ObsidianIcon.ChevronRight,
            contentDescription = null,
            tint = colors.TextMuted,
            size = ObsidianTheme.dimens.Space20,
        )
        is ObsidianTrailing.Value -> Text(
            text = trailing.text,
            style = ObsidianTheme.typography.bodyMedium,
            color = colors.TextSecondary,
            maxLines = 1,
        )
        is ObsidianTrailing.Custom -> trailing.content()
    }
}

/** Seccion desplegable (ajustes avanzados, comandos del daemon). El chevron gira al abrir. */
@Composable
fun ObsidianExpandableRow(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val motion = ObsidianTheme.motion
    val dimens = ObsidianTheme.dimens
    val rotation by animateFloatAsState(
        targetValue = if (expanded) EXPANDED_ROTATION else 0f,
        animationSpec = motion.standard(),
        label = "expandableChevron",
    )
    Column(modifier = modifier.fillMaxWidth()) {
        ObsidianListRow(
            title = title,
            subtitle = subtitle,
            badge = badge,
            trailing = ObsidianTrailing.Custom {
                ObsidianGlyph(
                    icon = ObsidianIcon.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.rotate(rotation),
                    tint = ObsidianTheme.colors.TextMuted,
                    size = dimens.Space20,
                )
            },
            onClick = { onExpandedChange(!expanded) },
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(motion.standard()) + fadeIn(motion.standard()),
            exit = shrinkVertically(motion.standard()) + fadeOut(motion.standard()),
        ) {
            Column(
                modifier = Modifier.padding(start = dimens.Space12, end = dimens.Space12, bottom = dimens.Space12),
                content = content,
            )
        }
    }
}
