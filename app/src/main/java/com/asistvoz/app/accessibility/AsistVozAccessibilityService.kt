package com.asistvoz.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent

/**
 * Servicio de accesibilidad mínimo y sin lectura de contenido. Solo se usa
 * para ejecutar acciones del sistema:
 * - GLOBAL_ACTION_LOCK_SCREEN (bloquear pantalla)
 * - GLOBAL_ACTION_POWER_DIALOG (menú de apagado / reinicio)
 * - GLOBAL_ACTION_TAKE_SCREENSHOT (captura de pantalla, Android 9+)
 * - Gesto vertical de deslizar hacia abajo (bajar / siguiente video)
 * - Toque/clic sintético en coordenadas relativas de pantalla (CLICK_PANTALLA)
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

    /**
     * Realiza un toque/clic sintético en la pantalla.
     *
     * @param xPercent posición horizontal relativa (0.0 = izquierda, 1.0 = derecha).
     * @param yPercent posición vertical relativa (0.0 = arriba, 1.0 = abajo).
     * @return true si el sistema aceptó el gesto.
     */
    fun performTap(xPercent: Float, yPercent: Float): Boolean {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return false
        val x = (xPercent.coerceIn(0f, 1f) * width)
            .coerceIn(0f, (width - 1).toFloat())
        val y = (yPercent.coerceIn(0f, 1f) * height)
            .coerceIn(0f, (height - 1).toFloat())
        val path = Path().apply {
            moveTo(x, y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 50L)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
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

        /** Ejecuta un toque sintético si el servicio de accesibilidad está conectado. */
        fun performTapIfConnected(xPercent: Float, yPercent: Float): Boolean {
            val service = instance ?: return false
            return service.performTap(xPercent, yPercent)
        }

        /**
         * Desliza el dedo verticalmente desde el 75 % hasta el 25 % de la
         * altura de la pantalla, en el centro horizontal, durante ~300 ms.
         * Sirve para bajar o pasar al siguiente video en TikTok, Reels, etc.
         */
        fun performSwipeDownIfConnected(): Boolean {
            val service = instance ?: return false
            return runCatching {
                val metrics = service.resources.displayMetrics
                val centerX = metrics.widthPixels / 2f
                val startY = metrics.heightPixels * 0.75f
                val endY = metrics.heightPixels * 0.25f
                val path = Path().apply {
                    moveTo(centerX, startY)
                    lineTo(centerX, endY)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, 300L)
                val gesture = GestureDescription.Builder()
                    .addStroke(stroke)
                    .build()
                service.dispatchGesture(gesture, null, null)
            }.getOrDefault(false)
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
