package com.asistvoz.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad mínimo y sin lectura de contenido. Solo se usa
 * para ejecutar acciones globales del sistema:
 * - GLOBAL_ACTION_LOCK_SCREEN (bloquear pantalla)
 * - GLOBAL_ACTION_POWER_DIALOG (menú de apagado / reinicio)
 */
class AsistVozAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No se lee ni se inspecciona el contenido de la pantalla.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var instance: AsistVozAccessibilityService? = null

        /** True si el sistema tiene el servicio conectado y listo para usar. */
        fun isConnected(): Boolean = instance != null

        /**
         * Ejecuta una acción global de accesibilidad. Devuelve false si el
         * servicio no está conectado o el sistema rechaza la acción.
         */
        fun performGlobalActionIfConnected(action: Int): Boolean {
            val service = instance ?: return false
            return runCatching { service.performGlobalAction(action) }.getOrDefault(false)
        }

        /**
         * Comprueba en Settings.Secure si AsistVoz está habilitado en
         * Accesibilidad (aunque el servicio aún no se haya conectado).
         */
        fun isServiceEnabled(context: Context): Boolean {
            val expected = ComponentName(
                context.packageName,
                AsistVozAccessibilityService::class.java.name
            )
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next()) ?: continue
                if (component == expected) return true
            }
            return false
        }
    }
}
