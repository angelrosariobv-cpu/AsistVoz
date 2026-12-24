package com.asistvoz.app.data

import java.util.Locale

/**
 * Interpreta el valor del comando TEMPORIZADOR.
 *
 * Formatos aceptados:
 * - Número directo en minutos: "5" = 5 min (300 s).
 * - Minutos explícitos: "5m", "5 min", "5 minutos".
 * - Segundos explícitos: "30s", "30 seg", "30 segundos".
 * - Compatibilidad con comandos antiguos guardados en segundos: los números
 *   sin unidad de 60 o más se interpretan como segundos (por ejemplo "600" =
 *   10 min y "300" = 5 min), tal como se guardaban antes.
 */
object TimerValue {

    private val TIMER_REGEX = Regex(
        "^(\\d{1,7})\\s*(s|seg|segs|segundo|segundos|m|min|mins|minuto|minutos)?$"
    )
    private val SPACES_REGEX = Regex("\\s+")

    val quickMinutes: List<Int> = listOf(1, 3, 5, 10, 15, 30)

    fun parseSeconds(raw: String): Int? {
        val cleaned = raw.trim().lowercase(Locale.ROOT)
        if (cleaned.isEmpty()) return null
        val match = TIMER_REGEX.matchEntire(cleaned) ?: return null
        val amount = match.groupValues[1].toLongOrNull() ?: return null
        if (amount <= 0L) return null
        val unit = match.groupValues[2]
        val seconds = when {
            unit.startsWith("s") -> amount
            unit.startsWith("m") -> amount * 60L
            amount < 60L -> amount * 60L // número directo = minutos
            else -> amount // compatibilidad: valor antiguo en segundos
        }
        if (seconds <= 0L || seconds > Int.MAX_VALUE.toLong()) return null
        return seconds.toInt()
    }

    /** Devuelve el valor normalizado para guardar (minúsculas, sin espacios). */
    fun normalizeForStorage(raw: String): String? {
        val cleaned = raw.trim().lowercase(Locale.ROOT).replace(SPACES_REGEX, "")
        return if (parseSeconds(cleaned) != null) cleaned else null
    }

    /** Valor canónico para los chips rápidos: 5 -> "5m". */
    fun chipValue(minutes: Int): String = "${minutes}m"

    fun formatLabel(seconds: Int): String = when {
        seconds >= 3600 && seconds % 3600 == 0 -> "${seconds / 3600} h"
        seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
        seconds > 60 -> "${seconds / 60} min ${seconds % 60} s"
        else -> "$seconds s"
    }

    fun describe(raw: String): String {
        val seconds = parseSeconds(raw) ?: return raw.ifBlank { "sin duración" }
        return formatLabel(seconds)
    }
}
