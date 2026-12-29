package com.asistvoz.app.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.asistvoz.app.AppIconSwitcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.pow

/** Color predefinido del tema con su activity-alias de icono asociado. */
data class NeonPreset(
    val name: String,
    val hex: String,
    val alias: String
)

/**
 * Persistencia del color de acento neón (SharedPreferences «asistvoz_theme»,
 * clave accent_hex) y del activity-alias del icono (clave icon_alias).
 *
 * Expone [accent] como StateFlow<Color> para que toda la app (Material 3,
 * neonGlow, burbuja flotante, mira de punto) se actualice en vivo.
 */
object ThemeColorRepository {

    private const val PREFS_NAME = "asistvoz_theme"
    private const val KEY_ACCENT_HEX = "accent_hex"
    private const val KEY_ICON_ALIAS = "icon_alias"

    const val DEFAULT_HEX = "#00FF1A"

    val PRESETS: List<NeonPreset> = listOf(
        NeonPreset("Verde Neón (actual)", "#00FF1A", AppIconSwitcher.ALIAS_GREEN),
        NeonPreset("Cian / Azul Neón", "#00E5FF", AppIconSwitcher.ALIAS_CYAN),
        NeonPreset("Morado / Violeta", "#B300FF", AppIconSwitcher.ALIAS_PURPLE),
        NeonPreset("Rosa / Magenta", "#FF007F", AppIconSwitcher.ALIAS_PINK),
        NeonPreset("Rojo Neón", "#FF1744", AppIconSwitcher.ALIAS_RED),
        NeonPreset("Ámbar / Dorado", "#FFC400", AppIconSwitcher.ALIAS_AMBER)
    )

    private val _accent = MutableStateFlow(Color(0xFF00FF1A))
    val accent: StateFlow<Color> = _accent.asStateFlow()

    private val _accentHex = MutableStateFlow(DEFAULT_HEX)
    val accentHex: StateFlow<String> = _accentHex.asStateFlow()

    private val _iconAlias = MutableStateFlow(AppIconSwitcher.ALIAS_GREEN)
    val iconAlias: StateFlow<String> = _iconAlias.asStateFlow()

    @Volatile
    private var initialized = false

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        val p = prefs(appContext)
        val storedHex = normalizeHex(p.getString(KEY_ACCENT_HEX, null)) ?: DEFAULT_HEX
        val storedAlias = p.getString(KEY_ICON_ALIAS, null)
            ?.takeIf { it in AppIconSwitcher.ALL_ALIASES }
            ?: AppIconSwitcher.nearestAlias(storedHex)
        applyState(storedHex, storedAlias)
        initialized = true
        // Mantiene sincronizado el icono del launcher con el color guardado.
        runCatching { AppIconSwitcher.applyAlias(appContext, storedAlias) }
    }

    /**
     * Aplica y persiste un color (#RRGGBB). Si [alias] es null (color
     * personalizado), el icono cambia al activity-alias predefinido más cercano.
     */
    @Synchronized
    fun setAccent(context: Context, rawHex: String, alias: String? = null): String {
        val appContext = context.applicationContext
        val hex = normalizeHex(rawHex) ?: return _accentHex.value
        val resolvedAlias = alias
            ?.takeIf { it in AppIconSwitcher.ALL_ALIASES }
            ?: AppIconSwitcher.nearestAlias(hex)
        prefs(appContext).edit()
            .putString(KEY_ACCENT_HEX, hex)
            .putString(KEY_ICON_ALIAS, resolvedAlias)
            .apply()
        applyState(hex, resolvedAlias)
        runCatching { AppIconSwitcher.applyAlias(appContext, resolvedAlias) }
            .onFailure { /* el color ya quedó aplicado; el icono se reintentará al abrir */ }
        return hex
    }

    private fun applyState(hex: String, alias: String) {
        _accentHex.value = hex
        _accent.value = Color(argbFromHex(hex).toLong() and 0xFFFFFFFFL)
        _iconAlias.value = alias
    }

    fun normalizeHex(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("#").uppercase(Locale.US)
        if (cleaned.length != 6) return null
        if (cleaned.any { c -> c !in "0123456789ABCDEF" }) return null
        return "#$cleaned"
    }

    fun argbFromHex(hex: String): Int {
        val normalized = normalizeHex(hex) ?: DEFAULT_HEX
        val rgb = normalized.substring(1).toLong(16)
        return (0xFF000000L or rgb).toInt()
    }

    fun hexFromColor(color: Color): String =
        String.format(Locale.US, "#%06X", color.toArgb() and 0xFFFFFF)

    /** Distancia RGB cuadrática usada para elegir el icono más cercano. */
    fun colorDistance(hexA: String, hexB: String): Double {
        val a = normalizeHex(hexA) ?: DEFAULT_HEX
        val b = normalizeHex(hexB) ?: DEFAULT_HEX
        val ra = a.substring(1, 3).toInt(16)
        val ga = a.substring(3, 5).toInt(16)
        val ba = a.substring(5, 7).toInt(16)
        val rb = b.substring(1, 3).toInt(16)
        val gb = b.substring(3, 5).toInt(16)
        val bb = b.substring(5, 7).toInt(16)
        return (ra - rb).toDouble().pow(2) +
            (ga - gb).toDouble().pow(2) +
            (ba - bb).toDouble().pow(2)
    }
}
