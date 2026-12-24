package com.asistvoz.app.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow

private data class NeonGlowLayer(
    val spread: Float,
    val color: Color
)

/**
 * Resplandor neón dibujado DETRÁS de un elemento (tarjeta principal de escucha
 * y botón flotante +).
 *
 * Optimizado para rendimiento: usa `drawWithCache` (sin `Paint`,
 * `drawIntoCanvas` ni `setShadowLayer`) para precalcular una sola vez las
 * capas translúcidas y el anillo brillante mientras no cambien tamaño, radio o
 * color. El dibujo se reutiliza entre recomposiciones y solo se invalida si el
 * propio elemento cambia de tamaño/estado.
 *
 * Debe colocarse antes de `clip`/`background`/`Surface` en la cadena de
 * modificadores para que el halo quede por fuera del relleno del elemento.
 */
fun Modifier.neonGlow(
    cornerRadius: Dp,
    glowRadius: Dp = 22.dp,
    color: Color = NeonGreen,
    alpha: Float = 0.6f
): Modifier = drawWithCache {
    if (alpha <= 0f || glowRadius <= 0.dp) {
        return@drawWithCache onDrawBehind { }
    }
    val glowPx = glowRadius.toPx()
    val cr = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
    val safeAlpha = alpha.coerceIn(0f, 1f)
    val layers = 7
    val glowLayers = Array(layers) { index ->
        val i = layers - index
        val t = i / layers.toFloat()
        val spread = glowPx * t
        val layerAlpha = (safeAlpha * 0.32f * (1f - t).pow(1.5f) + 0.012f)
            .coerceIn(0f, 1f)
        NeonGlowLayer(spread = spread, color = color.copy(alpha = layerAlpha))
    }
    val rim = 1.5.dp.toPx()
    val rimColor = color.copy(alpha = (safeAlpha * 0.85f).coerceIn(0f, 1f))

    onDrawBehind {
        for (layer in glowLayers) {
            val spread = layer.spread
            drawRoundRect(
                color = layer.color,
                topLeft = Offset(-spread, -spread),
                size = Size(
                    size.width + spread * 2f,
                    size.height + spread * 2f
                ),
                cornerRadius = CornerRadius(cr + spread, cr + spread)
            )
        }
        drawRoundRect(
            color = rimColor,
            topLeft = Offset(-rim, -rim),
            size = Size(size.width + rim * 2f, size.height + rim * 2f),
            cornerRadius = CornerRadius(cr + rim, cr + rim),
            style = Stroke(width = rim * 2f)
        )
    }
}
