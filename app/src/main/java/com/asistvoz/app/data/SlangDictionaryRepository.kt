package com.asistvoz.app.data

import android.content.Context
import com.asistvoz.app.audio.VoiceListenerService
import org.json.JSONArray

/**
 * Persistencia del diccionario global de jerga en SharedPreferences + JSON.
 * Cada cambio avisa al servicio de escucha para recargar la gramática en
 * caliente sin reiniciar la app.
 */
object SlangDictionaryRepository {

    private const val PREFS_NAME = "asistvoz_slang_dictionary"
    private const val KEY_ENTRIES = "entries_json"

    private val lock = Any()

    fun loadEntries(context: Context): List<SlangEntry> = synchronized(lock) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return emptyList()
        return parseEntries(raw)
    }

    /**
     * Normaliza, guarda y notifica al servicio. Devuelve la lista tal como
     * quedó persistida.
     */
    fun saveEntries(
        context: Context,
        entries: List<SlangEntry>,
        notifyService: Boolean = true
    ): List<SlangEntry> {
        val appContext = context.applicationContext
        val normalized = entries
            .map { it.normalized() }
            .filter { it.word.isNotEmpty() }
            .distinctBy { it.id }

        synchronized(lock) {
            val array = JSONArray()
            normalized.forEach { array.put(it.toJson()) }
            // commit() garantiza que el servicio lea los datos frescos al
            // instante, aunque viva en otra instancia o proceso.
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ENTRIES, array.toString())
                .commit()
        }
        if (notifyService) {
            GrammarRevision.bump(appContext)
            // Recarga la gramática de Vosk si el servicio está escuchando.
            VoiceListenerService.notifyGrammarChanged(appContext)
        }
        return normalized
    }

    private fun parseEntries(raw: String): List<SlangEntry> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    SlangEntry.fromJson(obj)?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }
}
