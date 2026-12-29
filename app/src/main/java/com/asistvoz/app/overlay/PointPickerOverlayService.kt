package com.asistvoz.app.overlay

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.compose.ui.graphics.toArgb
import com.asistvoz.app.MainActivity
import com.asistvoz.app.data.ScreenPoint
import com.asistvoz.app.ui.theme.ThemeColorRepository

/**
 * Overlay transparente a pantalla completa (TYPE_APPLICATION_OVERLAY) para
 * elegir visualmente un punto de la pantalla:
 * - Muestra una mira/círculo verde neón (#00FF1A) que se puede tocar o
 *   arrastrar sobre cualquier app.
 * - Botones flotantes «Guardar punto» y «Cancelar».
 * - Al guardar publica "0.50,0.85" en [ScreenPointPickerState], cierra el
 *   overlay y devuelve AsistVoz al primer plano.
 *
 * Requiere el permiso SYSTEM_ALERT_WINDOW («Mostrar sobre otras aplicaciones»).
 */
class PointPickerOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: FrameLayout? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startPicker(intent)
            ACTION_STOP -> closeOverlay(returnToApp = false)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startPicker(intent: Intent) {
        ThemeColorRepository.initialize(applicationContext)
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Concede «Mostrar sobre otras aplicaciones» para elegir el punto.",
                Toast.LENGTH_LONG
            ).show()
            stopSelf()
            return
        }
        val initialX = intent.getFloatExtra(EXTRA_X, 0.5f).coerceIn(0f, 1f)
        val initialY = intent.getFloatExtra(EXTRA_Y, 0.5f).coerceIn(0f, 1f)
        val requestId = intent.getLongExtra(EXTRA_REQUEST_ID, 0L)
        showOverlay(initialX, initialY, requestId)
    }

    private fun showOverlay(initialX: Float, initialY: Float, requestId: Long) {
        removeOverlayView()
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm == null) {
            Toast.makeText(this, "No se pudo abrir la mira en pantalla.", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }
        windowManager = wm
        val accent = ThemeColorRepository.accent.value.toArgb()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }
        val reticle = ReticleView(this, accent).apply {
            setFraction(initialX, initialY)
        }
        root.addView(
            reticle,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val hint = TextView(this).apply {
            text = "Toca o arrastra la mira hasta el punto exacto y pulsa «Guardar punto»."
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#E60D110E"))
                setStroke(dp(1), applyAlpha(accent, 0x99))
            }
            isClickable = false
            isFocusable = false
        }
        root.addView(
            hint,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(40)
                leftMargin = dp(16)
                rightMargin = dp(16)
            }
        )

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val cancelButton = createButton(
            text = "Cancelar",
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.parseColor("#E60D110E"))
                setStroke(dp(1), accent)
            },
            textColor = accent
        ).apply {
            setOnClickListener { closeOverlay(returnToApp = true) }
        }
        val saveButton = createButton(
            text = "Guardar punto",
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(accent)
            },
            textColor = Color.BLACK
        ).apply {
            setOnClickListener {
                val value = ScreenPoint.format(reticle.fractionX, reticle.fractionY)
                ScreenPointPickerState.publish(requestId, value)
                closeOverlay(returnToApp = true)
            }
        }
        buttons.addView(cancelButton)
        buttons.addView(
            saveButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(12) }
        )
        root.addView(
            buttons,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(56)
            }
        )

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        try {
            wm.addView(root, params)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "No se pudo mostrar la mira: ${e.message ?: "permiso denegado"}",
                Toast.LENGTH_LONG
            ).show()
            stopSelf()
            return
        }
        overlayView = root
    }

    private fun createButton(
        text: String,
        background: GradientDrawable,
        textColor: Int
    ): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
        this.background = background
        stateListAnimator = null
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(22), dp(14), dp(22), dp(14))
        elevation = dp(6).toFloat()
    }

    private fun closeOverlay(returnToApp: Boolean) {
        removeOverlayView()
        stopSelf()
        if (returnToApp) bringAppToFront()
    }

    private fun removeOverlayView() {
        val view = overlayView
        overlayView = null
        if (view != null) {
            runCatching { windowManager?.removeView(view) }
        }
    }

    private fun bringAppToFront() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        runCatching { startActivity(intent) }
    }

    override fun onDestroy() {
        removeOverlayView()
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_START = "com.asistvoz.app.action.START_POINT_PICKER"
        const val ACTION_STOP = "com.asistvoz.app.action.STOP_POINT_PICKER"
        const val EXTRA_X = "x_percent"
        const val EXTRA_Y = "y_percent"
        const val EXTRA_REQUEST_ID = "request_id"
    }
}

/**
 * Vista a pantalla completa que dibuja la mira verde neón y actualiza sus
 * coordenadas relativas (0..1) al tocar o arrastrar.
 */
private class ReticleView(context: Context, accentColor: Int) : View(context) {

    var fractionX: Float = 0.5f
        private set
    var fractionY: Float = 0.5f
        private set

    private val density = resources.displayMetrics.density
    private val accent = accentColor

    private val fillOuterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = applyAlpha(accent, 34)
    }
    private val fillInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = applyAlpha(accent, 58)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
        color = accent
    }
    private val darkLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(5f)
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(150, 0, 0, 0)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        color = accent
    }
    private val darkRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(5f)
        color = Color.argb(120, 0, 0, 0)
    }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = applyAlpha(accent, 80)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = accent
    }

    fun setFraction(x: Float, y: Float) {
        fractionX = x.coerceIn(0f, 1f)
        fractionY = y.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val metrics = resources.displayMetrics
        if (width <= 0 || height <= 0 || metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
            return
        }
        // Las fracciones se guardan respecto a la pantalla real (las mismas
        // dimensiones que usa performTap), así el clic cae exactamente donde
        // está dibujada la mira aunque la ventana del overlay tenga insets.
        val location = IntArray(2)
        getLocationOnScreen(location)
        val cx = fractionX * metrics.widthPixels - location[0]
        val cy = fractionY * metrics.heightPixels - location[1]
        val outerRadius = dp(34f)
        val innerRadius = dp(16f)
        val lineHalf = dp(58f)

        canvas.drawCircle(cx, cy, outerRadius, fillOuterPaint)
        canvas.drawCircle(cx, cy, innerRadius, fillInnerPaint)

        canvas.drawLine(cx - lineHalf, cy, cx + lineHalf, cy, darkLinePaint)
        canvas.drawLine(cx, cy - lineHalf, cx, cy + lineHalf, darkLinePaint)
        canvas.drawLine(cx - lineHalf, cy, cx + lineHalf, cy, linePaint)
        canvas.drawLine(cx, cy - lineHalf, cx, cy + lineHalf, linePaint)

        canvas.drawCircle(cx, cy, outerRadius, darkRingPaint)
        canvas.drawCircle(cx, cy, outerRadius, ringPaint)
        canvas.drawCircle(cx, cy, innerRadius, ringPaint)
        canvas.drawCircle(cx, cy, dp(11f), dotHaloPaint)
        canvas.drawCircle(cx, cy, dp(4.5f), dotPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_UP -> {
                val metrics = resources.displayMetrics
                if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                    setFraction(
                        event.rawX / metrics.widthPixels,
                        event.rawY / metrics.heightPixels
                    )
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(event)
    }

    private fun dp(value: Float): Float = value * density
}

private fun applyAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
