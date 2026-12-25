package com.asistvoz.app.data

import java.util.Locale

/**
 * Coordenadas relativas de pantalla (0..1) independientes de la densidad y
 * resolución del teléfono. Se guardan en [VoiceCommand.value] con el formato
 * "0.50,0.85" (por ejemplo, centro horizontal y parte inferior).
 */
data class ScreenPoint(
    val xPercent: Float,
    val yPercent: Float
) {
    fun format(): String = format(xPercent, yPercent)

    companion object {
        fun parse(raw: String): ScreenPoint? {
            val parts = raw.trim().split(',')
            if (parts.size != 2) return null
            val x = parts[0].trim().toFloatOrNull() ?: return null
            val y = parts[1].trim().toFloatOrNull() ?: return null
            if (x.isNaN() || y.isNaN()) return null
            if (x < 0f || x > 1f || y < 0f || y > 1f) return null
            return ScreenPoint(xPercent = x, yPercent = y)
        }

        fun format(xPercent: Float, yPercent: Float): String = String.format(
            Locale.US,
            "%.2f,%.2f",
            xPercent.coerceIn(0f, 1f),
            yPercent.coerceIn(0f, 1f)
        )
    }
}
