package com.thapp.gamebooster.ui.design.tokens

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity

/**
 * Tema `Obsidian Precision` (siempre oscuro, OLED).
 *
 * Provee tokens propios y, por debajo, un `MaterialTheme` equivalente para que los internos de
 * Material (texto, campos, hojas) hereden la misma paleta.
 *
 * @param fontScalePercent escala propia de la app, 85-130; se multiplica por la del sistema.
 * @param reduceAnimations `AppearancePreferences.reduceAnimations`; tambien se activa si el
 *   sistema pone `ANIMATOR_DURATION_SCALE` en 0.
 */
@Composable
fun ObsidianTheme(
    fontScalePercent: Int,
    reduceAnimations: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = ObsidianColors.Default
    val typography = ObsidianTypography.Default
    val baseDensity = LocalDensity.current
    val density = remember(baseDensity, fontScalePercent) {
        ObsidianFontScale.scaledDensity(baseDensity, fontScalePercent)
    }
    val reduce = reduceAnimations || rememberSystemAnimationsDisabled()
    val motion = remember(reduce) { ObsidianMotion(reduce) }
    CompositionLocalProvider(
        LocalDensity provides density,
        LocalObsidianColors provides colors,
        LocalObsidianTypography provides typography,
        LocalObsidianMotion provides motion,
        LocalReduceMotion provides reduce,
        LocalContentColor provides colors.TextPrimary,
    ) {
        MaterialTheme(
            colorScheme = remember { colors.toMaterialColorScheme() },
            typography = remember { typography.toMaterialTypography() },
            shapes = remember { ObsidianShapes.toMaterialShapes() },
            content = content,
        )
    }
}

/** Acceso unico a los tokens: `ObsidianTheme.colors.Emerald`, `ObsidianTheme.dimens.Space16`, etc. */
object ObsidianTheme {
    val colors: ObsidianColors
        @Composable @ReadOnlyComposable get() = LocalObsidianColors.current
    val typography: ObsidianTypography
        @Composable @ReadOnlyComposable get() = LocalObsidianTypography.current
    val motion: ObsidianMotion
        @Composable @ReadOnlyComposable get() = LocalObsidianMotion.current
    val dimens: ObsidianDimens get() = ObsidianDimens
    val shapes: ObsidianShapes get() = ObsidianShapes
}

// --- Puente a Material 3 (los componentes propios no lo usan; solo sus internos) ---

private fun ObsidianColors.toMaterialColorScheme(): ColorScheme = darkColorScheme(
    primary = Emerald, onPrimary = TextOnAccent,
    primaryContainer = EmeraldSoft, onPrimaryContainer = Emerald,
    secondary = Sky, onSecondary = TextOnAccent,
    secondaryContainer = SkySoft, onSecondaryContainer = Sky,
    tertiary = Amber, onTertiary = TextOnAccent,
    tertiaryContainer = AmberSoft, onTertiaryContainer = Amber,
    error = Crimson, onError = TextOnAccent,
    errorContainer = CrimsonSoft, onErrorContainer = Crimson,
    background = Base, onBackground = TextPrimary,
    surface = Surface, onSurface = TextPrimary,
    surfaceVariant = Elevated, onSurfaceVariant = TextSecondary,
    surfaceTint = Color.Transparent,
    outline = BorderStrong, outlineVariant = Border,
    scrim = Color.Black,
    surfaceDim = Base, surfaceBright = Pressed,
    surfaceContainerLowest = Base, surfaceContainerLow = Surface, surfaceContainer = Surface,
    surfaceContainerHigh = Elevated, surfaceContainerHighest = Pressed,
)

private fun ObsidianTypography.toMaterialTypography() = Typography(
    displaySmall = displaySmall, headlineMedium = headlineMedium,
    titleLarge = titleLarge, titleMedium = titleMedium, titleSmall = titleSmall,
    bodyLarge = bodyLarge, bodyMedium = bodyMedium, bodySmall = bodySmall,
    labelLarge = labelLarge, labelMedium = labelMedium, labelSmall = labelSmall,
)

private fun ObsidianShapes.toMaterialShapes() = Shapes(
    extraSmall = Control, small = Control, medium = Panel, large = Hero, extraLarge = Sheet,
)
