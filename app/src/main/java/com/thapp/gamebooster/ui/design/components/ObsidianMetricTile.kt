package com.thapp.gamebooster.ui.design.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.thapp.gamebooster.ui.design.tokens.ObsidianTheme

/**
 * Metrica en vivo (FPS, ms, grados, memoria, red). El valor usa `metricLarge` con numeros
 * tabulares, asi que los digitos no cambian de ancho al actualizarse. `progress` (0..1) dibuja
 * una barra fina animada. TalkBack lee la tarjeta como una sola frase "etiqueta valor unidad".
 */
@Composable
fun ObsidianMetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String = "",
    tone: PillTone = PillTone.Neutral,
    progress: Float? = null,
) {
    val colors = ObsidianTheme.colors
    val dimens = ObsidianTheme.dimens
    val accent = tone.toneColors(colors).accent
    val valueColor = if (tone == PillTone.Neutral) colors.TextPrimary else accent
    val clamped = (progress ?: 0f).coerceIn(0f, 1f)
    val fraction by animateFloatAsState(
        targetValue = clamped,
        animationSpec = ObsidianTheme.motion.standard(),
        label = "metricProgress",
    )
    val spoken = listOf(label, value, unit).filter { it.isNotEmpty() }.joinToString(" ")
    ObsidianPanel(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = spoken
            if (progress != null) progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f)
        },
        contentPadding = dimens.Space12,
    ) {
        Text(
            text = label,
            style = ObsidianTheme.typography.labelMedium,
            color = colors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.padding(top = dimens.Space4),
            horizontalArrangement = Arrangement.spacedBy(dimens.Space4),
        ) {
            Text(
                text = value,
                modifier = Modifier.alignByBaseline(),
                style = ObsidianTheme.typography.metricLarge,
                color = valueColor,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Text(
                    text = unit,
                    modifier = Modifier.alignByBaseline(),
                    style = ObsidianTheme.typography.labelMedium,
                    color = colors.TextMuted,
                    maxLines = 1,
                )
            }
        }
        if (progress != null) {
            Box(
                modifier = Modifier
                    .padding(top = dimens.Space8)
                    .fillMaxWidth()
                    .height(dimens.Space4)
                    .clip(ObsidianTheme.shapes.Pill)
                    .background(colors.Border),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .background(accent),
                )
            }
        }
    }
}
