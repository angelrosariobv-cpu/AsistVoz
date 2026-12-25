package com.asistvoz.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Comando de voz personalizado.
 *
 * @param phrases frases normalizadas (minúsculas, sin tildes, sin puntuación).
 * @param value número de teléfono, packageName de la app o URI local del audio.
 * @param mostrarEnPanel si aparece como botón táctil en la pestaña Panel.
 * @param repeatDurationSeconds duración total del bucle en segundos (0 = sin bucle).
 * @param repeatIntervalSeconds intervalo entre repeticiones del bucle en segundos.
 */
data class VoiceCommand(
    val id: String = UUID.randomUUID().toString(),
    val phrases: List<String>,
    val action: ActionType,
    val value: String = "",
    val mostrarEnPanel: Boolean = true,
    val repeatDurationSeconds: Int = 0,
    val repeatIntervalSeconds: Int = 0
) {
    val hasRepeat: Boolean
        get() = repeatDurationSeconds > 0 && repeatIntervalSeconds > 0

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("phrases", JSONArray(phrases))
        put("action", action.name)
        put("value", value)
        put("mostrarEnPanel", mostrarEnPanel)
        put("repeatDurationSeconds", repeatDurationSeconds)
        put("repeatIntervalSeconds", repeatIntervalSeconds)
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
            // Los comandos guardados antes de v1.0.20 no tienen estos campos:
            // por defecto se muestran en el panel y no tienen bucle.
            val mostrarEnPanel = if (json.has("mostrarEnPanel")) {
                json.optBoolean("mostrarEnPanel", true)
            } else {
                true
            }
            val repeatDurationSeconds = json.optInt("repeatDurationSeconds", 0).coerceAtLeast(0)
            val repeatIntervalSeconds = json.optInt("repeatIntervalSeconds", 0).coerceAtLeast(0)
            return VoiceCommand(
                id = id,
                phrases = phrases.toList(),
                action = action,
                value = value,
                mostrarEnPanel = mostrarEnPanel,
                repeatDurationSeconds = repeatDurationSeconds,
                repeatIntervalSeconds = repeatIntervalSeconds
            )
        }
    }
}
