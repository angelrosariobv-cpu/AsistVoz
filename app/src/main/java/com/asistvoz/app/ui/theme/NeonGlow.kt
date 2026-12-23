package com.asistvoz.app.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow

/**
 * Resplandor neón real dibujado DETRÁS de un elemento (tarjeta, chip, pestaña,
 * botón circular o FAB). Se combinan dos técnicas para que el brillo se vea
 * sobre el fondo negro puro tanto en software como en hardware:
 *
 * 1. `drawIntoCanvas` + `Paint.asFrameworkPaint().setShadowLayer(...)` con el
 *    color neón (#00FF1A) semitransparente y radio de 18–24 dp.
 * 2. Capas de rectángulos redondeados translúcidos con degradado radial
 *    implícito (alpha decreciente hacia fuera) más un borde interior brillante.
 *
 * Debe colocarse antes de `clip`/`background`/`Surface` en la cadena de
 * modificadores para que el halo quede por fuera del relleno del elemento.
 */
fun Modifier.neonGlow(
    cornerRadius: Dp,
    glowRadius: Dp = 22.dp,
    color: Color = NeonGreen,
    alpha: Float = 0.6f
): Modifier = drawBehind {
    if (alpha <= 0f || glowRadius <= 0.dp) return@drawBehind
    val glowPx = glowRadius.toPx()
    val cr = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
    val safeAlpha = alpha.coerceIn(0f, 1f)

    // 1) Halo mediante sombra nativa (setShadowLayer) cuando el canvas lo soporta.
    drawIntoCanvas { canvas ->
        val paint = Paint()
        val framework = paint.asFrameworkPaint()
        framework.isAntiAlias = true
        framework.color = color.copy(alpha = safeAlpha * 0.35f).toArgb()
        framework.setShadowLayer(
            glowPx,
            0f,
            0f,
            color.copy(alpha = safeAlpha).toArgb()
        )
        canvas.drawRoundRect(
            0f,
            0f,
            size.width,
            size.height,
            cr,
            cr,
            paint
        )
    }

    // 2) Capas de luz con caída suave hacia fuera (efecto radial visible).
    val layers = 12
    for (i in layers downTo 1) {
        val t = i / layers.toFloat()
        val spread = glowPx * t
        val layerAlpha = safeAlpha * 0.24f * (1f - t).pow(1.5f) + 0.012f
        drawRoundRect(
            color = color.copy(alpha = layerAlpha.coerceIn(0f, 1f)),
            topLeft = Offset(-spread, -spread),
            size = Size(size.width + spread * 2f, size.height + spread * 2f),
            cornerRadius = CornerRadius(cr + spread, cr + spread)
        )
    }

    // 3) Anillo interior brillante pegado al borde para intensificar el neón.
    val rim = 1.5.dp.toPx()
    drawRoundRect(
        color = color.copy(alpha = (safeAlpha * 0.85f).coerceIn(0f, 1f)),
        topLeft = Offset(-rim, -rim),
        size = Size(size.width + rim * 2f, size.height + rim * 2f),
        cornerRadius = CornerRadius(cr + rim, cr + rim),
        style = Stroke(width = rim * 2f)
    )
}
