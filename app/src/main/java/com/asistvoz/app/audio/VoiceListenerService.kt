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
import com.asistvoz.app.data.GrammarRevision
import com.asistvoz.app.data.GrammarStats
import com.asistvoz.app.data.SlangDictionaryRepository
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.buildExpandedLookup
import com.asistvoz.app.data.buildGrammarFromLookup
import com.asistvoz.app.data.countSlangAliases
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.FileNotFoundException
import java.io.IOException
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Servicio en primer plano que escucha comandos de voz con Vosk de forma
 * totalmente offline.
 *
 * - Usa foregroundServiceType="microphone" (obligatorio en Android 14).
 * - Mantiene una notificación persistente de baja prioridad con acción «Detener».
 * - Reconstruye la gramática restringida con las frases de todos los comandos
 *   guardados + "[unk]" y la recarga en caliente cuando cambian los comandos o
 *   el diccionario de jerga. La recarga se dispara por ACTION_RELOAD_GRAMMAR y
 *   además se comprueba una revisión persistente en SharedPreferences, de modo
 *   que nunca se usa una copia vieja en memoria.
 * - Aplica un enfriamiento de 2 s por acción para no ejecutar dos veces seguidas
 *   el mismo comando.
 */
class VoiceListenerService : Service() {

    @Volatile
    private var executor: CommandExecutor? = null

    private val stopRequested = AtomicBoolean(false)
    private val reloadRequested = AtomicBoolean(false)

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioThread: Thread? = null

    @Volatile
    private var sessionActive = false

    private data class GrammarSnapshot(
        val commands: List<VoiceCommand>,
        val slangEntries: List<SlangEntry>,
        val lookup: Map<String, VoiceCommand>,
        val grammarJson: String,
        val stats: GrammarStats
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        executor = CommandExecutor(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                VoiceStateStore.markStopped()
                stopListening()
                return START_NOT_STICKY
            }

            ACTION_RELOAD_GRAMMAR -> {
                if (sessionActive) {
                    reloadRequested.set(true)
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }

        // ACTION_START (o un Intent sin acción)
        if (sessionActive) return START_NOT_STICKY

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            VoiceStateStore.markError("Falta el permiso de micrófono. Actívalo para poder escuchar comandos.")
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (!ModelInstaller.isModelReady(this)) {
            VoiceStateStore.markError(
                "El modelo de voz todavía no está listo. Espera a que termine de cargarse."
            )
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }

        VoiceStateStore.markLoading()
        try {
            startAsForeground()
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar el servicio en primer plano", e)
            VoiceStateStore.markError("No se pudo iniciar la escucha en segundo plano.")
            isRunning = false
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

    override fun onDestroy() {
        stopRequested.set(true)
        reportStoppedIfNeeded()
        audioRecord?.let { record -> runCatching { record.stop() } }
        val thread = audioThread
        thread?.interrupt()
        // Espera breve a que el hilo termine de liberar AudioRecord y Vosk
        // antes de dar el servicio por detenido (evita que la grabación libre
        // del diccionario compita por el micrófono).
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(1500L) }
        }
        audioThread = null
        sessionActive = false
        isRunning = false
        executor?.release()
        executor = null

        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    private fun reportStoppedIfNeeded() {
        val status = VoiceStateStore.state.value.status
        if (status == ListenerStatus.LOADING || status == ListenerStatus.LISTENING) {
            VoiceStateStore.markStopped()
        }
    }

    private fun stopListening() {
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

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic_notification)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_stop, getString(R.string.notification_stop), stopPendingIntent)
            .build()
    }

