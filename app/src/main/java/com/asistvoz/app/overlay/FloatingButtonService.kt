package com.asistvoz.app.overlay

import android.animation.ValueAnimator
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import com.asistvoz.app.audio.CommandDispatcher
import com.asistvoz.app.audio.VoiceListenerService
import com.asistvoz.app.audio.VoiceStateStore
import com.asistvoz.app.ui.theme.ThemeColorRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Burbuja flotante circular negra/verde neón (52 dp) sobre otras apps:
 * - Arrastrable y se imanta al borde izquierdo o derecho.
 * - Al tocarla sin bucle activo envía ACTION_PUSH_TO_TALK: VoiceListenerService
 *   silencia temporalmente STREAM_MUSIC, limpia el búfer de Vosk y escucha en
 *   modo prioridad hasta 5 s; al terminar restaura el volumen y vibra.
 * - Mientras suena el modo prioridad muestra un borde verde pulsante.
 * - Si hay un bucle activo (VoiceState.isRepeating), tocarla lo detiene al
 *   instante (parada de emergencia).
 */
class FloatingButtonService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: BubbleView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var bubbleSizePx = 0
    private var touchSlop = 0
    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var downTimeMs = 0L

    private val prefs by lazy {
        applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ThemeColorRepository.initialize(applicationContext)
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm == null) {
            stopSelf()
            return
        }
        windowManager = wm
        bubbleSizePx = dp(52)
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        if (!showBubble(wm)) {
            stopSelf()
            return
        }
        scope.launch {
            VoiceStateStore.state.collect { state ->
                bubbleView?.setListening(state.pushToTalkActive)
                bubbleView?.setLoopActive(state.isRepeating)
            }
        }
        scope.launch {
            ThemeColorRepository.accent.collect { color ->
                bubbleView?.setAccentColor(color.toArgb())
            }
        }
    }

    private fun showBubble(wm: WindowManager): Boolean {
        val metrics = resources.displayMetrics
        val view = BubbleView(this).apply {
            contentDescription = "AsistVoz: escuchar ahora o detener bucle"
        }
        val savedSide = prefs.getString(KEY_SIDE, "right") ?: "right"
        val defaultY = (metrics.heightPixels * 0.62f).roundToInt()
        val savedY = prefs.getInt(KEY_Y, defaultY)
        val params = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (savedSide == "left") {
                0
            } else {
                (metrics.widthPixels - bubbleSizePx).coerceAtLeast(0)
            }
            y = savedY.coerceIn(0, (metrics.heightPixels - bubbleSizePx).coerceAtLeast(0))
        }

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    downTimeMs = SystemClock.uptimeMillis()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                        dragging = true
                    }
                    if (dragging) {
                        val currentMetrics = resources.displayMetrics
                        val maxX = (currentMetrics.widthPixels - bubbleSizePx).coerceAtLeast(0)
                        val maxY = (currentMetrics.heightPixels - bubbleSizePx).coerceAtLeast(0)
                        params.x = (startX + dx).roundToInt().coerceIn(0, maxX)
                        params.y = (startY + dy).roundToInt().coerceIn(0, maxY)
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val elapsed = SystemClock.uptimeMillis() - downTimeMs
                    if (!dragging && elapsed < 600L) {
                        handleBubbleTap()
                    } else {
                        snapToEdge()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) snapToEdge()
                    true
                }

                else -> false
            }
        }

        return try {
            wm.addView(view, params)
            bubbleView = view
            layoutParams = params
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun handleBubbleTap() {
        val state = VoiceStateStore.state.value
        if (state.isRepeating) {
            // Parada de emergencia del bucle/lazo activo.
            val stopped = CommandDispatcher.stopLoop(this)
            if (!stopped) VoiceStateStore.setRepeating(false)
            vibrateShort(40L)
            return
        }
        val intent = Intent(this, VoiceListenerService::class.java)
            .setAction(VoiceListenerService.ACTION_PUSH_TO_TALK)
        runCatching { ContextCompat.startForegroundService(this, intent) }
            .onFailure {
                runCatching { startService(intent) }
            }
        // La vibración de inicio/fin y el silencio temporal de STREAM_MUSIC se
        // gestionan dentro de VoiceListenerService al entrar/salir del modo
        // prioridad; aquí solo se lanza la acción.
    }

    private fun snapToEdge() {
        val wm = windowManager ?: return
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val maxX = (metrics.widthPixels - bubbleSizePx).coerceAtLeast(0)
        val maxY = (metrics.heightPixels - bubbleSizePx).coerceAtLeast(0)
        val centerX = params.x + bubbleSizePx / 2f
        val goLeft = centerX < metrics.widthPixels / 2f
        params.x = if (goLeft) 0 else maxX
        params.y = params.y.coerceIn(0, maxY)
        runCatching { wm.updateViewLayout(view, params) }
        prefs.edit()
            .putString(KEY_SIDE, if (goLeft) "left" else "right")
            .putInt(KEY_Y, params.y)
            .apply()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        snapToEdge()
    }

    private fun vibrateShort(durationMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        durationMs,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        bubbleView?.setListening(false)
        removeOverlay()
        layoutParams = null
        windowManager = null
        super.onDestroy()
    }

    private fun removeOverlay() {
        val view = bubbleView
        bubbleView = null
        if (view != null) {
            runCatching { windowManager?.removeView(view) }
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFS_NAME = "asistvoz_floating_bubble"
        private const val KEY_SIDE = "bubble_side"
        private const val KEY_Y = "bubble_y"

        /** Inicia la burbuja si el permiso de overlay está concedido. */
        fun start(context: Context) {
            val appContext = context.applicationContext
            if (!Settings.canDrawOverlays(appContext)) return
            val intent = Intent(appContext, FloatingButtonService::class.java)
            runCatching { appContext.startService(intent) }
        }

        /** Detiene la burbuja flotante si está activa. */
        fun stop(context: Context) {
            val appContext = context.applicationContext
            runCatching {
                appContext.stopService(Intent(appContext, FloatingButtonService::class.java))
            }
        }
    }
}

/**
 * Vista de la burbuja: círculo negro con anillo y halo verde neón. Pulso
 * exterior mientras el modo prioridad está activo; icono de stop si hay bucle.
 */
private class BubbleView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var accentColor = ThemeColorRepository.accent.value.toArgb()
    private var listening = false
    private var loopActive = false
    private var pulse = 0f
    private var animator: ValueAnimator? = null

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = withAlpha(accentColor, 46)
    }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        color = accentColor
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.BLACK
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        color = accentColor
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accentColor
    }
    private val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        color = accentColor
    }

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        haloPaint.color = withAlpha(color, 46)
        pulsePaint.color = color
        ringPaint.color = color
        iconPaint.color = color
        iconStroke.color = color
        invalidate()
    }

    fun setListening(active: Boolean) {
        if (listening == active) return
        listening = active
        if (active) startPulse() else stopPulse()
        invalidate()
    }

    fun setLoopActive(active: Boolean) {
        if (loopActive != active) {
            loopActive = active
            invalidate()
        }
    }

    private fun startPulse() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                pulse = (it.animatedValue as Float)
                invalidate()
            }
            start()
        }
    }

    private fun stopPulse() {
        animator?.cancel()
        animator = null
        pulse = 0f
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopPulse()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f
        val halfMin = minOf(w, h) / 2f
        val baseRadius = halfMin - dp(3f)

        canvas.drawCircle(cx, cy, baseRadius, haloPaint)
        if (listening) {
            val pulseRadius = (baseRadius + pulse * dp(2.5f)).coerceAtMost(halfMin - dp(0.5f))
            pulsePaint.alpha = (220 * (1f - pulse * 0.65f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, pulseRadius, pulsePaint)
        }
        canvas.drawCircle(cx, cy, baseRadius - dp(2f), fillPaint)
        canvas.drawCircle(cx, cy, baseRadius - dp(2f), ringPaint)

        if (loopActive) {
            val half = dp(5f)
            canvas.drawRoundRect(
                RectF(cx - half, cy - half, cx + half, cy + half),
                dp(1.5f),
                dp(1.5f),
                iconPaint
            )
        } else {
            val bodyHalfW = dp(3.6f)
            canvas.drawRoundRect(
                RectF(cx - bodyHalfW, cy - dp(8f), cx + bodyHalfW, cy + dp(2f)),
                bodyHalfW,
                bodyHalfW,
                iconPaint
            )
            val arcRect = RectF(cx - dp(7f), cy - dp(5f), cx + dp(7f), cy + dp(5f))
            canvas.drawArc(arcRect, 20f, 140f, false, iconStroke)
            canvas.drawLine(cx, cy + dp(5f), cx, cy + dp(8f), iconStroke)
            canvas.drawLine(cx - dp(3.5f), cy + dp(8f), cx + dp(3.5f), cy + dp(8f), iconStroke)
        }
    }

    private fun dp(value: Float): Float = value * density
}

private fun withAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
