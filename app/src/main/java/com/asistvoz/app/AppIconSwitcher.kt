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

    // Los alias se resuelven contra el namespace (com.asistvoz.app), mientras
    // que el paquete instalado es applicationId (com.asistvoz.universal).
    private const val ALIAS_NAMESPACE = "com.asistvoz.app"
    const val ALIAS_GREEN = "$ALIAS_NAMESPACE.MainActivityGreen"
    const val ALIAS_CYAN = "$ALIAS_NAMESPACE.MainActivityCyan"
    const val ALIAS_PURPLE = "$ALIAS_NAMESPACE.MainActivityPurple"
    const val ALIAS_PINK = "$ALIAS_NAMESPACE.MainActivityPink"
    const val ALIAS_RED = "$ALIAS_NAMESPACE.MainActivityRed"
    const val ALIAS_AMBER = "$ALIAS_NAMESPACE.MainActivityAmber"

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

    /**
     * ComponentName del alias. En la variante universal el namespace
     * (com.asistvoz.app) y el applicationId (com.asistvoz.universal) difieren,
     * así que se prueban ambos nombres de clase y PackageManager acepta el que
     * existe realmente en el manifiesto fusionado.
     */
    private fun componentCandidates(packageName: String, alias: String): List<ComponentName> {
        val suffix = alias.substringAfterLast('.')
        val classNames = linkedSetOf(alias, "$packageName.$suffix")
        return classNames.map { ComponentName(packageName, it) }
    }

    private fun setEnabled(
        pm: PackageManager,
        packageName: String,
        alias: String,
        state: Int
    ) {
        for (component in componentCandidates(packageName, alias)) {
            val result = runCatching {
                pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
            }
            if (result.isSuccess) return
        }
    }

    fun applyAlias(context: Context, alias: String) {
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val packageName = appContext.packageName
        val target = alias.takeIf { it in ALL_ALIASES } ?: ALIAS_GREEN
        // Activamos primero el destino para no dejar el launcher sin icono.
        setEnabled(pm, packageName, target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        for (candidate in ALL_ALIASES) {
            if (candidate == target) continue
            setEnabled(pm, packageName, candidate, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
        }
    }
}
