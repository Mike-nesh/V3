package com.thapp.gamebooster.monitor.overlay

/**
 * Visual constants owned by the floating overlay. The overlay is drawn on a Canvas from a Service,
 * so it must not depend on the Compose theme. Values mirror the previous theme tokens one-to-one
 * (surface #111A24 at 94 % opacity, text #F1F5F9, 12 dp gaps, 13/18 sp body, 20 dp corners) and
 * will be aligned to the Obsidian palette in phase 19.
 */
internal object OverlayVisualTokens {
    const val DEFAULT_MARGIN_DP = 12
    const val DEFAULT_PADDING_DP = 12
    const val DEFAULT_TEXT_SP = 13f
    const val LINE_HEIGHT_SP = 18f
    const val CORNER_RADIUS_DP = 20f
    const val SURFACE_ARGB = 0xF0111A24.toInt()
    const val TEXT_PRIMARY_ARGB = 0xFFF1F5F9.toInt()
}
