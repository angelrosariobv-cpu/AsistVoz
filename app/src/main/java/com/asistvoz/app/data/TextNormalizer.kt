package com.asistvoz.app.data

import java.text.Normalizer
import java.util.Locale

/**
 * Normaliza frases para Vosk: minúsculas, sin tildes (á é í ó ú), sin signos de
 * puntuación y con espacios simples. Se conservan la ñ y la diéresis (ü) porque
 * forman parte de palabras del vocabulario español (mañana, pingüino, etc.).
 */
object TextNormalizer {

    private val accentMap: Map<Char, Char> = mapOf(
        'á' to 'a', 'à' to 'a', 'ä' to 'a', 'â' to 'a', 'ã' to 'a',
        'é' to 'e', 'è' to 'e', 'ë' to 'e', 'ê' to 'e',
        'í' to 'i', 'ì' to 'i', 'ï' to 'i', 'î' to 'i',
        'ó' to 'o', 'ò' to 'o', 'ö' to 'o', 'ô' to 'o', 'õ' to 'o',
        'ú' to 'u', 'ù' to 'u', 'û' to 'u',
        'ç' to 'c'
    )

    private val multiSpace = Regex("\\s+")

    fun normalizePhrase(input: String): String {
        if (input.isBlank()) return ""
        val lowered = Normalizer.normalize(input, Normalizer.Form.NFC).lowercase(Locale.ROOT)
        val out = StringBuilder(lowered.length)
        for (ch in lowered) {
            val mapped = accentMap[ch] ?: ch
            when {
                mapped in 'a'..'z' || mapped in '0'..'9' || mapped == 'ñ' || mapped == 'ü' -> out.append(mapped)
                mapped.isWhitespace() -> out.append(' ')
                else -> out.append(' ')
            }
        }
        return out.toString().replace(multiSpace, " ").trim()
    }

    /**
     * Convierte el texto de un campo de la UI ("cell proyectate, cel proyectate")
     * en una lista de frases normalizadas, sin vacíos ni duplicados.
     */
    fun parsePhrases(raw: String): List<String> {
        return raw.split(',', ';', '\n')
            .map { normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /** Alias en español usado por el editor de comandos. */
    fun normalizePhrases(raw: String): List<String> = parsePhrases(raw)
}