    /**
     * Lee siempre los comandos y la jerga frescos desde SharedPreferences.
     * No se guarda ninguna copia en memoria entre recargas.
     */
    private fun loadGrammarSnapshot(): GrammarSnapshot {
        val appContext = applicationContext
        val commands = CommandRepository.loadCommands(appContext)
        val slangEntries = SlangDictionaryRepository.loadEntries(appContext)
        val lookup = buildExpandedLookup(commands, slangEntries)
        val grammarJson = buildGrammarFromLookup(lookup)
        val stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
        return GrammarSnapshot(commands, slangEntries, lookup, grammarJson, stats)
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
            val revisionBeforeLoad = GrammarRevision.current(applicationContext)
            val initialSnapshot = loadGrammarSnapshot()
            reloadRequested.set(false)
            var lookup = initialSnapshot.lookup
            var loadedRevision = revisionBeforeLoad

            val loadedModel = Model(ModelInstaller.modelDir(applicationContext).absolutePath)
            model = loadedModel

            var activeRecognizer = Recognizer(
                loadedModel,
                SAMPLE_RATE.toFloat(),
                initialSnapshot.grammarJson
            )
            recognizer = activeRecognizer
            VoiceStateStore.setGrammarStats(initialSnapshot.stats)
            Log.i(
                TAG,
                "Gramática inicial: ${initialSnapshot.stats.phraseCount} frases, " +
                    "${initialSnapshot.stats.aliasCount} alias, " +
                    "${initialSnapshot.commands.size} comandos"
            )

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
                val latestRevision = GrammarRevision.current(applicationContext)
                val explicitReload = reloadRequested.getAndSet(false)
                if (explicitReload || latestRevision != loadedRevision) {
                    try {
                        val updated = loadGrammarSnapshot()
                        val updatedRecognizer = Recognizer(
                            loadedModel,
                            SAMPLE_RATE.toFloat(),
                            updated.grammarJson
                        )
                        val previous = activeRecognizer
                        activeRecognizer = updatedRecognizer
                        recognizer = updatedRecognizer
                        runCatching { previous.close() }
                        lookup = updated.lookup
                        loadedRevision = latestRevision
                        VoiceStateStore.setGrammarStats(updated.stats)
                        VoiceStateStore.setActionFeedback(
                            "Gramática actualizada: ${updated.stats.phraseCount} frases, " +
                                "${updated.stats.aliasCount} alias " +
                                "(${updated.commands.size} comandos)."
                        )
                        Log.i(
                            TAG,
                            "Gramática recargada: ${updated.stats.phraseCount} frases, " +
                                "${updated.stats.aliasCount} alias, " +
                                "${updated.commands.size} comandos"
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "No se pudo recargar la gramática", e)
                        // Evita reintentar en bucle hasta el próximo cambio.
                        loadedRevision = latestRevision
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
            isRunning = false
            if (failed) stopSelf()
        }
    }

    private fun processFinalText(
        rawText: String,
        lookup: Map<String, VoiceCommand>,
        lastExecutionByAction: EnumMap<ActionType, Long>
    ) {
        val display = displayText(rawText)
        if (display.isEmpty()) return

        val normalized = TextNormalizer.normalizePhrase(rawText)
        if (normalized.isEmpty() || normalized == "unk" || display == "[unk]") {
            // Vosk oyó voz pero la descartó: mostrarlo permite comprobar que
            // el micrófono sí está captando audio.
            VoiceStateStore.setLastPhrase("[unk]")
            return
        }

        VoiceStateStore.setLastPhrase(display)

        val command = lookup[normalized] ?: return

        val now = SystemClock.elapsedRealtime()
        val lastExecution = lastExecutionByAction[command.action]
        if (lastExecution != null && now - lastExecution < COOLDOWN_MS) {
            Log.d(TAG, "Comando ignorado por enfriamiento de ${COOLDOWN_MS} ms: ${command.action}")
            return
        }
        lastExecutionByAction[command.action] = now

        val feedback = executor?.execute(command) ?: "El servicio se está deteniendo."
        VoiceStateStore.setActionFeedback(feedback)
    }

    private fun parseTextField(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "") }.getOrDefault("").trim()

    private fun displayText(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return ""
        return if (cleaned == "[unk]" || cleaned == "unk") "[unk]" else cleaned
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

        @Volatile
        private var isRunning = false

        /** True mientras el servicio está activo (cargando o escuchando). */
        fun isSessionRunning(): Boolean = isRunning

        /**
         * Envía siempre una acción explícita al servicio para que recree el
         * Recognizer en caliente con los datos frescos de SharedPreferences.
         * Si el servicio está activo, ACTION_RELOAD_GRAMMAR fuerza la recarga
         * aunque la revisión persistente no haya cambiado; si no está activo,
         * simplemente se detiene sin iniciar la escucha.
         */
        fun notifyGrammarChanged(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, VoiceListenerService::class.java)
                .setAction(ACTION_RELOAD_GRAMMAR)
            runCatching { appContext.startService(intent) }
                .onFailure { Log.w(TAG, "No se pudo solicitar la recarga de gramática", it) }
        }
    }
}
