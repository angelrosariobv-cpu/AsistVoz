package com.asistvoz.app.data

import android.content.Context
import com.asistvoz.app.audio.VoiceListenerService
import org.json.JSONArray

/**
 * Preferencias persistentes de reconocimiento:
 * - «Modo libre (sin gramática)» (la escucha continua siempre usa Modo Libre).
 * - «Ignorar si hay video/música sonando» (activado por defecto).
 * - «Exigir palabra de activación» + lista exacta de alias (por ejemplo
 *   jarvis, yarvis, yarbis).
 *
 * Los cambios de palabra de activación ya no recargan Vosk porque la validación
 * exacta se hace en onResult; la gramática restringida no se usa en escucha
 * continua.
 */
object RecognitionModeRepository {

    private const val PREFS_NAME = "asistvoz_recognition"
    // Clave nueva: en v1.0.16 el valor por defecto pasa a ser Modo libre activo.
    private const val KEY_FREE_MODE = "free_mode_v2"
    private const val KEY_IGNORE_MULTIMEDIA = "ignore_multimedia"
    private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
    private const val KEY_WAKE_WORD = "wake_word"
    private const val KEY_WAKE_WORDS = "wake_words_v2"
    private const val KEY_TRAINED_WAKE_WORDS = "wake_words_trained_v1"
    private const val KEY_FLOATING_BUBBLE = "floating_bubble_enabled"
    // v1.0.31: palabra de activación en español real (independiente de las
    // claves heredadas de «jarvis» para no reutilizar valores antiguos).
    private const val KEY_ACTIVATION_ENABLED = "activation_enabled_v3"
    private const val KEY_ACTIVATION_WORDS = "activation_words_v3"
    const val DEFAULT_WAKE_WORD = "jarvis"
    val DEFAULT_WAKE_WORDS: List<String> = listOf("jarvis", "yarvis", "yarbis")
    val DEFAULT_ACTIVATION_WORDS: List<String> = listOf("asistente", "compu")

    /**
     * Variantes con las que Vosk (vosk-model-small-es-0.42) suele transcribir
     * «Jarvis» dicho rápido o suave. Se añaden automáticamente si el usuario
     * escribe «jarvis» como palabra de activación.
     */
    val JARVIS_ACTIVATION_VARIANTS: List<String> = listOf(
        "jarvis", "yarvis", "yarbis", "jarbis", "yaris", "jaris",
        "ya vis", "ya bis", "arvis", "arbis"
    )

