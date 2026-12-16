@file:Suppress("MagicNumber")

package com.thapp.gamebooster.ui.design.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import com.thapp.gamebooster.ui.design.tokens.ObsidianDimens

private const val VIEWPORT = 24f
private const val STROKE_WIDTH = 2f

/** Un punto: trazo de largo casi cero con extremos redondos. */
private const val DOT = "h0.01"

private const val CIRCLE_R9 = "A9 9 0 1 0 12 21 A9 9 0 1 0 12 3 Z"

/**
 * Iconos propios de trazo (viewport 24, grosor 2, extremos redondos). Cada uno es una sola cadena
 * de path SVG, asi que no hace falta `material-icons-extended` y el vector se arma una sola vez
 * (`lazy`). El color lo pone [ObsidianGlyph] por `tint`.
 */
enum class ObsidianIcon(private val pathData: String) {
    Home("M3 11 L12 3 L21 11 M5 10 V20 H10 V14 H14 V20 H19 V10"),
    Games(
        "M6 8 H18 A4 4 0 0 1 22 12 V15 A3 3 0 0 1 16 16 L15 14 H9 L8 16 A3 3 0 0 1 2 15 V12 A4 4 0 0 1 6 8 Z " +
            "M7 11 V15 M5 13 H9 M16 12 $DOT M18 14 $DOT",
    ),
    Network("M2 9 A15 15 0 0 1 22 9 M5 12.5 A10 10 0 0 1 19 12.5 M8.5 16 A5 5 0 0 1 15.5 16 M12 19.5 $DOT"),
    System("M3 4 H21 V16 H3 Z M8 20 H16 M12 16 V20"),
    Boost("M13 2 L4 14 H11 L10 22 L20 9 H13 Z"),
    Play("M7 4 L20 12 L7 20 Z"),
    Stop("M6 6 H18 V18 H6 Z"),
    Shield("M12 3 L20 6 V12 C20 17 16.5 20.5 12 22 C7.5 20.5 4 17 4 12 V6 Z"),
    Dns("M12 3 $CIRCLE_R9 M3 12 H21 M12 3 C15 6 15 18 12 21 C9 18 9 6 12 3"),
    Terminal("M4 6 L10 12 L4 18 M12 18 H20"),
    Cpu(
        "M7 7 H17 V17 H7 Z M10 10 H14 V14 H10 Z M9 3 V7 M15 3 V7 M9 17 V21 M15 17 V21 " +
            "M3 9 H7 M3 15 H7 M17 9 H21 M17 15 H21",
    ),
    Memory("M3 8 H21 V16 H3 Z M7 8 V12 M12 8 V12 M17 8 V12 M6 16 V19 M10 16 V19 M14 16 V19 M18 16 V19"),
    Thermal("M10 14 V5 A2 2 0 0 1 14 5 V14 A4 4 0 1 1 10 14 Z M12 10 V16"),
    Battery("M3 8 H18 V16 H3 Z M21 11 V13 M6 11 V13 M9 11 V13"),
    Permissions("M8 9 A4 4 0 1 0 8 17 A4 4 0 1 0 8 9 Z M12 13 H21 M18 13 V16 M21 13 V16"),
    Adb("M7 3 H17 A1 1 0 0 1 18 4 V20 A1 1 0 0 1 17 21 H7 A1 1 0 0 1 6 20 V4 A1 1 0 0 1 7 3 Z M12 17.5 $DOT"),
    Daemon("M4 4 H20 V10 H4 Z M4 14 H20 V20 H4 Z M8 7 $DOT M8 17 $DOT"),
    Diagnostics("M3 12 H7 L10 4 L14 20 L17 12 H21"),
    Vip("M3 8 L7 13 L12 5 L17 13 L21 8 V18 H3 Z"),
    Settings("M4 7 H9 M13 7 H20 M11 4 V10 M4 17 H13 M17 17 H20 M15 14 V20"),
    Search("M10.5 3 A7.5 7.5 0 1 0 10.5 18 A7.5 7.5 0 1 0 10.5 3 Z M16 16 L21 21"),
    Filter("M3 4 H21 L14 12.5 V20 L10 18 V12.5 Z"),
    Add("M12 5 V19 M5 12 H19"),
    Delete("M4 7 H20 M9 7 V4 H15 V7 M6 7 L7 20 H17 L18 7 M10 11 V16 M14 11 V16"),
    Check("M5 12.5 L10 17.5 L19 7"),
    Warning("M12 3 L22 20 H2 Z M12 10 V14 M12 17 $DOT"),
    Error("M12 3 $CIRCLE_R9 M12 7.5 V13 M12 16.5 $DOT"),
    Info("M12 3 $CIRCLE_R9 M12 11 V16.5 M12 7.5 $DOT"),
    ChevronRight("M9 5 L16 12 L9 19"),
    ExpandMore("M5 9 L12 16 L19 9"),
    Close("M6 6 L18 18 M18 6 L6 18"),
    Back("M19 12 H5 M11 6 L5 12 L11 18"),
    Refresh("M20 12 A8 8 0 1 1 17.66 6.34 M20 4 V9 H15"),
    Share(
        "M18 2 A3 3 0 1 0 18 8 A3 3 0 1 0 18 2 Z M6 9 A3 3 0 1 0 6 15 A3 3 0 1 0 6 9 Z " +
            "M18 16 A3 3 0 1 0 18 22 A3 3 0 1 0 18 16 Z M8.6 10.5 L15.4 6.5 M8.6 13.5 L15.4 17.5",
    ),
    Lock("M5 11 H19 V21 H5 Z M8 11 V7 A4 4 0 0 1 16 7 V11"),
    ;

    val vector: ImageVector by lazy(LazyThreadSafetyMode.NONE) { buildVector(name, pathData) }
}

private fun buildVector(name: String, pathData: String): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = ObsidianDimens.Space24,
    defaultHeight = ObsidianDimens.Space24,
    viewportWidth = VIEWPORT,
    viewportHeight = VIEWPORT,
).addPath(
    pathData = PathParser().parsePathString(pathData).toNodes(),
    stroke = SolidColor(Color.Black),
    strokeLineWidth = STROKE_WIDTH,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
).build()

/**
 * Unico punto de entrada para pintar un icono.
 *
 * @param contentDescription texto localizado para TalkBack; `null` solo si el icono es decorativo
 *   (el texto de al lado ya lo describe).
 */
@Composable
fun ObsidianGlyph(
    icon: ObsidianIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = ObsidianDimens.Space24,
) {
    Icon(
        imageVector = icon.vector,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = tint,
    )
}
