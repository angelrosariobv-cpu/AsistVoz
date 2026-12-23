package com.asistvoz.app.data

import android.content.Context

/**
 * Revisión persistente de la gramática. Se incrementa cada vez que se guardan
 * comandos o entradas del diccionario de jerga. El servicio de escucha la
 * comprueba periódicamente además de atender ACTION_RELOAD_GRAMMAR, de modo
 * que una recarga nunca se pierde aunque el intent no llegue o el servicio
 * viva en otra instancia.
 */
internal object GrammarRevision {

    private const val PREFS_NAME = "asistvoz_grammar_revision"
    private const val KEY_REVISION = "revision"

    private val lock = Any()

    fun current(context: Context): Long {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_REVISION, 0L)
    }

    fun bump(context: Context): Long = synchronized(lock) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getLong(KEY_REVISION, 0L) + 1L
        prefs.edit().putLong(KEY_REVISION, next).commit()
        next
    }
}
