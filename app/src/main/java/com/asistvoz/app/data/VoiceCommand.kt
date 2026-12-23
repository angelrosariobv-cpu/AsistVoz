package com.asistvoz.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Comando de voz personalizado.
 *
 * @param phrases frases normalizadas (minúsculas, sin tildes, sin puntuación).
 * @param value número de teléfono, packageName de la app o URI local del audio.
 */
data class VoiceCommand(
    val id: String = UUID.randomUUID().toString(),
    val phrases: List<String>,
    val action: ActionType,
    val value: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("phrases", JSONArray(phrases))
        put("action", action.name)
        put("value", value)
    }

    companion object {
        fun fromJson(json: JSONObject): VoiceCommand? {
            val actionName = json.optString("action")
            // Compatibilidad: versiones anteriores guardaban LLAMAR_WHATSAPP.
            // Ahora se unifica en ABRIR_CHAT_WHATSAPP sin borrar el comando.
            val action = if (actionName == "LLAMAR_WHATSAPP") {
                ActionType.ABRIR_CHAT_WHATSAPP
            } else {
                ActionType.entries.firstOrNull { it.name == actionName }
            } ?: return null
            val array = json.optJSONArray("phrases") ?: return null
            val phrases = LinkedHashSet<String>()
            for (i in 0 until array.length()) {
                val normalized = TextNormalizer.normalizePhrase(array.optString(i))
                if (normalized.isNotEmpty()) phrases.add(normalized)
            }
            if (phrases.isEmpty()) return null
            val rawId = json.optString("id")
            val id = if (rawId.isBlank() || rawId == "null") UUID.randomUUID().toString() else rawId
            val value = json.optString("value").takeUnless { it == "null" } ?: ""
            return VoiceCommand(
                id = id,
                phrases = phrases.toList(),
                action = action,
                value = value
            )
        }
    }
}
