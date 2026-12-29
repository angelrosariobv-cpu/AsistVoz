package com.asistvoz.app.data

import android.content.Context

/** Opción de código de país para el selector/onboarding. */
data class CountryOption(
    val name: String,
    val code: String
) {
    val display: String get() = "+$code"
}

/**
 * Código de país telefónico configurable para los enlaces de WhatsApp.
 * Se guarda en SharedPreferences «asistvoz_country_code» (clave country_code)
 * como dígitos sin «+» (por ejemplo 507, 52, 34, 1, 57).
 */
object CountryCodeRepository {

    private const val PREFS_NAME = "asistvoz_country_code"
    private const val KEY_COUNTRY_CODE = "country_code"

    const val DEFAULT_COUNTRY_CODE = "507"

    val COMMON_COUNTRIES: List<CountryOption> = listOf(
        CountryOption("Panamá", "507"),
        CountryOption("México", "52"),
        CountryOption("España", "34"),
        CountryOption("EE. UU. / Canadá", "1"),
        CountryOption("Colombia", "57"),
        CountryOption("Perú", "51"),
        CountryOption("Argentina", "54"),
        CountryOption("Chile", "56"),
        CountryOption("Ecuador", "593"),
        CountryOption("Venezuela", "58"),
        CountryOption("Costa Rica", "506"),
        CountryOption("Guatemala", "502")
    )

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(context: Context): String {
        val stored = normalize(prefs(context).getString(KEY_COUNTRY_CODE, null))
        return stored ?: DEFAULT_COUNTRY_CODE
    }

    fun getDisplay(context: Context): String = "+${get(context)}"

    fun set(context: Context, raw: String): String {
        val code = normalize(raw) ?: DEFAULT_COUNTRY_CODE
        prefs(context).edit().putString(KEY_COUNTRY_CODE, code).apply()
        return code
    }

    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val digits = raw.filter { it.isDigit() }.take(4)
        return digits.takeIf { it.length in 1..4 }
    }
}
