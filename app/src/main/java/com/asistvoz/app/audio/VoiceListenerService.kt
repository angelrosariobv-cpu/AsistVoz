package com.asistvoz.app.audio

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.asistvoz.app.MainActivity
import com.asistvoz.app.R
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.CommandRepository
import com.asistvoz.app.data.SlangDictionaryRepository
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.buildExpandedLookup
import com.asistvoz.app.data.buildGrammarFromLookup
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.FileNotFoundException
import java.io.IOException
import java.util.EnumMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Servicio en primer plano que escucha comandos de voz con Vosk de forma
 * totalmente offline.
 *
 * - Usa foregroundServiceType="microphone" (obligatorio en Android 14).
 * - Mantiene una notificación persistente de baja prioridad con acción «Detener».
 * - Reconstruye la gramática restringida con las frases de todos los comandos
 *   guardados + "[unk]" y la recarga en caliente cuando cambian los comandos.
 * - Aplica un enfriamiento de 2 s por acción para no ejecutar dos veces seguidas
 *   el mismo comando.
 */
class VoiceListenerService : Service() {

    @Volatile
    private var executor: CommandExecutor? = null

    private val stopRequested = AtomicBoolean(false)
    private val reloadRequested = AtomicBoolean(false)
    private val resumeRequested = AtomicBoolean(false)

