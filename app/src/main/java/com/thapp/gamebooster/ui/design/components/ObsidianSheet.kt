package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val SCRIM_ALPHA = 0.6f

/**
 * Unica familia de hojas inferiores de la app, sobre `ModalBottomSheet` de Material 3.
 *
 * Se abre siempre expandida (sin estado intermedio). El contenido respeta la barra de
 * navegacion y sube con el teclado; si el contenido es mas alto que la pantalla (letra al 200%)
 * se desplaza. Pasar `scrollable = false` solo si `content` ya trae su propio desplazamiento
 * (por ejemplo una `LazyColumn`), porque dos desplazamientos verticales anidados fallan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun ObsidianSheet(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val scroll = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = dimens.MaxSingleColumnWidth,
        shape = ObsidianTheme.shapes.Sheet,
        containerColor = colors.Surface,
        contentColor = colors.TextPrimary,
        scrimColor = Color.Black.copy(alpha = SCRIM_ALPHA),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.BorderStrong) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .then(scroll)
                .padding(start = dimens.ScreenPadding, end = dimens.ScreenPadding, bottom = dimens.SectionGap),
            verticalArrangement = Arrangement.spacedBy(dimens.ItemGap),
        ) {
            SheetHeader(title = title, subtitle = subtitle)
            content()
        }
    }
}

@Composable
private fun SheetHeader(title: String, subtitle: String?) {
    val colors = ObsidianTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(ObsidianTheme.dimens.Space4)) {
        Text(
            text = title,
            style = ObsidianTheme.typography.titleLarge,
            color = colors.TextPrimary,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = ObsidianTheme.typography.bodyMedium,
                color = colors.TextSecondary,
            )
        }
    }
}
