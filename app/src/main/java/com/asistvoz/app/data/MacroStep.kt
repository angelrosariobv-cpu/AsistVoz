package com.asistvoz.app.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Paso de una acción MACRO / secuencia.
 *
 * @param actionType nombre de [ActionType] (nunca MACRO, para evitar anidar).
 * @param value valor de la acción (búsqueda, duración, número, etc.).
 * @param delayMs pausa antes de continuar con el siguiente paso.
 */
data class MacroStep(
    val actionType: String,
    val value: String = "",
    val delayMs: Long = 500L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("actionType", actionType)
        put("value", value)
        put("delayMs", delayMs)
    }

    companion object {
        const val DEFAULT_DELAY_MS = 500L
        val quickDelaysMs: List<Long> = listOf(0L, 500L, 1000L, 2000L, 2500L, 3000L)

        /** Lista JSON guardada en `VoiceCommand.value` para la acción MACRO. */
        fun encodeList(steps: List<MacroStep>): String {
            val array = JSONArray()
            steps.forEach { array.put(it.toJson()) }
            return array.toString()
        }

        /** Lee la lista JSON de pasos; devuelve vacío si no es válida. */
        fun parseList(raw: String): List<MacroStep> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                val array = JSONArray(raw)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val action = obj.optString("actionType").trim()
                        if (action.isEmpty()) continue
                        val value = obj.optString("value").takeUnless { it == "null" } ?: ""
                        add(
                            MacroStep(
                                actionType = action,
                                value = value,
                                delayMs = obj.optLong("delayMs", DEFAULT_DELAY_MS)
                                    .coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
