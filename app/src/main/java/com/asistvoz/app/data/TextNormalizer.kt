package com.asistvoz.app.data

import java.text.Normalizer
import java.util.Locale

/**
 * Normaliza frases para Vosk: minúsculas, sin tildes ni diéresis, sin signos
 * de puntuación y con espacios simples.
 *
 * Se descompone en NFD y se eliminan las marcas combinantes, de modo que
 * "á" -> "a", "ü" -> "u" y "ñ" -> "n". El modelo pequeño de español de Vosk
 * usa vocabulario ASCII sin tildes ni "ñ" (por ejemplo "manana", "accion"),
 * así que esta forma normalizada es la que debe entrar en la gramática y la
 * que se usa al comparar lo reconocido.
 */
object TextNormalizer {

    private val multiSpace = Regex("\\s+")

    fun normalizePhrase(input: String): String {
        if (input.isBlank()) return ""
        val lowered = Normalizer.normalize(input, Normalizer.Form.NFD)
            .lowercase(Locale.ROOT)
        val out = StringBuilder(lowered.length)
        for (ch in lowered) {
            when {
                ch in 'a'..'z' || ch in '0'..'9' -> out.append(ch)
                isCombiningMark(ch) -> Unit // quita tildes, diéresis y virgulillas
                ch.isWhitespace() -> out.append(' ')
                else -> out.append(' ') // puntuación y símbolos -> separador
            }
        }
        return out.toString().trim().replace(multiSpace, " ")
    }

    private fun isCombiningMark(ch: Char): Boolean = when (Character.getType(ch)) {
        Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt() -> true
        else -> false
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
