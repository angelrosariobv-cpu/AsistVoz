package com.asistvoz.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.asistvoz.app.data.TextNormalizer
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Servicio de accesibilidad de AsistVoz:
 * - GLOBAL_ACTION_LOCK_SCREEN (bloquear pantalla)
 * - GLOBAL_ACTION_POWER_DIALOG (menú de apagado / reinicio)
 * - GLOBAL_ACTION_TAKE_SCREENSHOT (captura de pantalla, Android 9+)
 * - Gesto vertical de deslizar hacia abajo (bajar / siguiente video)
 * - Toque/clic sintético en coordenadas relativas (CLICK_PANTALLA)
 * - Búsqueda de un grupo en WhatsApp por nombre (BUSCAR_GRUPO_WHATSAPP):
 *   abre WhatsApp, pulsa el botón Buscar, escribe el nombre con ACTION_SET_TEXT
 *   y toca el primer resultado cuyo texto coincida. La ventana solo se
 *   inspecciona durante esa búsqueda; no se almacena su contenido.
 */
class AsistVozAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No se procesan eventos ni se almacena contenido de la pantalla.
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

    /** Doble toque: dos pulsaciones de 50 ms separadas ~100 ms en el mismo punto. */
    fun performDoubleTap(xPercent: Float, yPercent: Float): Boolean {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return false
        val x = (xPercent.coerceIn(0f, 1f) * width)
            .coerceIn(0f, (width - 1).toFloat())
        val y = (yPercent.coerceIn(0f, 1f) * height)
            .coerceIn(0f, (height - 1).toFloat())
        val firstPath = Path().apply { moveTo(x, y) }
        val secondPath = Path().apply { moveTo(x, y) }
        val first = GestureDescription.StrokeDescription(firstPath, 0L, 50L)
        val second = GestureDescription.StrokeDescription(secondPath, 150L, 50L)
        val gesture = GestureDescription.Builder()
            .addStroke(first)
            .addStroke(second)
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    /** Pulsación mantenida (por defecto 800 ms) en el punto indicado. */
    fun performLongPress(
        xPercent: Float,
        yPercent: Float,
        durationMs: Int = 800
    ): Boolean {
        val metrics = resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return false
        val x = (xPercent.coerceIn(0f, 1f) * width)
            .coerceIn(0f, (width - 1).toFloat())
        val y = (yPercent.coerceIn(0f, 1f) * height)
            .coerceIn(0f, (height - 1).toFloat())
        val safeDuration = durationMs.toLong().coerceIn(150L, 5000L)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, safeDuration)
        val gesture = GestureDescription.Builder()
            .addStroke(stroke)
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    // ------------------------------------------------------------ WhatsApp

    private fun launchWhatsApp(): String? {
        val launchIntent = packageManager.getLaunchIntentForPackage(WHATSAPP_PACKAGE)
            ?: return "No se encontró WhatsApp ($WHATSAPP_PACKAGE) en este dispositivo."
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(launchIntent)
            null
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: "error desconocido"
            "No se pudo abrir WhatsApp: $detail."
        }
    }

    /** Espera a que aparezca el botón de búsqueda de WhatsApp y lo pulsa. */
    private suspend fun findAndClickSearchButtonInternal(timeoutMs: Long): String? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var lastPackage: String? = null
        var sawButton = false
        while (true) {
            val root = rootInActiveWindow
            if (root != null) {
                val pkg = root.packageName?.toString()
                lastPackage = pkg
                if (pkg == WHATSAPP_PACKAGE) {
                    val button = findSearchButtonNode(root)
                    if (button != null) {
                        sawButton = true
                        if (clickNodeOrAncestor(button)) return null
                    }
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) break
            delay(POLL_INTERVAL_MS)
        }
        return when {
            sawButton -> "No se pudo pulsar el botón de búsqueda de WhatsApp."
            !lastPackage.isNullOrBlank() && lastPackage != WHATSAPP_PACKAGE ->
                "No se encontró la pantalla de WhatsApp (ventana activa: $lastPackage)."
            else -> "No se encontró el botón de búsqueda en WhatsApp."
        }
    }

    /** Encuentra el campo de búsqueda y escribe el nombre del grupo con ACTION_SET_TEXT. */
    private suspend fun setSearchTextInternal(query: String, timeoutMs: Long): String? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var sawField = false
        var focused = false
        while (true) {
            val root = rootInActiveWindow
            if (root != null && root.packageName?.toString() == WHATSAPP_PACKAGE) {
                val field = findSearchFieldNode(root)
                if (field != null) {
                    sawField = true
                    if (!focused) {
                        runCatching {
                            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                        }
                        runCatching {
                            field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        }
                        focused = true
                    }
                    val args = Bundle().apply {
                        putCharSequence(
                            AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                            query
                        )
                    }
                    val written = runCatching {
                        field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    }.getOrDefault(false)
                    if (written) return null
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) break
            delay(POLL_INTERVAL_MS)
        }
        return if (sawField) {
            "No se pudo escribir «$query» en el campo de búsqueda de WhatsApp."
        } else {
            "No se encontró el campo de búsqueda de WhatsApp."
        }
    }

    /** Toca el primer resultado cuyo texto coincida exactamente con el grupo. */
    private suspend fun clickFirstGroupResultInternal(
        groupName: String,
        timeoutMs: Long
    ): String? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var sawMatch = false
        while (true) {
            val root = rootInActiveWindow
            if (root != null && root.packageName?.toString() == WHATSAPP_PACKAGE) {
                val match = findGroupResultNode(root, groupName)
                if (match != null) {
                    sawMatch = true
                    if (clickNodeOrAncestor(match)) return null
                }
            }
            if (SystemClock.uptimeMillis() >= deadline) break
            delay(POLL_INTERVAL_MS)
        }
        return if (sawMatch) {
            "No se pudo abrir el grupo «$groupName» en WhatsApp."
        } else {
            "No se encontró el grupo «$groupName» en los resultados de WhatsApp."
        }
    }

    companion object {
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val POLL_INTERVAL_MS = 150L
        private const val ERROR_ACCESSIBILITY_OFF =
            "El servicio de accesibilidad de AsistVoz no está activo."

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

        /** Ejecuta un doble toque sintético si el servicio está conectado. */
        fun performDoubleTapIfConnected(xPercent: Float, yPercent: Float): Boolean {
            val service = instance ?: return false
            return service.performDoubleTap(xPercent, yPercent)
        }

        /** Ejecuta una pulsación mantenida si el servicio está conectado. */
        fun performLongPressIfConnected(
            xPercent: Float,
            yPercent: Float,
            durationMs: Int
        ): Boolean {
            val service = instance ?: return false
            return service.performLongPress(xPercent, yPercent, durationMs)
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
         * Deslizamiento suave de abajo hacia arriba (80 % -> 25 % de la altura,
         * 250 ms) para descartar el reloj y dejar lista la pantalla de
         * PIN/patrón/huella tras encender el display.
         */
        fun performUnlockSwipeIfConnected(): Boolean {
            val service = instance ?: return false
            return runCatching {
                val metrics = service.resources.displayMetrics
                val width = metrics.widthPixels
                val height = metrics.heightPixels
                if (width <= 0 || height <= 0) return@runCatching false
                val centerX = width / 2f
                val startY = height * 0.80f
                val endY = height * 0.25f
                val path = Path().apply {
                    moveTo(centerX, startY)
                    lineTo(centerX, endY)
                }
                val stroke = GestureDescription.StrokeDescription(path, 0L, 250L)
                val gesture = GestureDescription.Builder()
                    .addStroke(stroke)
                    .build()
                service.dispatchGesture(gesture, null, null)
            }.getOrDefault(false)
        }

        /**
         * Desliza el dedo verticalmente desde el 25 % hasta el 75 % de la
         * altura de la pantalla, en el centro horizontal, durante ~300 ms.
         */
        fun performSwipeUpIfConnected(): Boolean {
            val service = instance ?: return false
            return runCatching {
                val metrics = service.resources.displayMetrics
                val centerX = metrics.widthPixels / 2f
                val startY = metrics.heightPixels * 0.25f
                val endY = metrics.heightPixels * 0.75f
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

        /** Abre la app WhatsApp desde el servicio de accesibilidad. */
        fun openWhatsAppForGroupSearch(): String? {
            val service = instance ?: return ERROR_ACCESSIBILITY_OFF
            return service.launchWhatsApp()
        }

        suspend fun findAndClickSearchButton(timeoutMs: Long = 2500L): String? {
            val service = instance ?: return ERROR_ACCESSIBILITY_OFF
            return service.findAndClickSearchButtonInternal(timeoutMs)
        }

        suspend fun setGroupSearchText(query: String, timeoutMs: Long = 2000L): String? {
            val service = instance ?: return ERROR_ACCESSIBILITY_OFF
            return service.setSearchTextInternal(query, timeoutMs)
        }

        suspend fun clickFirstGroupResult(
            groupName: String,
            timeoutMs: Long = 3000L
        ): String? {
            val service = instance ?: return ERROR_ACCESSIBILITY_OFF
            return service.clickFirstGroupResultInternal(groupName, timeoutMs)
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

// ------------------------------------------------------------ Búsqueda de nodos

private fun normalizeUiText(raw: CharSequence?): String =
    TextNormalizer.normalizePhrase(raw?.toString().orEmpty())

private fun shortViewId(node: AccessibilityNodeInfo): String =
    node.viewIdResourceName?.substringAfterLast('/')?.lowercase(Locale.ROOT).orEmpty()

private fun collectNodes(
    root: AccessibilityNodeInfo,
    limit: Int = 4000
): List<AccessibilityNodeInfo> {
    val result = ArrayList<AccessibilityNodeInfo>()
    val queue = ArrayDeque<AccessibilityNodeInfo>()
    queue.add(root)
    while (queue.isNotEmpty() && result.size < limit) {
        val node = queue.removeFirst()
        result.add(node)
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            queue.addLast(child)
        }
    }
    return result
}

private fun hasClickableAncestor(node: AccessibilityNodeInfo, maxDepth: Int): Boolean {
    var parent = runCatching { node.parent }.getOrNull()
    var depth = 0
    while (depth < maxDepth) {
        val current = parent ?: break
        if (current.isClickable) return true
        parent = runCatching { current.parent }.getOrNull()
        depth++
    }
    return false
}

private fun searchButtonScore(node: AccessibilityNodeInfo): Int {
    val className = node.className?.toString().orEmpty()
    if (node.isEditable || className.contains("EditText", ignoreCase = true)) return 0
    val desc = normalizeUiText(node.contentDescription)
    val text = normalizeUiText(node.text)
    val id = shortViewId(node)
    if (id.contains("search") &&
        (id.contains("edit") || id.contains("input") || id.contains("src") || id.contains("text"))
    ) {
        // Es el campo de texto de búsqueda, no el botón.
        return 0
    }
    var score = 0
    if (desc == "buscar" || desc == "search" || desc == "busqueda") {
        score = 110
    } else if (desc.contains("buscar") || desc.contains("search")) {
        score = 85
    } else if (text == "buscar" || text == "search") {
        score = 70
    }
    if (id.contains("search")) {
        score = maxOf(score, 90)
        if (id.contains("menuitem") || id.contains("button") || id.contains("action")) {
            score = maxOf(score, 100)
        }
    }
    if (score == 0) return 0
    if (node.isClickable || hasClickableAncestor(node, maxDepth = 4)) score += 10
    if (node.childCount > 5) score -= 20
    return score
}

private fun findSearchButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    var best: AccessibilityNodeInfo? = null
    var bestScore = 0
    for (node in collectNodes(root)) {
        if (!node.isVisibleToUser) continue
        val score = searchButtonScore(node)
        if (score > bestScore) {
            bestScore = score
            best = node
        }
    }
    return best
}

private fun findSearchFieldNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
    val editable = collectNodes(root).filter { node ->
        node.isVisibleToUser &&
            (node.isEditable ||
                node.className?.toString()?.contains("EditText", ignoreCase = true) == true)
    }
    if (editable.isEmpty()) return null
    return editable.firstOrNull { node ->
        val id = shortViewId(node)
        val desc = normalizeUiText(node.contentDescription)
        val hint = normalizeUiText(node.hintText)
        id.contains("search") ||
            desc.contains("buscar") || desc.contains("search") ||
            hint.contains("buscar") || hint.contains("search")
    } ?: editable.firstOrNull()
}

private fun findGroupResultNode(
    root: AccessibilityNodeInfo,
    groupName: String
): AccessibilityNodeInfo? {
    val targetRaw = groupName.trim()
    val targetNormalized = TextNormalizer.normalizePhrase(targetRaw)
    if (targetRaw.isEmpty()) return null
    for (node in collectNodes(root)) {
        if (!node.isVisibleToUser) continue
        if (node.isEditable) continue
        val className = node.className?.toString().orEmpty()
        if (className.contains("EditText", ignoreCase = true)) continue
        val id = shortViewId(node)
        if (id.contains("search") &&
            (id.contains("src") || id.contains("input") || id.contains("edit") || id.contains("field"))
        ) {
            continue
        }
        val text = node.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) continue
        val matches = if (targetNormalized.isEmpty()) {
            text.equals(targetRaw, ignoreCase = true)
        } else {
            TextNormalizer.normalizePhrase(text) == targetNormalized ||
                text.equals(targetRaw, ignoreCase = true)
        }
        if (matches) return node
    }
    return null
}

private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
    var current: AccessibilityNodeInfo? = node
    var depth = 0
    while (depth <= 6) {
        val candidate = current ?: break
        val clickable = candidate.isClickable ||
            (candidate.actionList?.any {
                it.id == AccessibilityNodeInfo.ACTION_CLICK
            } == true)
        if (clickable) {
            val clicked = runCatching {
                candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }.getOrDefault(false)
            if (clicked) return true
        }
        current = runCatching { candidate.parent }.getOrNull()
        depth++
    }
    return false
}
