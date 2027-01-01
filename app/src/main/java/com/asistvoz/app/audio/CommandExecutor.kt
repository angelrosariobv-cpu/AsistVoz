package com.asistvoz.app.audio

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.asistvoz.app.accessibility.AsistVozAccessibilityService
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.CountryCodeRepository
import com.asistvoz.app.data.MacroStep
import com.asistvoz.app.data.ScreenPoint
import com.asistvoz.app.data.TimerValue
import com.asistvoz.app.data.UrlHelper
import com.asistvoz.app.data.VoiceCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Ejecuta las acciones de los comandos. Devuelve un texto breve de resultado
 * para mostrarlo como feedback en la UI (también en caso de error).
 *
 * La reproducción de audio se prepara en el hilo principal con prepareAsync()
 * para que los callbacks de MediaPlayer funcionen correctamente.
 */
class CommandExecutor(context: Context) {

    private val appContext = context.applicationContext
    private val cameraManager: CameraManager? by lazy {
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    }
    private val audioManager: AudioManager? by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val macroScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Solo se accede desde el hilo principal (excepto la cancelación, segura entre hilos).
    private var currentPlayer: MediaPlayer? = null
    private val repeatLock = Any()
    private var repeatJob: Job? = null
    private var repeatGeneration = 0L

    // WakeLock dedicado de KEEP_SCREEN_ON (máx. 30 min por seguridad).
    private var keepScreenWakeLock: PowerManager.WakeLock? = null
    private var keepScreenTimeoutRunnable: Runnable? = null

    fun execute(command: VoiceCommand): String {
        if (command.hasRepeat) {
            return startRepeating(command)
        }
        if (command.action == ActionType.MACRO) {
            return executeMacro(command.value)
        }
        return executeSingleAction(command.action.name, command.value)
    }