    /**
     * Cola de un solo hilo para ejecutar comandos fuera del hilo de audio.
     * Así el hilo de Vosk puede cerrar el Recognizer/AudioRecord cuando un
     * comando de llamada pide pausar el micrófono.
     */
    private val commandQueue: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "AsistVoz-Command").apply { isDaemon = true }
    }

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioThread: Thread? = null

    @Volatile
    private var sessionActive = false

    /** True cuando la escucha se pausó para ceder el micrófono a una llamada. */
    @Volatile
    private var pausedForCall = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        executor = CommandExecutor(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                resumeRequested.set(false)
                pausedForCall = false
                VoiceStateStore.markStopped()
                stopListening()
                return START_NOT_STICKY
            }

            ACTION_RELOAD_GRAMMAR -> {
                if (sessionActive) {
                    reloadRequested.set(true)
                } else if (!pausedForCall) {
                    stopSelf()
                }
                // Si está pausada, al reanudar se cargan los comandos y la jerga actuales.
                return START_NOT_STICKY
            }

            ACTION_PAUSE_FOR_CALL -> {
                pauseForCallInternal()
                return START_NOT_STICKY
            }
        }

        // ACTION_START, ACTION_RESUME o un Intent sin acción.
        pausedForCall = false

        if (sessionActive) {
            if (stopRequested.get()) {
                // Había una pausa en curso: reanudar cuando el hilo actual termine de liberar el micrófono.
                resumeRequested.set(true)
            } else {
                runCatching { startAsForeground() }
                    .onFailure { Log.w(TAG, "No se pudo refrescar la notificación", it) }
            }
            return START_NOT_STICKY
        }

        resumeRequested.set(false)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            VoiceStateStore.markError("Falta el permiso de micrófono. Actívalo para poder escuchar comandos.")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!ModelInstaller.isModelReady(this)) {
            VoiceStateStore.markError(
                "El modelo de voz todavía no está listo. Espera a que termine de cargarse."
            )
            stopSelf()
            return START_NOT_STICKY
        }

        VoiceStateStore.markLoading()
        try {
            startAsForeground()
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar el servicio en primer plano", e)
            VoiceStateStore.markError("No se pudo iniciar la escucha en segundo plano.")
            stopSelf()
            return START_NOT_STICKY
        }

        isRunning = true
        sessionActive = true
        stopRequested.set(false)
        reloadRequested.set(false)

        audioThread = Thread({ runRecognitionLoop() }, "AsistVoz-Vosk").apply {
            isDaemon = true
            start()
        }
        return START_NOT_STICKY
    }

    /**
     * Pausa la escucha para ceder el micrófono a una llamada: marca la sesión
     * como pausada, detiene la lectura de AudioRecord y deja que el hilo de
     * Vosk cierre Recognizer/Model y libere el micrófono. El servicio sigue en
     * primer plano con una notificación «Reanudar escucha».
     */
    private fun pauseForCallInternal() {
        if (!sessionActive) {
            microphoneReleasedForCall = true
            if (pausedForCall) {
                runCatching { startAsForeground() }
            }
            return
        }

        resumeRequested.set(false)
        pausedForCall = true
        stopRequested.set(true)
        audioRecord?.let { record -> runCatching { record.stop() } }
        VoiceStateStore.markPaused()
        runCatching { startAsForeground() }
            .onFailure { Log.w(TAG, "No se pudo mostrar la notificación de pausa", it) }
    }

    override fun onDestroy() {
        stopRequested.set(true)
        resumeRequested.set(false)
        pausedForCall = false
        isRunning = false
        sessionActive = false
        microphoneReleasedForCall = true
        audioRecord?.let { record -> runCatching { record.stop() } }
        audioThread?.interrupt()
        executor?.release()
        executor = null
        commandQueue.shutdownNow()

        val status = VoiceStateStore.state.value.status
        if (status == ListenerStatus.LOADING ||
            status == ListenerStatus.LISTENING ||
            status == ListenerStatus.PAUSED
        ) {
            VoiceStateStore.markStopped()
        }

        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun stopListening() {
        pausedForCall = false
        resumeRequested.set(false)
        stopRequested.set(true)
        audioRecord?.let { record -> runCatching { record.stop() } }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun startAsForeground() {
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), foregroundType)
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Acción directa «Detener» en la notificación (sin trampolín).
        val stopIntent = Intent(this, VoiceListenerService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Acción directa «Reanudar escucha» cuando está pausada por una llamada.
        val resumeIntent = Intent(this, VoiceListenerService::class.java).setAction(ACTION_RESUME)
        val resumePendingIntent = PendingIntent.getService(
            this,
            2,
            resumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic_notification)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (pausedForCall) {
            builder
                .setContentTitle(getString(R.string.notification_paused_title))
                .setContentText(getString(R.string.notification_paused_text))
                .addAction(
                    R.drawable.ic_mic_notification,
                    getString(R.string.notification_resume),
                    resumePendingIntent
                )
                .addAction(
                    R.drawable.ic_stop,
                    getString(R.string.notification_stop),
                    stopPendingIntent
                )
        } else {
            builder
                .setContentTitle(getString(R.string.notification_title))
                .setContentText(getString(R.string.notification_text))
                .addAction(R.drawable.ic_stop, getString(R.string.notification_stop), stopPendingIntent)
        }

        return builder.build()
    }

    /**
     * Hilo dedicado de reconocimiento: carga el modelo, abre el micrófono a
     * 16 kHz mono PCM 16 bits y alimenta a Vosk con la gramática restringida.
     */
    private fun runRecognitionLoop() {
        var model: Model? = null
        var recognizer: Recognizer? = null
        var audio: AudioRecord? = null
        var failed = false

        try {
            reloadRequested.set(false)
            var commands = CommandRepository.loadCommands(applicationContext)
            var lookup = buildExpandedLookup(
                commands,
                SlangDictionaryRepository.loadEntries(applicationContext)
            )

            val loadedModel = Model(ModelInstaller.modelDir(applicationContext).absolutePath)
            model = loadedModel

            var activeRecognizer = Recognizer(
                loadedModel,
                SAMPLE_RATE.toFloat(),
                buildGrammarFromLookup(lookup)
            )
            recognizer = activeRecognizer

            if (stopRequested.get()) return

            val minBufferSize = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBufferSize <= 0) {
                throw IllegalStateException(
                    "El micrófono de este dispositivo no admite 16 kHz mono."
                )
            }
            val bufferSizeBytes = maxOf(minBufferSize * 2, SAMPLE_RATE * 2)

            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
            audio = record
            audioRecord = record

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("No se pudo inicializar el micrófono.")
            }

            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("El micrófono no pudo iniciar la grabación.")
            }
            if (stopRequested.get()) return

            VoiceStateStore.markListening()

            val samples = ShortArray(2048)
            val lastExecutionByAction = EnumMap<ActionType, Long>(ActionType::class.java)

            while (!stopRequested.get()) {
                if (reloadRequested.getAndSet(false)) {
                    try {
                        val updatedCommands = CommandRepository.loadCommands(applicationContext)
                        val updatedSlang = SlangDictionaryRepository.loadEntries(applicationContext)
                        val updatedLookup = buildExpandedLookup(updatedCommands, updatedSlang)
                        val updatedRecognizer = Recognizer(
                            loadedModel,
                            SAMPLE_RATE.toFloat(),
                            buildGrammarFromLookup(updatedLookup)
                        )
                        val previous = activeRecognizer
                        activeRecognizer = updatedRecognizer
                        recognizer = updatedRecognizer
                        runCatching { previous.close() }
                        commands = updatedCommands
                        lookup = updatedLookup
                        VoiceStateStore.setActionFeedback(
                            "Gramática actualizada (${commands.size} comandos, " +
                                "${updatedSlang.size} entradas de jerga)."
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "No se pudo recargar la gramática", e)
                        VoiceStateStore.setActionFeedback(
                            "No se pudo actualizar la gramática; se mantiene la anterior."
                        )
                    }
                }

                val read = record.read(samples, 0, samples.size)
                if (read <= 0) {
                    if (stopRequested.get()) break
                    if (read == 0) continue
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }

                if (activeRecognizer.acceptWaveForm(samples, read)) {
                    val text = parseTextField(activeRecognizer.result, "text")
                    processFinalText(text, lookup, lastExecutionByAction)
                } else {
                    val partial = parseTextField(activeRecognizer.partialResult, "partial")
                    val display = displayText(partial)
                    if (display.isNotEmpty()) VoiceStateStore.setLastPhrase(display)
                }
            }
        } catch (e: InterruptedException) {
            Log.d(TAG, "Hilo de escucha interrumpido")
        } catch (t: Throwable) {
            if (!stopRequested.get()) {
                failed = true
                Log.e(TAG, "Fallo en el reconocimiento de voz", t)
                VoiceStateStore.markError(humanizeError(t))
            }
        } finally {
            audioRecord = null
            runCatching { audio?.stop() }
            runCatching { audio?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
            sessionActive = false
            // El micrófono y Vosk ya están liberados: avisar al ejecutor de comandos.
            microphoneReleasedForCall = true
            if (failed) {
                stopSelf()
            } else if (resumeRequested.getAndSet(false)) {
                // Se pidió reanudar mientras la sesión anterior aún se estaba cerrando.
                runCatching {
                    startService(
                        Intent(applicationContext, VoiceListenerService::class.java)
                            .setAction(ACTION_RESUME)
                    )
                }.onFailure { Log.w(TAG, "No se pudo reanudar la escucha", it) }
            }
        }
    }

    private fun processFinalText(
        rawText: String,
        lookup: Map<String, VoiceCommand>,
        lastExecutionByAction: EnumMap<ActionType, Long>
    ) {
        val normalized = TextNormalizer.normalizePhrase(rawText)
        if (normalized.isEmpty() || normalized == "unk") return

        val display = displayText(rawText)
        if (display.isNotEmpty()) VoiceStateStore.setLastPhrase(display)

        val command = lookup[normalized] ?: return

        val now = SystemClock.elapsedRealtime()
        val lastExecution = lastExecutionByAction[command.action]
        if (lastExecution != null && now - lastExecution < COOLDOWN_MS) {
            Log.d(TAG, "Comando ignorado por enfriamiento de ${COOLDOWN_MS} ms: ${command.action}")
            return
        }
        lastExecutionByAction[command.action] = now

        val commandExecutor = executor
        if (commandExecutor == null) {
            VoiceStateStore.setActionFeedback("El servicio se está deteniendo.")
            return
        }

        // Ejecutar fuera del hilo de audio: si el comando es una llamada, su
        // ejecutor pausa este servicio y espera a que el hilo de Vosk libere el
        // micrófono; si ejecutáramos aquí, el hilo de audio nunca podría cerrar.
        runCatching {
            commandQueue.execute {
                val feedback = runCatching { commandExecutor.execute(command) }
                    .getOrElse { "No se pudo ejecutar el comando." }
                VoiceStateStore.setActionFeedback(feedback)
            }
        }.onFailure { Log.w(TAG, "No se pudo encolar el comando", it) }
    }

    private fun parseTextField(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "") }.getOrDefault("").trim()

    private fun displayText(raw: String): String {
        val cleaned = raw.trim()
        return if (cleaned.isEmpty() || cleaned == "[unk]") "" else cleaned
    }

    private fun humanizeError(t: Throwable): String {
        val detail = t.message?.takeIf { it.isNotBlank() }
        return when (t) {
            is SecurityException -> "Sin permiso para usar el micrófono."
            is FileNotFoundException ->
                "No se encontró el modelo de voz. Vuelve a abrir la app para extraerlo de nuevo."
            is IOException ->
                "No se pudo cargar el modelo de voz${detail?.let { ": $it" } ?: "."}"
            is UnsatisfiedLinkError ->
                "Este dispositivo no es compatible con el motor de voz (arquitectura no soportada)."
            else -> detail?.let { "La escucha se detuvo: $it" }
                ?: "La escucha se detuvo por un error inesperado."
        }
    }

    companion object {
        private const val TAG = "VoiceListenerService"
        private const val CHANNEL_ID = "asistvoz_listening"
        private const val NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = 16000
        private const val COOLDOWN_MS = 2000L

        const val ACTION_START = "com.asistvoz.app.action.START_LISTENING"
        const val ACTION_STOP = "com.asistvoz.app.action.STOP_LISTENING"
        const val ACTION_RELOAD_GRAMMAR = "com.asistvoz.app.action.RELOAD_GRAMMAR"
        const val ACTION_PAUSE_FOR_CALL = "com.asistvoz.app.action.PAUSE_FOR_CALL"
        const val ACTION_RESUME = "com.asistvoz.app.action.RESUME_LISTENING"

        @Volatile
        private var isRunning = false

        /** False desde que se pide pausar hasta que AudioRecord/Vosk están cerrados. */
        @Volatile
        private var microphoneReleasedForCall = true

        /** True mientras el servicio está activo (cargando o escuchando). */
        fun isSessionRunning(): Boolean = isRunning

        /** True cuando el micrófono y el Recognizer ya se liberaron. */
        fun isMicrophoneReleased(): Boolean = microphoneReleasedForCall

        /**
         * Pide al servicio que pause la escucha y libere el micrófono antes de
         * abrir una llamada. Si el servicio no está activo no hace nada.
         */
        fun pauseForCall(context: Context) {
            val appContext = context.applicationContext
            if (!isRunning) {
                microphoneReleasedForCall = true
                return
            }
            microphoneReleasedForCall = false
            val intent = Intent(appContext, VoiceListenerService::class.java)
                .setAction(ACTION_PAUSE_FOR_CALL)
            runCatching { appContext.startService(intent) }
                .onFailure {
                    microphoneReleasedForCall = true
                    Log.w(TAG, "No se pudo solicitar la pausa para llamada", it)
                }
        }

        /**
         * Avisa al servicio (si está activo) de que los comandos o el
         * diccionario cambiaron para que recargue la gramática en caliente
         * sin reiniciar la app.
         */
        fun notifyGrammarChanged(context: Context) {
            if (!isRunning) return
            val appContext = context.applicationContext
            val intent = Intent(appContext, VoiceListenerService::class.java)
                .setAction(ACTION_RELOAD_GRAMMAR)
            runCatching { appContext.startService(intent) }
                .onFailure { Log.w(TAG, "No se pudo solicitar la recarga de gramática", it) }
        }
    }
}
