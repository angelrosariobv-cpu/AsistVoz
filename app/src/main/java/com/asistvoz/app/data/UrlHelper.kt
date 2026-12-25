package com.asistvoz.app.data

import java.util.Locale

/** Normaliza enlaces para ABRIR_URL: antepone https:// si falta el esquema. */
object UrlHelper {

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    /**
     * True si el texto parece un enlace web (YouTube Music, WhatsApp, etc.) y
     * no una búsqueda por palabras.
     */
    fun looksLikeUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("www.") ||
            lower.startsWith("music.youtube.com") ||
            lower.startsWith("youtube.com") ||
            lower.startsWith("youtu.be") ||
            lower.startsWith("chat.whatsapp.com")
    }
}
