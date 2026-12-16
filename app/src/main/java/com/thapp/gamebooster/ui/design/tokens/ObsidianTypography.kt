@file:Suppress("MagicNumber", "VariableNaming", "ConstructorParameterNaming")

package com.thapp.gamebooster.ui.design.tokens

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

private const val TABULAR_NUMBERS = "tnum"
private val ObsidianSans = FontFamily.Default

private fun obsidianText(size: TextUnit, line: TextUnit, weight: FontWeight, spacing: TextUnit = 0.sp) = TextStyle(
    fontFamily = ObsidianSans,
    fontWeight = weight,
    fontSize = size,
    lineHeight = line,
    letterSpacing = spacing,
)

/** Metricas en vivo: cifras de ancho fijo para que FPS, ms, grados, memoria y red no "bailen". */
private fun obsidianMetric(size: TextUnit, line: TextUnit, weight: FontWeight, spacing: TextUnit = 0.sp) =
    obsidianText(size, line, weight, spacing).copy(fontFeatureSettings = TABULAR_NUMBERS)

/**
 * Escala tipografica `Obsidian Precision`: Material 3 + estilos `metric*` con `tnum`.
 * Los estilos no llevan color; el color lo aporta el contenedor (`LocalContentColor`).
 */
@Immutable
class ObsidianTypography(
    val displaySmall: TextStyle = obsidianText(34.sp, 40.sp, FontWeight.SemiBold, (-0.5).sp),
    val headlineMedium: TextStyle = obsidianText(28.sp, 34.sp, FontWeight.SemiBold, (-0.25).sp),
    val titleLarge: TextStyle = obsidianText(22.sp, 28.sp, FontWeight.SemiBold),
    val titleMedium: TextStyle = obsidianText(16.sp, 24.sp, FontWeight.Medium, 0.1.sp),
    val titleSmall: TextStyle = obsidianText(14.sp, 20.sp, FontWeight.Medium, 0.1.sp),
    val bodyLarge: TextStyle = obsidianText(16.sp, 24.sp, FontWeight.Normal, 0.15.sp),
    val bodyMedium: TextStyle = obsidianText(14.sp, 20.sp, FontWeight.Normal, 0.2.sp),
    val bodySmall: TextStyle = obsidianText(12.sp, 16.sp, FontWeight.Normal, 0.3.sp),
    val labelLarge: TextStyle = obsidianText(14.sp, 20.sp, FontWeight.Medium, 0.1.sp),
    val labelMedium: TextStyle = obsidianText(12.sp, 16.sp, FontWeight.Medium, 0.4.sp),
    val labelSmall: TextStyle = obsidianText(11.sp, 16.sp, FontWeight.Medium, 0.5.sp),
    // Metricas con numeros tabulares.
    val metricHero: TextStyle = obsidianMetric(48.sp, 52.sp, FontWeight.Bold, (-1).sp),
    val metricLarge: TextStyle = obsidianMetric(32.sp, 36.sp, FontWeight.SemiBold, (-0.5).sp),
    val metricCompact: TextStyle = obsidianMetric(18.sp, 24.sp, FontWeight.SemiBold),
) {
    companion object {
        val Default = ObsidianTypography()
    }
}

val LocalObsidianTypography = staticCompositionLocalOf { ObsidianTypography.Default }

/**
 * Escala de fuente propia de la app (`fontScalePercent`, 85%-130%).
 *
 * Se MULTIPLICA por la `fontScale` del sistema en vez de reemplazarla: si el usuario ya
 * agrando la letra en Accesibilidad de Android, esa preferencia se conserva.
 */
object ObsidianFontScale {
    const val MIN_PERCENT = 85
    const val DEFAULT_PERCENT = 100
    const val MAX_PERCENT = 130
    private const val PERCENT_DIVISOR = 100f

    fun clamp(percent: Int): Int = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)

    fun scaledDensity(base: Density, percent: Int): Density = Density(
        density = base.density,
        fontScale = base.fontScale * (clamp(percent) / PERCENT_DIVISOR),
    )
}