    /**
     * Ejecuta una única acción por nombre de [ActionType]. Se usa tanto para
     * comandos normales como para cada [MacroStep]. Nunca permite anidar MACRO.
     */
    fun executeSingleAction(actionType: String, value: String): String {
        val type = ActionType.entries.firstOrNull { it.name == actionType }
            ?: return "Acción desconocida en la secuencia: $actionType."
        if (type == ActionType.MACRO) {
            val message = "No se puede ejecutar una secuencia dentro de otra secuencia."
            showToast(message)
            return message
        }
        return try {
            when (type) {
                ActionType.LINTERNA_ON -> setTorch(true)
                ActionType.LINTERNA_OFF -> setTorch(false)
                ActionType.LLAMAR_CONTACTO -> callNumber(value)
                ActionType.ABRIR_CHAT_WHATSAPP -> openWhatsAppChat(value)
                ActionType.MENSAJE_WHATSAPP -> openWhatsAppMessage(value)
                ActionType.BUSCAR_GRUPO_WHATSAPP -> searchWhatsAppGroup(value)
                ActionType.ABRIR_APP -> openApp(value)
                ActionType.ABRIR_URL -> openUrl(value)
                ActionType.REPRODUCIR_AUDIO -> playAudio(value)
                ActionType.BUSCAR_MUSICA -> searchMusic(value)
                ActionType.MODO_SILENCIO -> setRingerMode(AudioManager.RINGER_MODE_SILENT)
                ActionType.MODO_VIBRAR -> setRingerMode(AudioManager.RINGER_MODE_VIBRATE)
                ActionType.MODO_NORMAL -> setRingerMode(AudioManager.RINGER_MODE_NORMAL)
                ActionType.SUBIR_VOLUMEN -> adjustMusicVolume(raise = true)
                ActionType.BAJAR_VOLUMEN -> adjustMusicVolume(raise = false)
                ActionType.MUSICA_ANTERIOR -> sendMediaKey(
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                    "Canción anterior."
                )
                ActionType.MUSICA_PLAY_PAUSA -> sendMediaKey(
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    "Reproducir / pausar."
                )
                ActionType.MUSICA_SIGUIENTE -> sendMediaKey(
                    KeyEvent.KEYCODE_MEDIA_NEXT,
                    "Siguiente canción."
                )
                ActionType.TEMPORIZADOR -> startTimer(value)
                ActionType.ALARMA -> setAlarm(value)
                ActionType.ENCENDER_PANTALLA -> wakeScreen()
                ActionType.WAKE_AND_OPEN_LOCKSCREEN -> wakeAndOpenLockscreen()
                ActionType.KEEP_SCREEN_ON -> keepScreenOn()
                ActionType.ALLOW_SCREEN_OFF -> allowScreenOff()
                ActionType.BLOQUEAR_PANTALLA -> lockScreen()
                ActionType.MENU_APAGADO -> openPowerMenu()
                ActionType.CAPTURA_PANTALLA -> captureScreen()
                ActionType.DESLIZAR_ABAJO -> swipeDown()
                ActionType.DESLIZAR_ARRIBA -> swipeUp()
                ActionType.CLICK_PANTALLA -> tapScreen(value)
                ActionType.DOBLE_CLICK_PANTALLA -> doubleTapScreen(value)
                ActionType.CLICK_MANTENIDO -> longPressScreen(value)
                ActionType.MACRO -> "No se puede ejecutar una secuencia dentro de otra secuencia."
            }
        } catch (e: SecurityException) {
            val message = "Permiso denegado: ${e.message ?: type.name.lowercase()}."
            showToast(message)
            message
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() }
                ?: "No se pudo ejecutar ${type.name.lowercase()}."
            showToast(message)
            message
        }
    }

    /**
     * Lanza una corrutina en Dispatchers.Main que recorre los pasos en orden,
     * ejecuta cada acción con [executeSingleAction] y espera su pausa antes
     * del siguiente paso.
     */
    private fun executeMacro(rawValue: String): String {
        val steps = MacroStep.parseList(rawValue)
        if (steps.isEmpty()) {
            val message = "La macro no tiene pasos configurados."
            showToast(message)
            return message
        }
        macroScope.launch {
            try {
                val summary = runMacroSequence(steps)
                VoiceStateStore.setActionFeedback(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "La secuencia se detuvo por un error."
                showToast(message)
                VoiceStateStore.setActionFeedback(message)
            }
        }
        return "Ejecutando secuencia de ${steps.size} pasos…"
    }

    private suspend fun runMacroSequence(steps: List<MacroStep>): String {
        for ((index, step) in steps.withIndex()) {
            val result = executeMacroStep(step)
            VoiceStateStore.setActionFeedback(
                "Secuencia ${index + 1}/${steps.size}: $result"
            )
            if (index < steps.lastIndex) {
                delay(step.delayMs.coerceAtLeast(0L))
            }
        }
        return "Secuencia completada (${steps.size} pasos)."
    }

    private suspend fun executeMacroStep(step: MacroStep): String {
        return if (step.actionType == ActionType.BUSCAR_GRUPO_WHATSAPP.name) {
            executeWhatsAppGroupSearchAndWait(step.value)
        } else {
            executeSingleAction(step.actionType, step.value)
        }
    }

    // ------------------------------------------------------------ Bucle / repetición

    /**
     * Ejecuta la acción cada [VoiceCommand.repeatIntervalSeconds] segundos
     * hasta completar [VoiceCommand.repeatDurationSeconds] segundos. Se puede
     * cancelar al instante con [stopRepeating] (banner, burbuja flotante).
     */
    private fun startRepeating(command: VoiceCommand): String {
        val durationSeconds = command.repeatDurationSeconds.coerceAtLeast(1)
        val intervalSeconds = command.repeatIntervalSeconds.coerceAtLeast(1)
        val durationMs = durationSeconds * 1000L
        val intervalMs = intervalSeconds * 1000L

        val generation: Long
        synchronized(repeatLock) {
            repeatGeneration += 1
            generation = repeatGeneration
            val oldJob = repeatJob
            repeatJob = null
            oldJob?.cancel()
        }
        VoiceStateStore.setRepeating(true)

        val job = macroScope.launch {
            var count = 0
            try {
                val start = SystemClock.elapsedRealtime()
                while (isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - start
                    if (count > 0 && elapsed >= durationMs) break
                    val result = executeActionForLoop(command)
                    count++
                    VoiceStateStore.setActionFeedback("Bucle $count: $result")
                    val elapsedAfter = SystemClock.elapsedRealtime() - start
                    if (elapsedAfter >= durationMs) break
                    delay(minOf(intervalMs, durationMs - elapsedAfter))
                }
                if (isCurrentRepeat(generation)) {
                    VoiceStateStore.setActionFeedback(
                        "Bucle finalizado: $count repeticiones ($durationSeconds s)."
                    )
                }
            } catch (e: CancellationException) {
                if (isCurrentRepeat(generation)) {
                    VoiceStateStore.setActionFeedback("Bucle detenido.")
                }
                throw e
            } catch (e: Exception) {
                val message = e.message?.takeIf { it.isNotBlank() }
                    ?: "El bucle se detuvo por un error."
                if (isCurrentRepeat(generation)) {
                    showToast(message)
                    VoiceStateStore.setActionFeedback(message)
                }
            } finally {
                synchronized(repeatLock) {
                    if (repeatGeneration == generation) {
                        repeatJob = null
                        VoiceStateStore.setRepeating(false)
                    }
                }
            }
        }
        synchronized(repeatLock) {
            if (repeatGeneration == generation) {
                repeatJob = job
            } else {
                job.cancel()
            }
        }
        return "Bucle iniciado: cada $intervalSeconds s durante $durationSeconds s."
    }

    private fun isCurrentRepeat(generation: Long): Boolean = synchronized(repeatLock) {
        repeatGeneration == generation
    }

    private suspend fun executeActionForLoop(command: VoiceCommand): String {
        return when (command.action) {
            ActionType.MACRO -> {
                val steps = MacroStep.parseList(command.value)
                if (steps.isEmpty()) {
                    "La secuencia no tiene pasos configurados."
                } else {
                    runMacroSequence(steps)
                }
            }
            ActionType.BUSCAR_GRUPO_WHATSAPP -> executeWhatsAppGroupSearchAndWait(command.value)
            else -> executeSingleAction(command.action.name, command.value)
        }
    }

    /** Detiene el bucle activo al instante. Devuelve true si había uno corriendo. */
    fun stopRepeating(showFeedback: Boolean = true): Boolean {
        val job: Job?
        synchronized(repeatLock) {
            repeatGeneration += 1
            job = repeatJob
            repeatJob = null
        }
        val wasActive = job != null && job.isActive
        job?.cancel()
        VoiceStateStore.setRepeating(false)
        if (showFeedback) {
            if (wasActive) {
                showToast("Bucle detenido.")
                VoiceStateStore.setActionFeedback("Bucle detenido.")
            } else {
                VoiceStateStore.setActionFeedback("No hay ningún bucle activo.")
            }
        }
        return wasActive
    }

    // ------------------------------------------------------------ Linterna

    private fun setTorch(enabled: Boolean): String {
        val manager = cameraManager ?: return "Este dispositivo no tiene servicio de cámara."
        val cameraId = findFlashCameraId(manager) ?: return "Este dispositivo no tiene flash."
        return try {
            manager.setTorchMode(cameraId, enabled)
            if (enabled) "Linterna encendida" else "Linterna apagada"
        } catch (e: CameraAccessException) {
            "No se pudo ${if (enabled) "encender" else "apagar"} la linterna: la cámara está en uso."
        } catch (e: IllegalArgumentException) {
            "Este dispositivo no permite controlar el flash."
        } catch (e: SecurityException) {
            "El sistema no permitió usar el flash."
        }
    }

    private fun findFlashCameraId(manager: CameraManager): String? {
        return try {
            manager.cameraIdList.firstOrNull { id ->
                val characteristics = manager.getCameraCharacteristics(id)
                characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: CameraAccessException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------ Llamadas y WhatsApp

    private fun callNumber(rawValue: String): String {
        val phone = rawValue.trim().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (phone.isEmpty()) return "El comando de llamada no tiene un número válido."
        val uri = Uri.fromParts("tel", phone, null)

        val canCall = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        return if (canCall) {
            appContext.startActivity(
                Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Llamando a $phone…"
        } else {
            // Sin CALL_PHONE no se puede usar ACTION_CALL: abrimos el marcador para
            // que el usuario solo tenga que pulsar llamar.
            appContext.startActivity(
                Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Permiso de llamadas no concedido; se abrió el marcador con $phone."
        }
    }

    /**
     * Abre directamente el chat de WhatsApp con el número guardado.
     */
    private fun openWhatsAppChat(rawValue: String): String {
        val digits = normalizePhoneDigits(rawValue)
        if (digits.isEmpty()) {
            val message = "El comando de WhatsApp no tiene un número de teléfono válido."
            showToast(message)
            return message
        }
        return launchWhatsApp(
            phone = buildWhatsAppPhone(digits),
            message = null,
            successMessage = "Abriendo contacto de WhatsApp…"
        )
    }

    /**
     * Abre el chat de WhatsApp con un mensaje preescrito. El valor guardado
     * tiene el formato "numero|mensaje" (el mensaje es opcional).
     */
    private fun openWhatsAppMessage(rawValue: String): String {
        val raw = rawValue.trim()
        val numberPart = raw.substringBefore('|')
        val message = raw.substringAfter('|', "").trim()
        val digits = normalizePhoneDigits(numberPart)
        if (digits.isEmpty()) {
            val text = "El comando de mensaje de WhatsApp no tiene un número de teléfono válido."
            showToast(text)
            return text
        }
        return launchWhatsApp(
            phone = buildWhatsAppPhone(digits),
            message = message.takeIf { it.isNotEmpty() },
            successMessage = "Abriendo WhatsApp con mensaje…"
        )
    }

    private fun launchWhatsApp(
        phone: String,
        message: String?,
        successMessage: String
    ): String {
        val textParameter = message?.let { "&text=${Uri.encode(it)}" } ?: ""
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$phone$textParameter")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(WHATSAPP_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(intent)
            successMessage
        } catch (e: Exception) {
            val text = "No se pudo abrir WhatsApp. Comprueba que esté instalado."
            showToast(text)
            text
        }
    }

    /**
     * Antepone el código de país configurado por el usuario (Ajustes u
     * onboarding) cuando el número parece local. Si ya empieza por ese código
     * o supera los 10 dígitos (número internacional sin «+»), se conserva.
     */
    private fun buildWhatsAppPhone(rawDigits: String): String {
        val countryCode = CountryCodeRepository.get(appContext)
        return if (rawDigits.startsWith(countryCode) ||
            rawDigits.length > WHATSAPP_MAX_LOCAL_DIGITS
        ) {
            rawDigits
        } else {
            "$countryCode$rawDigits"
        }
    }

    private fun normalizePhoneDigits(raw: String): String =
        raw.filter { it.isDigit() }

    // ------------------------------------------------------------ Apps y multimedia

    private fun openApp(rawPackage: String): String {
        val packageName = rawPackage.trim()
        if (packageName.isEmpty()) return "El comando no tiene una app configurada."
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "No se encontró la app $packageName en este dispositivo."
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(launchIntent)
        return "Abriendo $packageName…"
    }

    /**
     * Abre una página web o enlace con el navegador/app predeterminada
     * (por ejemplo YouTube Music). Si falta el esquema se antepone https://.
     */
    private fun openUrl(rawValue: String): String {
        val raw = rawValue.trim()
        if (raw.isEmpty()) {
            val message = "El comando de enlace no tiene una URL configurada."
            showToast(message)
            return message
        }
        val normalized = UrlHelper.normalize(raw)
        return try {
            val uri = Uri.parse(normalized)
            if (uri.toString().isBlank()) {
                val message = "La URL del comando no es válida."
                showToast(message)
                return message
            }
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            "Abriendo enlace: $normalized…"
        } catch (e: Exception) {
            val message = "No se pudo abrir el enlace. Comprueba que la URL sea válida."
            showToast(message)
            message
        }
    }

    private fun playAudio(rawUri: String): String {
        val value = rawUri.trim()
        if (value.isEmpty()) return "El comando no tiene un archivo de audio configurado."
        val uri = Uri.parse(value)

        mainHandler.post {
            stopCurrentPlayer()
            val player = MediaPlayer()
            currentPlayer = player
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                player.setDataSource(appContext, uri)
                player.setOnPreparedListener { mp ->
                    if (currentPlayer === mp) {
                        mp.start()
                        VoiceStateStore.setFeedback("Reproduciendo audio.")
                    }
                }
                player.setOnCompletionListener { mp -> releasePlayer(mp) }
                player.setOnErrorListener { mp, _, _ ->
                    releasePlayer(mp)
                    VoiceStateStore.setFeedback("No se pudo reproducir el audio seleccionado.")
                    true
                }
                player.prepareAsync()
            } catch (e: Exception) {
                releasePlayer(player)
                VoiceStateStore.setFeedback(
                    "No se pudo reproducir el audio: " +
                        (e.message?.takeIf { it.isNotBlank() } ?: "archivo no disponible.")
                )
            }
        }
        return "Preparando audio…"
    }

    /**
     * Pide al reproductor del sistema reproducir una búsqueda por voz. Si
     * ninguna app responde a MEDIA_PLAY_FROM_SEARCH, abre YouTube Music en
     * el navegador con la búsqueda indicada.
     */
    private fun searchMusic(rawQuery: String): String {
        val query = rawQuery.trim()
        if (query.isEmpty()) {
            val message = "La búsqueda de música necesita una canción, playlist o enlace."
            showToast(message)
            return message
        }
        if (UrlHelper.looksLikeUrl(query)) {
            // Enlace directo (por ejemplo https://music.youtube.com/...): se abre tal cual.
            return openUrl(query)
        }
        val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(playIntent)
            "Buscando música: $query…"
        } catch (e: Exception) {
            val fallback = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://music.youtube.com/search?q=${Uri.encode(query)}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                appContext.startActivity(fallback)
                "Buscando en YouTube Music: $query…"
            } catch (fallbackError: Exception) {
                val message = "No se encontró una app de música para buscar «$query»."
                showToast(message)
                message
            }
        }
    }

    /** Debe llamarse en el hilo principal. */
    private fun stopCurrentPlayer() {
        currentPlayer?.let { player ->
            currentPlayer = null
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }

    /** Debe llamarse en el hilo principal. */
    private fun releasePlayer(player: MediaPlayer) {
        if (currentPlayer === player) currentPlayer = null
        runCatching { player.release() }
    }

    // ------------------------------------------------------------ Sonido y música

    private fun setRingerMode(mode: Int): String {
        if (mode == AudioManager.RINGER_MODE_SILENT) {
            val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager
            if (notificationManager == null ||
                !notificationManager.isNotificationPolicyAccessGranted
            ) {
                promptNotificationPolicyAccess()
                return "Concede acceso a «No molestar» para activar el modo silencio."
            }
        }

        val manager = audioManager ?: return "Este dispositivo no tiene servicio de audio."
        val label = when (mode) {
            AudioManager.RINGER_MODE_SILENT -> "modo silencio"
            AudioManager.RINGER_MODE_VIBRATE -> "modo vibración"
            else -> "modo normal"
        }
        return try {
            manager.ringerMode = mode
            "Activado: $label."
        } catch (e: SecurityException) {
            promptNotificationPolicyAccess()
            "Se necesita acceso a «No molestar» para cambiar el modo de sonido."
        }
    }

    private fun promptNotificationPolicyAccess() {
        showToast("Concede acceso a «No molestar» a AsistVoz.")
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
            .onFailure { showToast("No se pudieron abrir los ajustes de «No molestar».") }
    }

    private fun adjustMusicVolume(raise: Boolean): String {
        val manager = audioManager ?: return "Este dispositivo no tiene servicio de audio."
        return try {
            manager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
            )
            if (raise) "Subiendo volumen…" else "Bajando volumen…"
        } catch (e: SecurityException) {
            "No se pudo cambiar el volumen."
        }
    }

    private fun sendMediaKey(keyCode: Int, successMessage: String): String {
        val manager = audioManager ?: return "Este dispositivo no tiene servicio de audio."
        val now = SystemClock.uptimeMillis()
        val downEvent = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val upEvent = KeyEvent(now, now + 1, KeyEvent.ACTION_UP, keyCode, 0)
        return try {
            manager.dispatchMediaKeyEvent(downEvent)
            manager.dispatchMediaKeyEvent(upEvent)
            successMessage
        } catch (e: Exception) {
            "No se pudo controlar la reproducción de música."
        }
    }

    // ------------------------------------------------------------ Temporizador y alarma

    private fun startTimer(rawValue: String): String {
        val seconds = TimerValue.parseSeconds(rawValue)
        if (seconds == null || seconds <= 0) {
            val message = "Temporizador inválido. Usa minutos (5 = 5 min) o unidad (5m, 30s)."
            showToast(message)
            return message
        }
        val label = TimerValue.formatLabel(seconds)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, "Temporizador $label")
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(intent)
            "Temporizador iniciado: $label."
        } catch (e: Exception) {
            val message = "No se encontró la app de reloj para poner el temporizador."
            showToast(message)
            message
        }
    }

    private fun setAlarm(rawValue: String): String {
        val match = ALARM_TIME_REGEX.matchEntire(rawValue.trim())
        if (match == null) {
            val message = "La alarma necesita la hora en formato HH:mm (ej. 07:00)."
            showToast(message)
            return message
        }
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        val label = String.format(Locale.US, "%02d:%02d", hour, minute)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(intent)
            "Alarma programada para las $label."
        } catch (e: Exception) {
            val message = "No se encontró la app de reloj para programar la alarma."
            showToast(message)
            message
        }
    }

    // ------------------------------------------------------------ Accesibilidad

    /**
     * Despierta la pantalla con un wake lock temporal de 3 s que se libera
     * automáticamente con acquire(3000L).
     */
    private fun wakeScreen(): String {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "Este dispositivo no tiene servicio de energía."
        return try {
            @Suppress("DEPRECATION")
            val wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "AsistVoz::WakeScreen"
            )
            wakeLock.acquire(3000L)
            "Encendiendo pantalla…"
        } catch (e: SecurityException) {
            val message = "No se pudo encender la pantalla: falta el permiso WAKE_LOCK."
            showToast(message)
            message
        } catch (e: Exception) {
            val message = "No se pudo encender la pantalla: " +
                (e.message?.takeIf { it.isNotBlank() } ?: "error desconocido.")
            showToast(message)
            message
        }
    }

    /**
     * Enciende el display con un wake lock temporal de 3 s. Si hay bloqueo de
     * pantalla activo, espera ~450 ms (si la pantalla estaba apagada) y lanza
     * un deslizamiento vertical de abajo hacia arriba mediante accesibilidad
     * para mostrar la pantalla de PIN/patrón/huella. Nunca introduce ni
     * almacena la contraseña del usuario.
     */
    private fun wakeAndOpenLockscreen(): String {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "Este dispositivo no tiene servicio de energía."
        val keyguardManager = appContext.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenOn = powerManager.isInteractive
        val locked = keyguardManager?.isKeyguardLocked == true ||
            keyguardManager?.isDeviceLocked == true

        return try {
            @Suppress("DEPRECATION")
            val wakeLock = powerManager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "AsistVoz:WakeLock"
            )
            wakeLock.acquire(3000L)

            if (!locked) {
                return if (screenOn) "La pantalla ya está encendida." else "Encendiendo pantalla…"
            }
            if (!AsistVozAccessibilityService.isConnected()) {
                val message = "Pantalla encendida. Activa el servicio de accesibilidad de " +
                    "AsistVoz para deslizar el desbloqueo."
                showToast(message)
                return message
            }
            if (screenOn) {
                // Pantalla ya encendida pero bloqueada: deslizar directamente.
                if (AsistVozAccessibilityService.performUnlockSwipeIfConnected()) {
                    "Mostrando pantalla de desbloqueo…"
                } else {
                    val message = "No se pudo deslizar la pantalla de desbloqueo. " +
                        "Revisa Accesibilidad."
                    showToast(message)
                    message
                }
            } else {
                // Dar tiempo a que el display encienda antes de deslizar.
                mainHandler.postDelayed({
                    if (AsistVozAccessibilityService.isConnected()) {
                        AsistVozAccessibilityService.performUnlockSwipeIfConnected()
                    }
                }, WAKE_UNLOCK_SWIPE_DELAY_MS)
                "Despertando pantalla y mostrando desbloqueo…"
            }
        } catch (e: SecurityException) {
            val message = "No se pudo encender la pantalla: falta el permiso WAKE_LOCK."
            showToast(message)
            message
        } catch (e: Exception) {
            val message = "No se pudo encender la pantalla: " +
                (e.message?.takeIf { it.isNotBlank() } ?: "error desconocido.")
            showToast(message)
            message
        }
    }

    /**
     * Mantiene la pantalla encendida con un WakeLock dedicado. Si ya estaba
     * adquirido no lo duplica. Tiene un límite de seguridad de 30 minutos.
     */
    private fun keepScreenOn(): String {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return "Este dispositivo no tiene servicio de energía."
        if (keepScreenWakeLock?.isHeld == true) {
            return "La pantalla ya está fijada encendida."
        }
        return try {
            val flags = if (powerManager.isInteractive) {
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE
            } else {
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE
            }
            @Suppress("DEPRECATION")
            val wakeLock = powerManager.newWakeLock(flags, "AsistVoz:KeepScreenOn")
            wakeLock.setReferenceCounted(false)
            wakeLock.acquire(KEEP_SCREEN_ON_TIMEOUT_MS)
            keepScreenWakeLock = wakeLock

            keepScreenTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            val timeoutRunnable = Runnable {
                if (keepScreenWakeLock === wakeLock) {
                    keepScreenWakeLock = null
                    keepScreenTimeoutRunnable = null
                    updateScreenKeptOnState(false)
                }
            }
            keepScreenTimeoutRunnable = timeoutRunnable
            mainHandler.postDelayed(timeoutRunnable, KEEP_SCREEN_ON_TIMEOUT_MS)
            updateScreenKeptOnState(true)
            "Pantalla fija: se mantendrá encendida (máx. 30 min)."
        } catch (e: SecurityException) {
            val message = "No se pudo fijar la pantalla: falta el permiso WAKE_LOCK."
            showToast(message)
            message
        } catch (e: Exception) {
            val message = "No se pudo fijar la pantalla: " +
                (e.message?.takeIf { it.isNotBlank() } ?: "error desconocido.")
            showToast(message)
            message
        }
    }

    /** Libera el WakeLock de pantalla fija y restaura la suspensión normal. */
    private fun allowScreenOff(): String {
        releaseKeepScreenOn()
        return "Pantalla normal: el teléfono volverá a suspenderse según su configuración."
    }

    /**
     * Libera el WakeLock de KEEP_SCREEN_ON si sigue retenido. Se invoca al
     * ejecutar ALLOW_SCREEN_OFF y al detener/destruir el servicio de escucha.
     */
    fun releaseKeepScreenOn() {
        keepScreenTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        keepScreenTimeoutRunnable = null
        val lock = keepScreenWakeLock
        keepScreenWakeLock = null
        if (lock?.isHeld == true) {
            runCatching { lock.release() }
        }
        updateScreenKeptOnState(false)
    }

    private fun updateScreenKeptOnState(active: Boolean) {
        VoiceStateStore.setScreenKeptOn(active)
        VoiceListenerService.refreshNotificationIfRunning(appContext)
    }

    private fun lockScreen(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            val message = "Bloquear pantalla requiere Android 9 o superior."
            showToast(message)
            return message
        }
        return performAccessibilityGlobalAction(
            action = AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN,
            purpose = "bloquear la pantalla",
            successMessage = "Bloqueando pantalla…"
        )
    }

    private fun openPowerMenu(): String = performAccessibilityGlobalAction(
        action = AccessibilityService.GLOBAL_ACTION_POWER_DIALOG,
        purpose = "abrir el menú de apagado",
        successMessage = "Abriendo menú de apagado…"
    )

    private fun captureScreen(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            val message = "La captura de pantalla requiere Android 9 o superior."
            showToast(message)
            return message
        }
        return performAccessibilityGlobalAction(
            action = AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT,
            purpose = "tomar una captura de pantalla",
            successMessage = "Captura de pantalla solicitada…"
        )
    }

    private fun swipeDown(): String {
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("deslizar la pantalla hacia abajo")
            return "Activa el servicio de accesibilidad de AsistVoz para deslizar la pantalla."
        }
        val dispatched = AsistVozAccessibilityService.performSwipeDownIfConnected()
        if (!dispatched) {
            val message = "No se pudo deslizar la pantalla. Revisa el servicio de accesibilidad de AsistVoz."
            showToast(message)
            return message
        }
        return "Deslizando pantalla hacia abajo…"
    }

    private fun swipeUp(): String {
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("deslizar la pantalla hacia arriba")
            return "Activa el servicio de accesibilidad de AsistVoz para deslizar la pantalla."
        }
        val dispatched = AsistVozAccessibilityService.performSwipeUpIfConnected()
        if (!dispatched) {
            val message = "No se pudo deslizar la pantalla hacia arriba. Revisa el servicio de accesibilidad de AsistVoz."
            showToast(message)
            return message
        }
        return "Deslizando pantalla hacia arriba…"
    }

    /**
     * Toca un punto exacto de la pantalla en coordenadas relativas x%,y%
     * (0.0–1.0) mediante un gesto de accesibilidad de 50 ms.
     */
    private fun tapScreen(rawValue: String): String {
        val point = ScreenPoint.parse(rawValue)
        if (point == null) {
            val message = "El comando de clic no tiene coordenadas válidas (formato 0.50,0.85)."
            showToast(message)
            return message
        }
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("hacer clic en pantalla")
            return "Activa el servicio de accesibilidad de AsistVoz para hacer clic en pantalla."
        }
        val dispatched = AsistVozAccessibilityService.performTapIfConnected(
            point.xPercent,
            point.yPercent
        )
        if (!dispatched) {
            val message =
                "No se pudo hacer clic en pantalla. Revisa el servicio de accesibilidad de AsistVoz."
            showToast(message)
            return message
        }
        val xLabel = (point.xPercent * 100f).roundToInt()
        val yLabel = (point.yPercent * 100f).roundToInt()
        return "Clic en pantalla ($xLabel %, $yLabel %)…"
    }

    private fun doubleTapScreen(rawValue: String): String {
        val point = ScreenPoint.parse(rawValue)
        if (point == null) {
            val message =
                "El comando de doble clic no tiene coordenadas válidas (formato 0.50,0.85)."
            showToast(message)
            return message
        }
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("hacer doble clic en pantalla")
            return "Activa el servicio de accesibilidad de AsistVoz para hacer doble clic en pantalla."
        }
        val dispatched = AsistVozAccessibilityService.performDoubleTapIfConnected(
            point.xPercent,
            point.yPercent
        )
        if (!dispatched) {
            val message =
                "No se pudo hacer doble clic en pantalla. Revisa el servicio de accesibilidad de AsistVoz."
            showToast(message)
            return message
        }
        val xLabel = (point.xPercent * 100f).roundToInt()
        val yLabel = (point.yPercent * 100f).roundToInt()
        return "Doble clic en pantalla ($xLabel %, $yLabel %)…"
    }

    private fun longPressScreen(rawValue: String): String {
        val point = ScreenPoint.parse(rawValue)
        if (point == null) {
            val message =
                "El comando de click mantenido no tiene coordenadas válidas (formato 0.50,0.85)."
            showToast(message)
            return message
        }
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("mantener pulsada la pantalla")
            return "Activa el servicio de accesibilidad de AsistVoz para mantener pulsada la pantalla."
        }
        val holdMs = ScreenPoint.parseHoldDurationMs(rawValue)
        val dispatched = AsistVozAccessibilityService.performLongPressIfConnected(
            point.xPercent,
            point.yPercent,
            holdMs
        )
        if (!dispatched) {
            val message =
                "No se pudo mantener pulsada la pantalla. Revisa el servicio de accesibilidad de AsistVoz."
            showToast(message)
            return message
        }
        val xLabel = (point.xPercent * 100f).roundToInt()
        val yLabel = (point.yPercent * 100f).roundToInt()
        return "Click mantenido en pantalla ($xLabel %, $yLabel %, $holdMs ms)…"
    }

    /**
     * Busca un grupo en WhatsApp por su nombre exacto usando accesibilidad:
     * abre WhatsApp, espera ~1 s, pulsa el botón de búsqueda, escribe el
     * nombre con ACTION_SET_TEXT, espera ~700 ms y toca el primer resultado
     * cuyo texto coincida. Se ejecuta en segundo plano para no bloquear Vosk.
     */
    private fun searchWhatsAppGroup(rawValue: String): String {
        val groupName = rawValue.trim()
        if (groupName.isEmpty()) {
            val message =
                "El comando de grupo de WhatsApp no tiene un nombre de grupo configurado."
            showToast(message)
            return message
        }
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("buscar un grupo en WhatsApp")
            return "Activa el servicio de accesibilidad de AsistVoz para buscar grupos en WhatsApp."
        }
        val openError = AsistVozAccessibilityService.openWhatsAppForGroupSearch()
        if (openError != null) {
            showToast(openError)
            return openError
        }
        macroScope.launch {
            val result = runWhatsAppGroupSearchFlow(groupName)
            VoiceStateStore.setActionFeedback(result)
        }
        return "Buscando grupo «$groupName» en WhatsApp…"
    }

    /** Variante suspensible para MACRO: espera el resultado antes del siguiente paso. */
    private suspend fun executeWhatsAppGroupSearchAndWait(rawValue: String): String {
        val groupName = rawValue.trim()
        if (groupName.isEmpty()) {
            val message =
                "El comando de grupo de WhatsApp no tiene un nombre de grupo configurado."
            showToast(message)
            return message
        }
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility("buscar un grupo en WhatsApp")
            return "Activa el servicio de accesibilidad de AsistVoz para buscar grupos en WhatsApp."
        }
        val openError = AsistVozAccessibilityService.openWhatsAppForGroupSearch()
        if (openError != null) {
            showToast(openError)
            return openError
        }
        return runWhatsAppGroupSearchFlow(groupName)
    }

    private suspend fun runWhatsAppGroupSearchFlow(groupName: String): String {
        return try {
            delay(WHATSAPP_OPEN_DELAY_MS)
            AsistVozAccessibilityService.findAndClickSearchButton()
                ?.let { return reportGroupSearchError(it) }
            AsistVozAccessibilityService.setGroupSearchText(groupName)
                ?.let { return reportGroupSearchError(it) }
            delay(WHATSAPP_RESULTS_DELAY_MS)
            AsistVozAccessibilityService.clickFirstGroupResult(groupName)
                ?.let { return reportGroupSearchError(it) }
            "Grupo abierto en WhatsApp: $groupName."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = e.message?.takeIf { it.isNotBlank() } ?: "error desconocido"
            reportGroupSearchError("No se pudo buscar el grupo en WhatsApp: $detail.")
        }
    }

    private fun reportGroupSearchError(message: String): String {
        showToast(message)
        return message
    }

    private fun performAccessibilityGlobalAction(
        action: Int,
        purpose: String,
        successMessage: String
    ): String {
        if (!AsistVozAccessibilityService.isConnected()) {
            promptEnableAccessibility(purpose)
            return "Activa el servicio de accesibilidad de AsistVoz para $purpose."
        }
        val performed = AsistVozAccessibilityService.performGlobalActionIfConnected(action)
        if (!performed) {
            promptEnableAccessibility(purpose)
            return "No se pudo $purpose. Revisa el servicio de accesibilidad de AsistVoz."
        }
        return successMessage
    }

    private fun promptEnableAccessibility(purpose: String) {
        showToast("Activa el servicio de accesibilidad de AsistVoz para $purpose.")
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { appContext.startActivity(intent) }
            .onFailure { showToast("No se pudieron abrir los ajustes de accesibilidad.") }
    }

    // ------------------------------------------------------------ Utilidades

    private fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }

    /** Libera el reproductor, macros/bucles y el WakeLock de pantalla fija. */
    fun release() {
        stopRepeating(showFeedback = false)
        releaseKeepScreenOn()
        macroScope.cancel()
        mainHandler.post { stopCurrentPlayer() }
    }

    companion object {
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_MAX_LOCAL_DIGITS = 10
        private const val WHATSAPP_OPEN_DELAY_MS = 1000L
        private const val WHATSAPP_RESULTS_DELAY_MS = 700L
        private const val WAKE_UNLOCK_SWIPE_DELAY_MS = 450L
        private const val KEEP_SCREEN_ON_TIMEOUT_MS = 30L * 60L * 1000L
        private val ALARM_TIME_REGEX = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")
    }
}
