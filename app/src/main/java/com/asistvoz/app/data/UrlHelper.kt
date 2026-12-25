package com.asistvoz.app.data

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
}
