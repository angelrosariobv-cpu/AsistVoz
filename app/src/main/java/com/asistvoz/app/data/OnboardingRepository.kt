package com.asistvoz.app.data

import android.content.Context

/** Persistencia del tutorial de bienvenida (solo se muestra la primera vez). */
object OnboardingRepository {

    private const val PREFS_NAME = "asistvoz_onboarding"
    private const val KEY_COMPLETED = "completed_v1"

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isCompleted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COMPLETED, false)

    fun markCompleted(context: Context) {
        prefs(context).edit().putBoolean(KEY_COMPLETED, true).apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().putBoolean(KEY_COMPLETED, false).apply()
    }
}
