package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

private const val MAX_COLUMNS = 2
private const val FEED_HEADER_KEY = "obsidian_feed_header"
private const val SECTION_HEADER_TYPE = "obsidian_section_header"

/** Clase de ancho de ventana propia, desacoplada de Material para que las pantallas no la importen. */
enum class WindowLayoutClass {
    Compact,
    Medium,
    Expanded,
    ;

    companion object {
        fun from(widthClass: WindowWidthSizeClass): WindowLayoutClass = when (widthClass) {
            WindowWidthSizeClass.Compact -> Compact
            WindowWidthSizeClass.Medium -> Medium
            else -> Expanded
        }
    }
}

/** Clase de ventana vigente. Por defecto `Compact` hasta que la raiz llame a [ProvideWindowLayout]. */
val LocalWindowLayout = staticCompositionLocalOf { WindowLayoutClass.Compact }

/** Se coloca una sola vez en la raiz con `calculateWindowSizeClass(activity).widthSizeClass`. */
@Composable
fun ProvideWindowLayout(widthClass: WindowWidthSizeClass, content: @Composable () -> Unit) {
    val layout = remember(widthClass) { WindowLayoutClass.from(widthClass) }
    CompositionLocalProvider(LocalWindowLayout provides layout, content = content)
}

/**
 * Esqueleto unico de pantalla desplazable: rejilla perezosa centrada con ancho maximo,
 * una columna en `Compact` y hasta [columns] (1..2) en `Medium`/`Expanded`.
 * Sube con el teclado (`imePadding`) y deja [contentBottomPadding] libre al final
 * (barra de navegacion, FAB o banner flotante).
 */
@Suppress("LongParameterList")
@Composable
fun ObsidianScreenFeed(
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    columns: Int = 1,
    contentBottomPadding: Dp = ObsidianTheme.dimens.SectionGap,
    state: LazyGridState = rememberLazyGridState(),
    content: LazyGridScope.() -> Unit,
) {
    val dimens = ObsidianTheme.dimens
    val count = if (LocalWindowLayout.current == WindowLayoutClass.Compact) {
        1
    } else {
        columns.coerceIn(1, MAX_COLUMNS)
    }
    val maxWidth = if (count > 1) dimens.MaxExpandedWidth else dimens.MaxSingleColumnWidth
    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(count),
            modifier = Modifier
                .widthIn(max = maxWidth)
                .fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(
                start = dimens.ScreenPadding,
                top = dimens.ScreenPadding,
                end = dimens.ScreenPadding,
                bottom = contentBottomPadding,
            ),
            horizontalArrangement = Arrangement.spacedBy(dimens.ItemGap),
            verticalArrangement = Arrangement.spacedBy(dimens.ItemGap),
        ) {
            header?.let { slot -> fullSpanItem(key = FEED_HEADER_KEY) { slot() } }
            content()
        }
    }
}

/** Elemento que ocupa todas las columnas de la rejilla (heroes, banners, estados, secciones). */
fun LazyGridScope.fullSpanItem(
    key: Any,
    contentType: Any? = null,
    content: @Composable LazyGridItemScope.() -> Unit,
) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, contentType = contentType, content = content)
}

/** Encabezado de seccion de ancho completo dentro de [ObsidianScreenFeed]. */
@Suppress("LongParameterList")
fun LazyGridScope.sectionHeader(
    key: Any,
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    fullSpanItem(key = key, contentType = SECTION_HEADER_TYPE) {
        ObsidianSectionHeader(
            title = title,
            subtitle = subtitle,
            actionLabel = actionLabel,
            onAction = onAction,
            modifier = Modifier.padding(top = ObsidianTheme.dimens.Space8),
        )
    }
}

/** Unico encabezado de seccion de la app: titulo, subtitulo opcional y una accion de texto opcional. */
@Composable
fun ObsidianSectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dimens.Space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(dimens.Space2),
        ) {
            Text(
                text = title,
                style = ObsidianTheme.typography.titleMedium,
                color = colors.TextPrimary,
                modifier = Modifier.semantics { heading() },
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = ObsidianTheme.typography.bodySmall,
                    color = colors.TextSecondary,
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            ObsidianButton(label = actionLabel, onClick = onAction, variant = ButtonVariant.Ghost)
        }
    }
}
