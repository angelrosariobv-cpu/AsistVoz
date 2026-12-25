package com.asistvoz.app.data

import java.util.Locale

/**
 * Coordenadas relativas de pantalla (0..1) independientes de la densidad y
 * resolución del teléfono. Se guardan en [VoiceCommand.value] con el formato
 * "0.50,0.85" (por ejemplo, centro horizontal y parte inferior).
 *
 * Para CLICK_MANTENIDO se admite un tercer valor opcional con la duración en
 * milisegundos: "0.50,0.85,800". Si falta, se usa [DEFAULT_HOLD_MS].
 */
data class ScreenPoint(
    val xPercent: Float,
    val yPercent: Float
) {
    fun format(): String = format(xPercent, yPercent)

    companion object {
        const val DEFAULT_HOLD_MS = 800
        const val MIN_HOLD_MS = 150
        const val MAX_HOLD_MS = 5000

        fun parse(raw: String): ScreenPoint? {
            val parts = raw.trim().split(',')
            if (parts.size !in 2..3) return null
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

        fun formatWithDuration(
            xPercent: Float,
            yPercent: Float,
            durationMs: Int
        ): String = "${format(xPercent, yPercent)},${durationMs.coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)}"

        /** Lee la duración opcional de CLICK_MANTENIDO (tercer segmento). */
        fun parseHoldDurationMs(
            raw: String,
            defaultMs: Int = DEFAULT_HOLD_MS
        ): Int {
            val parts = raw.trim().split(',')
            val value = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: defaultMs
            return value.coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)
        }
    }
}
