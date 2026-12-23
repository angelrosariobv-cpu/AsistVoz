package com.asistvoz.app.data

import android.content.Context
import com.asistvoz.app.audio.VoiceListenerService

/**
 * Preferencia persistente para el diagnóstico «Modo libre (sin gramática)».
 * Cuando está activo, VoiceListenerService crea Recognizer(model, 16000f) sin
 * grammarJson para comprobar si Vosk reconoce las palabras en modo libre.
 */
object RecognitionModeRepository {

    private const val PREFS_NAME = "asistvoz_recognition"
    private const val KEY_FREE_MODE = "free_mode"

    fun isFreeMode(context: Context): Boolean {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_FREE_MODE, false)
    }

    fun setFreeMode(context: Context, enabled: Boolean): Boolean {
        val appContext = context.applicationContext
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FREE_MODE, enabled)
            .commit()
        GrammarRevision.bump(appContext)
        VoiceListenerService.notifyGrammarChanged(appContext)
        return enabled
    }
}
