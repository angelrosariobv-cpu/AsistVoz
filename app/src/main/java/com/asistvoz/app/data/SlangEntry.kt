package com.asistvoz.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Entrada del diccionario global de jerga / alias fonéticos.
 *
 * [word] es la palabra que aparece en las frases de los comandos (normalizada:
 * minúsculas, sin tildes ni puntuación). [aliases] son las formas alternativas
 * que Vosk puede transcribir para esa palabra (también normalizadas).
 */
data class SlangEntry(
    val id: String = UUID.randomUUID().toString(),
    val word: String,
    val aliases: List<String> = emptyList()
) {
    fun normalized(): SlangEntry = copy(
        word = TextNormalizer.normalizePhrase(word),
        aliases = aliases
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("word", word)
        put("aliases", JSONArray(aliases))
    }

    companion object {
        fun fromJson(json: JSONObject): SlangEntry? {
            val word = TextNormalizer.normalizePhrase(json.optString("word"))
            if (word.isEmpty()) return null

            val rawAliases = json.optJSONArray("aliases") ?: JSONArray()
            val aliases = LinkedHashSet<String>()
            for (i in 0 until rawAliases.length()) {
                val alias = TextNormalizer.normalizePhrase(rawAliases.optString(i))
                if (alias.isNotEmpty()) aliases.add(alias)
            }

            val rawId = json.optString("id")
            val id = if (rawId.isBlank() || rawId == "null") UUID.randomUUID().toString() else rawId
            return SlangEntry(id = id, word = word, aliases = aliases.toList())
        }
    }
}
