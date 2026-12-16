package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.thapp.gamebooster.ui.design.tokens.ObsidianDimens
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

/** Con letra grande los dos botones no caben en fila sin recortar la etiqueta: se apilan. */
private const val STACK_BUTTONS_FONT_SCALE = 1.3f

/** Multiplo de la escala 4/8: 384 dp. */
private val DialogMaxWidth: Dp = ObsidianDimens.Space32 * 12

/**
 * Unica familia de dialogos de la app (sustituye a `AlertDialog` y a los dialogos propios).
 *
 * Titulo, mensaje y `customBody` se desplazan juntos si no caben; los botones quedan siempre
 * visibles. `destructive` pinta la confirmacion en rojo y el icono con el mismo tono.
 */
@Suppress("LongParameterList")
@Composable
fun ObsidianDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    icon: ObsidianIcon? = null,
    customBody: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val dimens = ObsidianTheme.dimens
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(dimens.Space24),
            contentAlignment = Alignment.Center,
        ) {
            ObsidianPanel(
                modifier = Modifier
                    .widthIn(max = DialogMaxWidth)
                    .fillMaxWidth()
                    .semantics { paneTitle = title },
                tone = PanelTone.Elevated,
                contentPadding = dimens.Space24,
            ) {
                DialogScrollableBody(title, message, destructive, icon, customBody)
                DialogActions(confirmLabel, onConfirm, dismissLabel, onDismiss, destructive)
            }
        }
    }
}

@Composable
private fun ColumnScope.DialogScrollableBody(
    title: String,
    message: String,
    destructive: Boolean,
    icon: ObsidianIcon?,
    customBody: (@Composable ColumnScope.() -> Unit)?,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(dimens.ItemGap),
    ) {
        if (icon != null) {
            ObsidianGlyph(
                icon = icon,
                contentDescription = null,
                tint = if (destructive) colors.Crimson else colors.Emerald,
                size = dimens.Space32,
            )
        }
        Text(
            text = title,
            style = ObsidianTheme.typography.titleLarge,
            color = colors.TextPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (message.isNotBlank()) {
            Text(
                text = message,
                style = ObsidianTheme.typography.bodyMedium,
                color = colors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
        customBody?.invoke(this)
    }
}

@Composable
private fun DialogActions(
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String,
    onDismiss: () -> Unit,
    destructive: Boolean,
) {
    val dimens = ObsidianTheme.dimens
    val stacked = LocalDensity.current.fontScale >= STACK_BUTTONS_FONT_SCALE
    val confirmVariant = if (destructive) ButtonVariant.Destructive else ButtonVariant.Primary
    Column(modifier = Modifier.padding(top = dimens.Space20)) {
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                ObsidianButton(confirmLabel, onConfirm, Modifier.fillMaxWidth(), confirmVariant)
                ObsidianButton(dismissLabel, onDismiss, Modifier.fillMaxWidth(), ButtonVariant.Outline)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.Space8)) {
                ObsidianButton(dismissLabel, onDismiss, Modifier.weight(1f), ButtonVariant.Outline)
                ObsidianButton(confirmLabel, onConfirm, Modifier.weight(1f), confirmVariant)
            }
        }
    }
}
