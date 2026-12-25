package com.asistvoz.app.data

import android.content.Context
import com.asistvoz.app.audio.VoiceListenerService

/**
 * Preferencias persistentes de reconocimiento:
 * - «Modo libre (sin gramática)».
 * - «Ignorar si hay video/música sonando» (activado por defecto).
 * - «Exigir palabra de activación» + palabra normalizada (ej. «telefono», «cel»).
 *
 * Cualquier cambio que afecte a la gramática de Vosk incrementa
 * GrammarRevision y avisa a VoiceListenerService para recargarla en caliente.
 */
object RecognitionModeRepository {

    private const val PREFS_NAME = "asistvoz_recognition"
    // Clave nueva: en v1.0.16 el valor por defecto pasa a ser Modo libre activo.
    private const val KEY_FREE_MODE = "free_mode_v2"
    private const val KEY_IGNORE_MULTIMEDIA = "ignore_multimedia"
    private const val KEY_WAKE_WORD_ENABLED = "wake_word_enabled"
    private const val KEY_WAKE_WORD = "wake_word"
    private const val KEY_FLOATING_BUBBLE = "floating_bubble_enabled"
    const val DEFAULT_WAKE_WORD = "telefono"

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

    /** Palabra normalizada (minúsculas, sin tildes ni puntuación). */
    fun wakeWord(context: Context): String {
        val raw = prefs(context).getString(KEY_WAKE_WORD, DEFAULT_WAKE_WORD)
            ?: DEFAULT_WAKE_WORD
        return TextNormalizer.normalizePhrase(raw).ifEmpty { DEFAULT_WAKE_WORD }
    }

    fun setWakeWordEnabled(context: Context, enabled: Boolean): Boolean {
        val appContext = context.applicationContext
        prefs(appContext).edit()
            .putBoolean(KEY_WAKE_WORD_ENABLED, enabled)
            .commit()
        GrammarRevision.bump(appContext)
        VoiceListenerService.notifyGrammarChanged(appContext)
        return enabled
    }

    /** Guarda la palabra normalizada; si queda vacía usa [DEFAULT_WAKE_WORD]. */
    fun setWakeWord(context: Context, raw: String): String {
        val appContext = context.applicationContext
        val normalized = TextNormalizer.normalizePhrase(raw).ifEmpty { DEFAULT_WAKE_WORD }
        prefs(appContext).edit()
            .putString(KEY_WAKE_WORD, normalized)
            .commit()
        GrammarRevision.bump(appContext)
        VoiceListenerService.notifyGrammarChanged(appContext)
        return normalized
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