    /**
     * Expande «jarvis» a sus variantes conocidas solo si el usuario aún no
     * tiene variantes propias; así puede editar/eliminar variantes y sus
     * cambios se respetan en siguientes guardados.
     */
    private fun expandJarvisVariants(words: List<String>): List<String> {
        val normalized = words
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        if ("jarvis" !in normalized) return normalized
        val extraVariants = JARVIS_ACTIVATION_VARIANTS.filter { it != "jarvis" }
        if (normalized.any { it in extraVariants }) return normalized
        val result = LinkedHashSet<String>()
        for (word in normalized) {
            if (word == "jarvis") {
                result.addAll(JARVIS_ACTIVATION_VARIANTS)
            } else {
                result.add(word)
            }
        }
        return result.toList()
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isFreeMode(context: Context): Boolean = prefs(context)
        .getBoolean(KEY_FREE_MODE, true)

    fun setFreeMode(context: Context, enabled: Boolean): Boolean {
        val appContext = context.applicationContext
        prefs(appContext).edit()
            .putBoolean(KEY_FREE_MODE, enabled)
            .commit()
        GrammarRevision.bump(appContext)
        VoiceListenerService.notifyGrammarChanged(appContext)
        return enabled
    }

    // ---------- Palabra de activación v1.0.31 (asistente / compu) ----------

    /** Exigir palabra de activación antes de cada comando (activado por defecto). */
    fun isActivationEnabled(context: Context): Boolean = prefs(context)
        .getBoolean(KEY_ACTIVATION_ENABLED, true)

    fun activationWords(context: Context): List<String> {
        val raw = prefs(context).getString(KEY_ACTIVATION_WORDS, null)
        val parsed = parseStoredWakeWords(raw)
        return expandJarvisVariants(parsed.ifEmpty { DEFAULT_ACTIVATION_WORDS })
    }

    fun setActivationEnabled(context: Context, enabled: Boolean): Boolean {
        val appContext = context.applicationContext
        prefs(appContext).edit()
            .putBoolean(KEY_ACTIVATION_ENABLED, enabled)
            .commit()
        GrammarRevision.bump(appContext)
        VoiceListenerService.notifyGrammarChanged(appContext)
        return enabled
    }

    /** Guarda palabras de activación separadas por coma o salto de línea. */
    fun setActivationWords(context: Context, raw: String): List<String> {
        val appContext = context.applicationContext
        val baseWords = parseWakeWords(raw).ifEmpty { DEFAULT_ACTIVATION_WORDS }
        val words = expandJarvisVariants(baseWords)
        val array = JSONArray()
        words.forEach { array.put(it) }
        prefs(appContext).edit()
            .putString(KEY_ACTIVATION_WORDS, array.toString())
            .commit()
        GrammarRevision.bump(appContext)
        VoiceListenerService.notifyGrammarChanged(appContext)
        return words
    }

    /** Activado por defecto: ignora comandos si AudioManager.isMusicActive. */
    fun isIgnoreMultimedia(context: Context): Boolean = prefs(context)
        .getBoolean(KEY_IGNORE_MULTIMEDIA, true)

    fun setIgnoreMultimedia(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit()
            .putBoolean(KEY_IGNORE_MULTIMEDIA, enabled)
            .commit()
        // El servicio lee esta preferencia fresca en cada onResult; no hace
        // falta recrear el Recognizer ni la gramática.
        return enabled
    }

    fun isWakeWordEnabled(context: Context): Boolean = prefs(context)
        .getBoolean(KEY_WAKE_WORD_ENABLED, false)

    /** Palabra principal normalizada (primer alias configurado). */
    fun wakeWord(context: Context): String =
        wakeWords(context).firstOrNull() ?: DEFAULT_WAKE_WORD

    /**
     * Lista normalizada de alias exactos de la palabra de activación.
     * Admite el formato nuevo JSON (v2) y el valor único legado.
     */
    fun wakeWords(context: Context): List<String> {
        val p = prefs(context)
        val rawNew = p.getString(KEY_WAKE_WORDS, null)
        if (!rawNew.isNullOrBlank()) {
            val parsed = runCatching {
                val array = JSONArray(rawNew)
                buildList {
                    for (i in 0 until array.length()) {
                        val normalized = TextNormalizer.normalizePhrase(array.optString(i))
                        if (normalized.isNotEmpty() && normalized !in this) add(normalized)
                    }
                }
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) return parsed
        }
        val legacy = p.getString(KEY_WAKE_WORD, null)
        if (!legacy.isNullOrBlank()) {
            val parsed = parseWakeWords(legacy)
            if (parsed.isNotEmpty()) return parsed
        }
        return DEFAULT_WAKE_WORDS
    }

    fun setWakeWordEnabled(context: Context, enabled: Boolean): Boolean {
        val appContext = context.applicationContext
        prefs(appContext).edit()
            .putBoolean(KEY_WAKE_WORD_ENABLED, enabled)
            .apply()
        // La validación exacta se hace en onResult con la lista fresca:
        // no hace falta recrear el Recognizer en Modo Libre.
        return enabled
    }

    /** Guarda una o varias palabras/alias separados por coma, punto y coma o salto de línea. */
    fun setWakeWords(context: Context, raw: String): List<String> {
        val words = parseWakeWords(raw).ifEmpty { DEFAULT_WAKE_WORDS }
        val array = JSONArray()
        words.forEach { array.put(it) }
        prefs(context).edit()
            .putString(KEY_WAKE_WORDS, array.toString())
            .putString(KEY_WAKE_WORD, words.first())
            .apply()
        return words
    }

    /** Compatibilidad: guarda una lista (o un único alias) y devuelve el principal. */
    fun setWakeWord(context: Context, raw: String): String =
        setWakeWords(context, raw).firstOrNull() ?: DEFAULT_WAKE_WORD

    private fun parseWakeWords(raw: String): List<String> {
        return raw.split(',', ';', '\n')
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    // ---------- Variantes entrenadas de la palabra clave ----------

    private fun parseStoredWakeWords(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val normalized = TextNormalizer.normalizePhrase(array.optString(i))
                    if (normalized.isNotEmpty() && normalized !in this) add(normalized)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Variantes capturadas del entrenamiento guiado (pueden ser multi-palabra). */
    fun trainedWakeWords(context: Context): List<String> =
        parseStoredWakeWords(prefs(context).getString(KEY_TRAINED_WAKE_WORDS, null))

    fun setTrainedWakeWords(context: Context, words: List<String>): List<String> {
        val normalized = words
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        val array = JSONArray()
        normalized.forEach { array.put(it) }
        prefs(context).edit()
            .putString(KEY_TRAINED_WAKE_WORDS, array.toString())
            .apply()
        return normalized
    }

    fun addTrainedWakeWord(context: Context, raw: String): List<String> {
        val normalized = TextNormalizer.normalizePhrase(raw)
        if (normalized.isEmpty()) return trainedWakeWords(context)
        val current = trainedWakeWords(context)
        if (normalized in current) return current
        return setTrainedWakeWords(context, current + normalized)
    }

    fun removeTrainedWakeWord(context: Context, word: String): List<String> {
        val target = TextNormalizer.normalizePhrase(word)
        return setTrainedWakeWords(
            context,
            trainedWakeWords(context).filterNot { it == target }
        )
    }

    /**
     * Lista efectiva para la detección exacta: si existen variantes entrenadas
     * se usan SOLO esas; si no, se usan los alias manuales configurados.
     */
    fun effectiveWakeWords(context: Context): List<String> {
        val trained = trainedWakeWords(context)
        return if (trained.isNotEmpty()) trained else wakeWords(context)
    }

    /** Burbuja flotante verde neón (requiere SYSTEM_ALERT_WINDOW). */
    fun isFloatingBubbleEnabled(context: Context): Boolean = prefs(context)
        .getBoolean(KEY_FLOATING_BUBBLE, false)

    fun setFloatingBubbleEnabled(context: Context, enabled: Boolean): Boolean {
        // apply() actualiza en memoria al instante y escribe en disco en segundo plano.
        prefs(context).edit()
            .putBoolean(KEY_FLOATING_BUBBLE, enabled)
            .apply()
        // No afecta a la gramática de Vosk: solo al overlay táctil.
        return enabled
    }
}
