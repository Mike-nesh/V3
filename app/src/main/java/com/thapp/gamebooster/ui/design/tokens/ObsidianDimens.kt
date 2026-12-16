@file:Suppress("MagicNumber")

package com.thapp.gamebooster.ui.design.tokens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Espaciado y tamanos semanticos.
 *
 * Escala estricta 4/8 dp. Cada valor tiene UN solo nombre en PascalCase: no hay variantes
 * camelCase, asi no existen getters JVM duplicados. Los tamanos semanticos se expresan
 * con la escala para que ningun numero aparezca dos veces.
 */
object ObsidianDimens {
    // Escala base.
    val Space2: Dp = 2.dp
    val Space4: Dp = 4.dp
    val Space8: Dp = 8.dp
    val Space12: Dp = 12.dp
    val Space16: Dp = 16.dp
    val Space20: Dp = 20.dp
    val Space24: Dp = 24.dp
    val Space32: Dp = 32.dp

    // Controles y objetivos tactiles.
    val TouchMin: Dp = 48.dp
    val ControlHeight: Dp = TouchMin
    val CompactControlHeight: Dp = 40.dp

    // Ritmo de pantalla.
    val ScreenPadding: Dp = Space16
    val SectionGap: Dp = Space20
    val ItemGap: Dp = Space12
    val BorderHairline: Dp = 1.dp

    // Anchos maximos y navegacion.
    val MaxSingleColumnWidth: Dp = 760.dp
    val MaxExpandedWidth: Dp = 1200.dp
    val NavRailWidth: Dp = 80.dp
}
