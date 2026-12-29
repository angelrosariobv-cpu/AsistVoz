package com.asistvoz.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.asistvoz.app.ui.theme.NeonPreset
import com.asistvoz.app.ui.theme.ThemeColorRepository

/**
 * Cambia el icono del launcher activando uno de los 6 activity-alias
 * (MainActivityGreen/Cyan/Purple/Pink/Red/Amber) y desactivando los demás.
 * Usa siempre PackageManager.DONT_KILL_APP para no cerrar la app.
 */
object AppIconSwitcher {

    private const val PACKAGE = "com.asistvoz.app"
    const val ALIAS_GREEN = "$PACKAGE.MainActivityGreen"
    const val ALIAS_CYAN = "$PACKAGE.MainActivityCyan"
    const val ALIAS_PURPLE = "$PACKAGE.MainActivityPurple"
    const val ALIAS_PINK = "$PACKAGE.MainActivityPink"
    const val ALIAS_RED = "$PACKAGE.MainActivityRed"
    const val ALIAS_AMBER = "$PACKAGE.MainActivityAmber"

    val ALL_ALIASES: List<String> = listOf(
        ALIAS_GREEN,
        ALIAS_CYAN,
        ALIAS_PURPLE,
        ALIAS_PINK,
        ALIAS_RED,
        ALIAS_AMBER
    )

    /** Alias cuyo icono es el más cercano al color personalizado [hex]. */
    fun nearestAlias(hex: String): String {
        val presets: List<NeonPreset> = ThemeColorRepository.PRESETS
        var bestAlias = ALIAS_GREEN
        var bestDistance = Double.MAX_VALUE
        for (preset in presets) {
            val distance = ThemeColorRepository.colorDistance(hex, preset.hex)
            if (distance < bestDistance) {
                bestDistance = distance
                bestAlias = preset.alias
            }
        }
        return bestAlias
    }

    fun applyAlias(context: Context, alias: String) {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val target = alias.takeIf { it in ALL_ALIASES } ?: ALIAS_GREEN
        // Activamos primero el destino para no dejar el launcher sin icono.
        runCatching {
            pm.setComponentEnabledSetting(
                ComponentName(PACKAGE, target),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        for (candidate in ALL_ALIASES) {
            if (candidate == target) continue
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(PACKAGE, candidate),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
