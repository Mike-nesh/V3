@file:Suppress("MagicNumber", "VariableNaming", "ConstructorParameterNaming")

package com.thapp.gamebooster.ui.design.tokens

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Paleta `Obsidian Precision`: superficies OLED oscuras y acentos funcionales.
 *
 * Los acentos nunca son decorativos: cada uno comunica un estado.
 * - Emerald: activo / protegido / boost.
 * - Sky: telemetria / red / DNS.
 * - Amber: aviso / termico / permiso.
 * - Crimson: bloqueado / error / destructivo.
 *
 * Los valores viven solo en los parametros por defecto; `Default` es la unica instancia de la app.
 */
@Immutable
class ObsidianColors(
    // Superficies (de la mas profunda a la mas elevada).
    val Base: Color = Color(0xFF090B0E),
    val Surface: Color = Color(0xFF11151B),
    val Elevated: Color = Color(0xFF181E27),
    val Pressed: Color = Color(0xFF202835),
    val Border: Color = Color(0xFF242D3B),
    val BorderStrong: Color = Color(0xFF334155),
    // Texto.
    val TextPrimary: Color = Color(0xFFF1F5F9),
    val TextSecondary: Color = Color(0xFF94A3B8),
    val TextMuted: Color = Color(0xFF64748B),
    val TextOnAccent: Color = Color(0xFF05130D),
    // Semanticos: acento + fondo suave para chips, banners y estados.
    val Emerald: Color = Color(0xFF00E599),
    val EmeraldSoft: Color = Color(0xFF142E25),
    val Sky: Color = Color(0xFF38BDF8),
    val SkySoft: Color = Color(0xFF112433),
    val Amber: Color = Color(0xFFF59E0B),
    val AmberSoft: Color = Color(0xFF2C210E),
    val Crimson: Color = Color(0xFFF43F5E),
    val CrimsonSoft: Color = Color(0xFF2E121A),
) {
    companion object {
        val Default = ObsidianColors()
    }
}

/** Paleta activa. `ObsidianTheme` la provee; fuera del tema cae en [ObsidianColors.Default]. */
val LocalObsidianColors = staticCompositionLocalOf { ObsidianColors.Default }
