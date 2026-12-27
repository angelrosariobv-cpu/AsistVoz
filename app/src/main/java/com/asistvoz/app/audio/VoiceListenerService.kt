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
import android.media.AudioManager
import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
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
import com.asistvoz.app.data.RecognitionModeRepository
import com.asistvoz.app.data.SlangDictionaryRepository
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.SpeakerKeyMath
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.VoiceKeyRepository
import com.asistvoz.app.data.buildAliasDescriptions
import com.asistvoz.app.data.buildExpandedCommandMap
import com.asistvoz.app.data.buildGrammarFromLookup
import com.asistvoz.app.data.countSlangAliases
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.FileNotFoundException
import java.io.IOException
import java.util.EnumMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Servicio en primer plano que escucha comandos de voz con Vosk de forma
 * totalmente offline.
 *
 * - Usa foregroundServiceType="microphone" (obligatorio en Android 14).
 * - Mantiene una notificación persistente de baja prioridad con acción «Detener».
 * - Siempre lee comandos y diccionario de jerga frescos desde SharedPreferences
 *   al iniciar y al recibir ACTION_RELOAD_GRAMMAR.
 * - Para recargar la gramática de verdad en Vosk Android se detiene y libera el
 *   SpeechService actual (stop() + shutdown()), se cierra el Recognizer viejo y
 *   se crea una instancia nueva de Recognizer(model, 16000f, grammarJson) y de
 *   SpeechService con la gramática reconstruida.
 * - Aplica un enfriamiento global anti-rebote de 1.5 s y otro de 2 s por acción.
 * - Protecciones anti-falsos positivos: interruptor persistente que ignora
 *   comandos si hay multimedia sonando (AudioManager.isMusicActive), palabra de
 *   activación opcional que debe iniciar la frase y anti-rebote global de 1.5 s.
 *   Vosk 0.3.75 usa internamente AudioSource.VOICE_RECOGNITION (16 kHz mono).
 */
class VoiceListenerService : Service() {

    private var commandExecutor: CommandExecutor? = null
    private val audioManager: AudioManager? by lazy {
        getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val stopRequested = AtomicBoolean(false)
    private val reloadRequested = AtomicBoolean(false)
    private val reloadScheduled = AtomicBoolean(false)

    @Volatile
    private var sessionActive = false

    private lateinit var worker: ScheduledExecutorService

    @Volatile
    private var revisionWatcher: ScheduledFuture<*>? = null

    // Campos accedidos únicamente desde el hilo worker (tareas serializadas).
    private var loadedModel: Model? = null
    private var speechService: SpeechService? = null
    private var activeRecognizer: Recognizer? = null
    private var activeLookup: Map<String, VoiceCommand> = emptyMap()
    private var activeAliasDescriptions: Map<String, String> = emptyMap()
    private var activeMaxCommandWords: Int = 0
    private var loadedRevision: Long = -1L
    private var sessionGeneration: Long = 0L
    private var lastExecutionTimeMs: Long = 0L
    private val lastExecutionByAction = EnumMap<ActionType, Long>(ActionType::class.java)

    // Modo prioridad (Escuchar ahora / Tile): 5 s ignorando filtros.
    private var priorityActive = false
    private var priorityUntilMs = 0L
    private var priorityGeneration = 0L

    // Efectos de audio por hardware sobre la sesión del AudioRecord de Vosk.
    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    // Volumen original de STREAM_MUSIC mientras dura el modo rápido (5 s).
    private var savedMusicVolume: Int? = null
    private val volumeLock = Any()

    // Throttle de actualizaciones parciales a la UI (~4 veces por segundo).
    private var lastPartialUiMs = 0L
    private var lastPartialUiText = ""

    private data class GrammarSnapshot(
        val commands: List<VoiceCommand>,
        val slangEntries: List<SlangEntry>,
        val lookup: Map<String, VoiceCommand>,
        val grammarJson: String,
        val stats: GrammarStats,
        val freeMode: Boolean,
        val wakeWord: String,
        val aliasDescriptions: Map<String, String>,
        val maxCommandWords: Int
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        commandExecutor = CommandDispatcher.executor(applicationContext)
        worker = Executors.newSingleThreadScheduledExecutor { runnable ->
            // Hilo de procesamiento con prioridad ligeramente menor para no
            // competir con el scroll de otras apps ni con HyperOS.
            Thread({
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                runnable.run()
            }, "AsistVoz-Vosk").apply { isDaemon = true }
        }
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
                    scheduleReload()
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_PUSH_TO_TALK -> {
                if (sessionActive) {
                    // Limpia el búfer recreando la sesión en caliente y entra
                    // en modo prioridad 5 s.
                    worker.execute { beginPushToTalk(restartSession = true) }
                } else {
                    // Si estaba apagado, arranca el servicio y entra directo en
                    // modo prioridad con un búfer nuevo.
                    startListeningCore(pushToTalkPending = true)
                }
                return START_NOT_STICKY
            }
        }

        // ACTION_START (o un Intent sin acción)
        if (sessionActive) return START_NOT_STICKY
        startListeningCore(pushToTalkPending = false)
        return START_NOT_STICKY
    }

    /**
     * Valida permisos/modelo, pasa a primer plano e inicia la sesión de Vosk.
     * Devuelve false si no se pudo arrancar.
     */
    private fun startListeningCore(pushToTalkPending: Boolean): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            VoiceStateStore.markError("Falta el permiso de micrófono. Actívalo para poder escuchar comandos.")
            isRunning = false
            stopSelf()
            return false
        }

        if (!ModelInstaller.isModelReady(this)) {
            VoiceStateStore.markError(
                "El modelo de voz todavía no está listo. Espera a que termine de cargarse."
            )
            isRunning = false
            stopSelf()
            return false
        }

        VoiceStateStore.markLoading()
        try {
            startAsForeground()
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar el servicio en primer plano", e)
            VoiceStateStore.markError("No se pudo iniciar la escucha en segundo plano.")
            isRunning = false
            stopSelf()
            return false
        }

        isRunning = true
        sessionActive = true
        stopRequested.set(false)
        reloadRequested.set(false)
        reloadScheduled.set(false)
        startRevisionWatcher()
        worker.execute {
            startSession()
            if (pushToTalkPending && sessionActive && !stopRequested.get()) {
                beginPushToTalk(restartSession = false)
            }
        }
        return true
    }

    override fun onDestroy() {
        stopRequested.set(true)
        sessionActive = false
        stopRevisionWatcher()
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
        reportStoppedIfNeeded()
        val done = CountDownLatch(1)
        if (::worker.isInitialized && !worker.isShutdown) {
            runCatching {
                worker.execute {
                    releaseCurrentSpeech()
                    loadedModel?.let { model -> runCatching { model.close() } }
                    loadedModel = null
                    activeLookup = emptyMap()
                    activeAliasDescriptions = emptyMap()
                    activeMaxCommandWords = 0
                    lastExecutionTimeMs = 0L
                    lastExecutionByAction.clear()
                    priorityActive = false
                    priorityUntilMs = 0L
                    priorityGeneration += 1
                    releaseAudioEffects()
                    isRunning = false
                    done.countDown()
                }
            }
            runCatching { done.await(2500L, TimeUnit.MILLISECONDS) }
        }
        if (::worker.isInitialized) {
            runCatching { worker.shutdownNow() }
        }
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
        isRunning = false
        // El CommandExecutor es compartido con el Panel/burbuja: no se libera
        // al destruir el servicio de escucha.
        commandExecutor = null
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
        sessionActive = false
        stopRevisionWatcher()
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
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

        // Acción directa «Escuchar ahora»: limpia el búfer y activa 5 s de prioridad.
        val pushToTalkIntent = Intent(this, VoiceListenerService::class.java)
            .setAction(ACTION_PUSH_TO_TALK)
        val pushToTalkPendingIntent = PendingIntent.getService(
            this,
            2,
            pushToTalkIntent,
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
            .addAction(
                R.drawable.ic_mic_notification,
                getString(R.string.notification_listen_now),
                pushToTalkPendingIntent
            )
            .addAction(R.drawable.ic_stop, getString(R.string.notification_stop), stopPendingIntent)
            .build()
    }

    // ------------------------------------------------------- Hilo worker / gramática

    private fun startRevisionWatcher() {
        stopRevisionWatcher()
        revisionWatcher = worker.scheduleWithFixedDelay(
            {
                if (sessionActive && loadedRevision >= 0L) {
                    val current = GrammarRevision.current(applicationContext)
                    if (current != loadedRevision) {
                        scheduleReload()
                    }
                }
            },
            1000L,
            1000L,
            TimeUnit.MILLISECONDS
        )
    }

    private fun stopRevisionWatcher() {
        runCatching { revisionWatcher?.cancel(false) }
        revisionWatcher = null
    }

    private fun scheduleReload() {
        if (!sessionActive) return
        reloadRequested.set(true)
        if (reloadScheduled.compareAndSet(false, true)) {
            runCatching {
                worker.execute {
                    try {
                        reloadScheduled.set(false)
                        if (sessionActive && reloadRequested.getAndSet(false)) {
                            reloadSession()
                        }
                    } finally {
                        reloadScheduled.set(false)
                    }
                }
            }
        }
    }

    /**
     * Lee siempre los comandos y la jerga frescos desde SharedPreferences y
     * construye el mapa expandido y el JSON exacto de la gramática de Vosk.
     */
    private fun loadGrammarSnapshot(): GrammarSnapshot = runBlocking(Dispatchers.IO) {
        val appContext = applicationContext
        val commands = CommandRepository.loadCommands(appContext)
        val slangEntries = SlangDictionaryRepository.loadEntries(appContext)
        // La escucha continua siempre usa Modo Libre (sin gramática restringida).
        val freeMode = true
        val wakeWordEnabled = RecognitionModeRepository.isWakeWordEnabled(appContext)
        val wakeLabel = if (wakeWordEnabled) {
            RecognitionModeRepository.wakeWords(appContext).firstOrNull().orEmpty()
        } else {
            ""
        }
        val lookup = buildExpandedCommandMap(commands, slangEntries)
        // El JSON solo se conserva para el visor informativo de la UI; nunca
        // se pasa como gramática al Recognizer continuo.
        val grammarJson = buildGrammarFromLookup(lookup, wakeLabel)
        val stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
        GrammarSnapshot(
            commands = commands,
            slangEntries = slangEntries,
            lookup = lookup,
            grammarJson = grammarJson,
            stats = stats,
            freeMode = freeMode,
            wakeWord = wakeLabel,
            aliasDescriptions = buildAliasDescriptions(commands, slangEntries, lookup),
            maxCommandWords = lookup.keys.maxOfOrNull { phrase ->
                phrase.split(' ').count { it.isNotEmpty() }
            } ?: 0
        )
    }

    private fun startSession() {
        if (!sessionActive || stopRequested.get()) return
        try {
            val model = loadedModel ?: runBlocking(Dispatchers.IO) {
                Model(ModelInstaller.modelDir(applicationContext).absolutePath)
            }.also { loadedModel = it }
            if (!sessionActive || stopRequested.get()) return

            val revisionBeforeLoad = GrammarRevision.current(applicationContext)
            val snapshot = loadGrammarSnapshot()
            Log.d(LOG_TAG, "Comandos cargados (mapa exacto): ${snapshot.grammarJson}")
            Log.d(LOG_TAG, "Modo libre forzado (sin gramática): true")
            if (!sessionActive || stopRequested.get()) return

            startSpeechSession(model, snapshot)
            loadedRevision = revisionBeforeLoad
            VoiceStateStore.markListening()
            Log.i(
                TAG,
                "Gramática inicial: ${snapshot.stats.phraseCount} frases, " +
                    "${snapshot.stats.aliasCount} alias, " +
                    "${snapshot.commands.size} comandos, " +
                    "${snapshot.slangEntries.size} entradas de jerga, " +
                    "modoLibre=${snapshot.freeMode}, " +
                    "palabraActivacion=${snapshot.wakeWord.ifEmpty { "ninguna" }}"
            )
        } catch (t: Throwable) {
            failSession(t)
        }
    }

    private fun reloadSession() {
        if (!sessionActive) return
        val model = loadedModel
        if (model == null) {
            startSession()
            return
        }
        val revisionBeforeLoad = GrammarRevision.current(applicationContext)

        // Vosk no actualiza la gramática de un Recognizer existente: hay que
        // detener y liberar por completo SpeechService y cerrar el Recognizer.
        // No se conserva ninguna copia de la gramática anterior en memoria.
        releaseCurrentSpeech()

        try {
            val snapshot = loadGrammarSnapshot()
            Log.d(LOG_TAG, "Comandos cargados (mapa exacto): ${snapshot.grammarJson}")
            Log.d(LOG_TAG, "Modo libre forzado (sin gramática): true")
            if (!sessionActive || stopRequested.get()) return

            startSpeechSession(model, snapshot)
            loadedRevision = revisionBeforeLoad
            VoiceStateStore.setActionFeedback(
                "Gramática actualizada: ${snapshot.stats.phraseCount} frases, " +
                    "${snapshot.stats.aliasCount} alias " +
                    "(${snapshot.commands.size} comandos)."
            )
            Log.i(
                TAG,
                "Gramática recargada: ${snapshot.stats.phraseCount} frases, " +
                    "${snapshot.stats.aliasCount} alias, " +
                    "${snapshot.commands.size} comandos, " +
                    "${snapshot.slangEntries.size} entradas de jerga, " +
                    "modoLibre=${snapshot.freeMode}, " +
                    "palabraActivacion=${snapshot.wakeWord.ifEmpty { "ninguna" }}"
            )
        } catch (t: Throwable) {
            // Si falla la creación con la gramática nueva no se restaura la
            // gramática vieja: se informa del error para no quedar atrapado
            // con comandos obsoletos.
            Log.e(TAG, "No se pudo recargar la gramática", t)
            loadedRevision = revisionBeforeLoad
            failSession(t)
        }
    }

    /**
     * Crea un Recognizer nuevo SIEMPRE en Modo Libre (sin grammarJson) para
     * evitar que Vosk fuerce palabras distintas hacia comandos parecidos.
     * El SpeechService/Recognizer anterior debe haberse liberado antes con
     * [releaseCurrentSpeech].
     *
     * La versión publicada com.alphacephei:vosk-android:0.3.75 solo expone el
     * constructor SpeechService(Recognizer, float) y crea internamente su
     * AudioRecord con MediaRecorder.AudioSource.VOICE_RECOGNITION (source 6),
     * 16 kHz mono PCM 16 bits, la fuente recomendada para reconocimiento de
     * voz y con cancelación de eco del sistema. No hay API pública para
     * sustituirla por VOICE_COMMUNICATION en esta versión de Vosk.
     */
    private fun startSpeechSession(model: Model, snapshot: GrammarSnapshot) {
        // Garantiza una sola instancia activa de Recognizer/SpeechService.
        if (speechService != null || activeRecognizer != null) {
            Log.w(TAG, "Había una sesión de voz activa; se libera antes de crear otra")
            releaseCurrentSpeech()
        }
        // Modo Libre permanente: nunca se pasa la lista restringida de comandos
        // como gramática al reconocedor continuo.
        Log.d(LOG_TAG, "Creando Recognizer(model, ${SAMPLE_RATE}f) en Modo Libre permanente (sin gramática)")
        val recognizer = runBlocking(Dispatchers.IO) {
            Recognizer(model, SAMPLE_RATE.toFloat())
        }
        // Activa el modelo de locutor (instancia única compartida) para que
        // cada resultado de Vosk incluya el vector x-vector «spk».
        val speakerModel = runCatching { SpeakerModelHolder.get(applicationContext) }
            .onFailure {
                Log.w(LOG_TAG, "No se pudo cargar el modelo de locutor para la Llave de voz", it)
            }
            .getOrNull()
        if (speakerModel != null) {
            runCatching { recognizer.setSpeakerModel(speakerModel) }
                .onFailure { Log.w(LOG_TAG, "No se pudo activar SpeakerModel en Recognizer", it) }
        }
        val speech = try {
            Log.d(
                LOG_TAG,
                "SpeechService con AudioSource.VOICE_RECOGNITION interno de Vosk " +
                    "(${SAMPLE_RATE} Hz mono PCM 16 bits)"
            )
            SpeechService(recognizer, SAMPLE_RATE.toFloat())
        } catch (t: Throwable) {
            runCatching { recognizer.close() }
            throw t
        }
        // Activa reducción de ruido y cancelación de eco por hardware si la
        // sesión del AudioRecord interno de Vosk lo permite.
        enableAudioEffects(speech)
        val generation = ++sessionGeneration
        activeRecognizer = recognizer
        speechService = speech
        activeLookup = snapshot.lookup
        activeAliasDescriptions = snapshot.aliasDescriptions
        activeMaxCommandWords = snapshot.maxCommandWords
        lastPartialUiMs = 0L
        lastPartialUiText = ""
        VoiceStateStore.setActiveGrammar(
            snapshot.grammarJson,
            snapshot.stats,
            true
        )

        if (!speech.startListening(SessionListener(generation))) {
            releaseCurrentSpeech()
            throw IllegalStateException("No se pudo iniciar el SpeechService de Vosk.")
        }
    }

    /**
     * Obtiene el audioSessionId del AudioRecord que SpeechService de Vosk crea
     * internamente y activa NoiseSuppressor / AcousticEchoCanceler si el
     * hardware los soporta.
     */
    private fun enableAudioEffects(speech: SpeechService) {
        releaseAudioEffects()
        val sessionId = runCatching {
            val field = SpeechService::class.java.getDeclaredField("recorder")
            field.isAccessible = true
            val recorder = field.get(speech) as? AudioRecord
            recorder?.audioSessionId ?: AudioRecord.ERROR
        }.getOrDefault(AudioRecord.ERROR)
        if (sessionId == AudioRecord.ERROR ||
            sessionId == AudioRecord.ERROR_BAD_VALUE ||
            sessionId <= 0
        ) {
            Log.d(LOG_TAG, "No se pudo obtener audioSessionId; efectos de hardware no aplicados")
            return
        }

        if (NoiseSuppressor.isAvailable()) {
            val suppressor = runCatching { NoiseSuppressor.create(sessionId) }.getOrNull()
            if (suppressor != null) {
                runCatching { suppressor.enabled = true }
                noiseSuppressor = suppressor
                Log.d(LOG_TAG, "NoiseSuppressor activado (audioSessionId=$sessionId)")
            }
        } else {
            Log.d(LOG_TAG, "NoiseSuppressor no disponible en este dispositivo")
        }

        if (AcousticEchoCanceler.isAvailable()) {
            val canceller = runCatching { AcousticEchoCanceler.create(sessionId) }.getOrNull()
            if (canceller != null) {
                runCatching { canceller.enabled = true }
                echoCanceler = canceller
                Log.d(LOG_TAG, "AcousticEchoCanceler activado (audioSessionId=$sessionId)")
            }
        } else {
            Log.d(LOG_TAG, "AcousticEchoCanceler no disponible en este dispositivo")
        }
    }

    private fun releaseAudioEffects() {
        val suppressor = noiseSuppressor
        noiseSuppressor = null
        if (suppressor != null) {
            runCatching { suppressor.enabled = false }
            runCatching { suppressor.release() }
        }
        val canceller = echoCanceler
        echoCanceler = null
        if (canceller != null) {
            runCatching { canceller.enabled = false }
            runCatching { canceller.release() }
        }
    }

    /**
     * Detiene y libera el SpeechService actual y cierra su Recognizer.
     * Incrementa la generación para ignorar callbacks tardíos del anterior.
     */
    private fun releaseCurrentSpeech() {
        releaseAudioEffects()
        sessionGeneration += 1
        val speech = speechService
        speechService = null
        val recognizer = activeRecognizer
        activeRecognizer = null
        if (speech != null) {
            runCatching { speech.stop() }
            runCatching { speech.shutdown() }
        }
        if (recognizer != null) {
            runCatching { recognizer.close() }
        }
    }

    // ------------------------------------------------------- Modo rápido (push-to-talk)

    /**
     * Limpia el búfer actual (recreando SpeechService en caliente si la sesión
     * ya estaba activa) y activa 5 segundos de modo prioridad: ignora los
     * filtros de multimedia y palabra de activación, vibra al iniciar y al
     * terminar y vuelve solo a la escucha continua normal.
     */
    private fun beginPushToTalk(restartSession: Boolean) {
        if (!sessionActive || stopRequested.get()) return
        // Vibración corta inmediata al pulsar Tile / Escuchar ahora.
        vibrateShort()

        if (restartSession) {
            val model = loadedModel
            if (model == null) {
                startSession()
                if (!sessionActive) return
            } else {
                val revisionBeforeLoad = GrammarRevision.current(applicationContext)
                // Descarta por completo el búfer anterior: se para y libera el
                // SpeechService/Recognizer viejo y se crea una sesión nueva.
                releaseCurrentSpeech()
                try {
                    val snapshot = loadGrammarSnapshot()
                    if (!sessionActive || stopRequested.get()) return
                    startSpeechSession(model, snapshot)
                    loadedRevision = revisionBeforeLoad
                    Log.d(LOG_TAG, "Búfer limpiado: SpeechService recreado en caliente para modo rápido")
                } catch (t: Throwable) {
                    Log.e(TAG, "No se pudo recrear SpeechService para modo rápido", t)
                    failSession(t)
                    return
                }
            }
        }

        val token = ++priorityGeneration
        priorityActive = true
        priorityUntilMs = SystemClock.elapsedRealtime() + PUSH_TO_TALK_DURATION_MS
        muteMusicForPushToTalk()
        VoiceStateStore.setPushToTalkActive(true)
        VoiceStateStore.setAliasMatch("")
        VoiceStateStore.setNoMatchMessage("")
        VoiceStateStore.setActionFeedback("Escuchando ahora: di tu comando directo (5 s)…")
        runCatching {
            worker.schedule({
                if (sessionActive && priorityActive && priorityGeneration == token) {
                    endPushToTalk(executed = false)
                }
            }, PUSH_TO_TALK_DURATION_MS, TimeUnit.MILLISECONDS)
        }
        Log.d(
            LOG_TAG,
            "Modo prioridad activo ${PUSH_TO_TALK_DURATION_MS} ms " +
                "(token=$token, reinicio=$restartSession)"
        )
    }

    private fun endPushToTalk(executed: Boolean) {
        if (!priorityActive) return
        priorityActive = false
        priorityUntilMs = 0L
        priorityGeneration += 1
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
        vibrateShort()
        Log.d(
            LOG_TAG,
            "Modo prioridad finalizado (comandoEjecutado=$executed); filtros normales activos"
        )
        if (!executed) {
            VoiceStateStore.setActionFeedback(
                "Escucha rápida finalizada. Escucha continua normal reanudada."
            )
        }
    }

    /** Guarda el volumen actual de STREAM_MUSIC y lo silencia durante el modo rápido. */
    private fun muteMusicForPushToTalk() {
        val manager = audioManager ?: return
        synchronized(volumeLock) {
            if (savedMusicVolume != null) return
            runCatching {
                val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
                savedMusicVolume = current
                manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                Log.d(
                    LOG_TAG,
                    "Volumen STREAM_MUSIC silenciado temporalmente para escucha rápida (antes=$current)"
                )
            }.onFailure {
                savedMusicVolume = null
                Log.w(LOG_TAG, "No se pudo silenciar STREAM_MUSIC", it)
            }
        }
    }

    /** Restaura el volumen original de STREAM_MUSIC guardado al iniciar el modo rápido. */
    private fun restoreMusicVolume() {
        val manager = audioManager ?: return
        val original: Int?
        synchronized(volumeLock) {
            original = savedMusicVolume
            savedMusicVolume = null
        }
        if (original != null) {
            runCatching {
                manager.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0)
                Log.d(LOG_TAG, "Volumen STREAM_MUSIC restaurado a $original")
            }.onFailure {
                Log.w(LOG_TAG, "No se pudo restaurar el volumen de STREAM_MUSIC", it)
            }
        }
    }

    private fun vibrateShort() {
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
                        PUSH_TO_TALK_VIBRATE_MS,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            }
        }.onFailure { Log.w(LOG_TAG, "No se pudo vibrar", it) }
    }

    private fun failSession(t: Throwable) {
        Log.e(TAG, "Fallo en el reconocimiento de voz", t)
        releaseCurrentSpeech()
        restoreMusicVolume()
        priorityActive = false
        priorityUntilMs = 0L
        priorityGeneration += 1
        VoiceStateStore.setPushToTalkActive(false)
        loadedModel?.let { model -> runCatching { model.close() } }
        loadedModel = null
        sessionActive = false
        isRunning = false
        stopRevisionWatcher()
        VoiceStateStore.markError(humanizeError(t))
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun postToWorker(block: () -> Unit) {
        if (!::worker.isInitialized || worker.isShutdown) return
        runCatching {
            worker.execute {
                if (sessionActive) block()
            }
        }
    }

    // ------------------------------------------------------- Callbacks de SpeechService

    private inner class SessionListener(
        private val generation: Long
    ) : RecognitionListener {

        override fun onPartialResult(hypothesis: String) {
            postToWorker {
                if (generation != sessionGeneration) return@postToWorker
                val partial = parseTextField(hypothesis, "partial")
                val display = displayText(partial)
                if (display.isEmpty()) return@postToWorker
                // Throttle ~250 ms: evita redibujar la UI en cada parcial.
                val now = SystemClock.elapsedRealtime()
                if (display != lastPartialUiText &&
                    (lastPartialUiMs == 0L || now - lastPartialUiMs >= PARTIAL_UI_INTERVAL_MS)
                ) {
                    lastPartialUiText = display
                    lastPartialUiMs = now
                    VoiceStateStore.setLastPhrase(display)
                }
            }
        }

        override fun onResult(hypothesis: String) {
            postToWorker {
                if (generation != sessionGeneration) return@postToWorker
                val rawText = parseTextField(hypothesis, "text")
                val speakerVector = parseSpeakerVector(hypothesis)
                processFinalText(rawText, speakerVector)
            }
        }

        override fun onFinalResult(hypothesis: String) {
            // onFinalResult se produce al detener/liberar SpeechService.
            // Nunca ejecuta comandos: solo actualiza la frase mostrada.
            postToWorker {
                if (generation != sessionGeneration) return@postToWorker
                val text = parseTextField(hypothesis, "text")
                val display = displayText(text)
                if (display.isNotEmpty() && display != "[unk]") {
                    VoiceStateStore.setLastPhrase(display)
                }
            }
        }

        override fun onError(exception: Exception) {
            postToWorker {
                if (generation != sessionGeneration) return@postToWorker
                failSession(exception)
            }
        }

        override fun onTimeout() = Unit
    }

    // ------------------------------------------------------- Procesado de resultados

    /**
     * Se invoca únicamente desde onResult (resultado final tras silencio).
     *
     * Protecciones en orden:
     * 1. Ignora [unk] y resultados vacíos.
     * 2. Modo prioridad (Escuchar ahora / Tile, 5 s): ignora multimedia y
     *    palabra de activación y busca coincidencia exacta directa.
     * 3. Si «Exigir palabra de activación» está activo, busca la palabra como
     *    palabra completa en cualquier parte de la frase y toma solo el texto
     *    posterior a su última aparición (ej. «bla telefono captura» -> «captura»).
     * 4. Ruido demasiado corto y frases con más palabras que cualquier comando.
     * 5. Coincidencia EXACTA contra buildExpandedCommandMap.
     * 6. Si «Ignorar si hay video/música sonando» está activo (y no es modo
     *    prioridad) y AudioManager.isMusicActive() es true, ignora comandos que
     *    no sean de control de música/volumen/silencio con «Ignorado: multimedia activa».
     * 7. Anti-rebote global de 1.5 s desde el último comando ejecutado, más el
     *    enfriamiento de 2 s por acción.
     */
    private fun processFinalText(rawText: String, speakerVector: FloatArray?) {
        lastPartialUiMs = 0L
        lastPartialUiText = ""
        val display = displayText(rawText)
        if (display.isEmpty()) return

        val normalized = TextNormalizer.normalizePhrase(rawText)
        if (normalized.isEmpty() ||
            normalized == "unk" ||
            display == "[unk]" ||
            rawText.contains("[unk]", ignoreCase = true)
        ) {
            // Vosk oyó voz pero la descartó: no se ejecuta nada.
            VoiceStateStore.setLastPhrase("[unk]")
            VoiceStateStore.setAliasMatch("")
            VoiceStateStore.setNoMatchMessage("")
            VoiceStateStore.setVoiceSimilarity(null)
            return
        }

        VoiceStateStore.setLastPhrase(display)

        val appContext = applicationContext
        // Llave de voz: calcula la máxima similitud coseno contra los centroides
        // guardados (3 textos + promedio global) en cada resultado para mostrar
        // siempre el porcentaje en Última frase detectada.
        val voiceKeyActive = VoiceKeyRepository.isEnabled(appContext)
        val storedVoiceVectors = if (voiceKeyActive) {
            VoiceKeyRepository.loadVectors(appContext)
        } else {
            emptyList()
        }
        var voiceSimilarity: Float? = null
        var voiceSimilarityPercent: Int? = null
        if (storedVoiceVectors.isNotEmpty() &&
            speakerVector != null &&
            speakerVector.isNotEmpty()
        ) {
            val maxSimilarity = SpeakerKeyMath.maxCosineSimilarity(
                speakerVector,
                storedVoiceVectors
            )
            voiceSimilarity = maxSimilarity
            voiceSimilarityPercent = (maxSimilarity.coerceIn(0f, 1f) * 100f).roundToInt()
        }
        VoiceStateStore.setVoiceSimilarity(voiceSimilarityPercent)

        val now = SystemClock.elapsedRealtime()
        if (priorityActive && now > priorityUntilMs) {
            // El timeout programado puede retrasarse; cerramos el modo rápido aquí.
            endPushToTalk(executed = false)
        }
        val inPriority = priorityActive && now <= priorityUntilMs

        // Validación estricta de la palabra de activación: usa SOLO las
        // variantes entrenadas si existen; si no, los alias manuales. Coincidencia
        // exacta por palabra(s) completa(s), nunca prefijos/subcadenas/difusas.
        val wakeEnabled = RecognitionModeRepository.isWakeWordEnabled(appContext)
        val wakeAliases = if (wakeEnabled) {
            RecognitionModeRepository.effectiveWakeWords(appContext)
        } else {
            emptyList()
        }
        val wakeLabel = wakeAliases.firstOrNull()
            ?: RecognitionModeRepository.effectiveWakeWords(appContext).firstOrNull()
            ?: RecognitionModeRepository.DEFAULT_WAKE_WORD
        var wakeMatchedLabel: String? = null
        var effectiveText = normalized

        if (wakeEnabled) {
            val match = findExactWakeWordMatch(normalized, wakeAliases)
            if (match == null) {
                VoiceStateStore.setAliasMatch("")
                VoiceStateStore.setNoMatchMessage(
                    "Ignorado: falta palabra de activación «$wakeLabel»"
                )
                Log.d(
                    LOG_TAG,
                    "Frase ignorada: no contiene la palabra de activación exacta «$wakeLabel» " +
                        "(alias=$wakeAliases, texto=«$normalized»)"
                )
                return
            }
            wakeMatchedLabel = wakeLabel
            effectiveText = match.remainder
        }

        // Ruido demasiado corto: no ejecutar ningún comando.
        if (effectiveText.length < MIN_COMMAND_LENGTH) {
            VoiceStateStore.setAliasMatch("")
            if (wakeMatchedLabel != null) {
                VoiceStateStore.setNoMatchMessage(
                    "Ignorado ('$wakeMatchedLabel'): no existe el comando '$effectiveText'"
                )
            } else {
                VoiceStateStore.setNoMatchMessage("Sin comando para: '$effectiveText'")
            }
            return
        }

        val words = effectiveText.split(' ').filter { it.isNotEmpty() }
        val tooManyWords = words.size > activeMaxCommandWords

        // Coincidencia EXACTA de toda la frase restante contra el mapa expandido
        // (comandos + alias del SlangDictionary). Sin coincidencia parcial.
        val command = if (tooManyWords) null else activeLookup[effectiveText]
        if (command == null) {
            VoiceStateStore.setAliasMatch("")
            if (wakeMatchedLabel != null) {
                VoiceStateStore.setNoMatchMessage(
                    "Ignorado ('$wakeMatchedLabel'): no existe el comando '$effectiveText'"
                )
            } else {
                VoiceStateStore.setNoMatchMessage(
                    if (tooManyWords) {
                        "Sin comando para: '$effectiveText' (${words.size} palabras; máximo $activeMaxCommandWords)"
                    } else {
                        "Sin comando para: '$effectiveText'"
                    }
                )
            }
            Log.d(
                LOG_TAG,
                "Sin comando exacto para «$effectiveText» " +
                    "(palabras=${words.size}, max=$activeMaxCommandWords, " +
                    "claves=${activeLookup.size}, modoRapido=$inPriority, " +
                    "wake=«${wakeLabel.ifEmpty { "ninguna" }}»)"
            )
            return
        }

        // Anti-Reels / TikTok / YouTube: si hay audio multimedia sonando, solo
        // se permiten los comandos de control de música, volumen y silencio.
        // En modo prioridad (Escuchar ahora) este filtro se ignora.
        val ignoreMultimedia = RecognitionModeRepository.isIgnoreMultimedia(appContext)
        if (!inPriority &&
            ignoreMultimedia &&
            isMusicActive() &&
            command.action !in MUSIC_CONTROL_ACTIONS
        ) {
            VoiceStateStore.setAliasMatch("")
            VoiceStateStore.setNoMatchMessage("Ignorado: multimedia activa")
            Log.d(
                LOG_TAG,
                "Comando ignorado porque hay multimedia activa: " +
                    "${command.action} (frase=«$effectiveText»)"
            )
            return
        }

        // Anti-rebote global: 1.5 s desde el último comando ejecutado.
        if (lastExecutionTimeMs > 0L && now - lastExecutionTimeMs < GLOBAL_COOLDOWN_MS) {
            VoiceStateStore.setAliasMatch("")
            VoiceStateStore.setNoMatchMessage("Ignorado: anti-rebote (1.5 s)")
            Log.d(
                LOG_TAG,
                "Comando ignorado por anti-rebote global de ${GLOBAL_COOLDOWN_MS} ms " +
                    "(último hace ${now - lastExecutionTimeMs} ms, acción=${command.action})"
            )
            return
        }

        val lastExecution = lastExecutionByAction[command.action]
        if (lastExecution != null && now - lastExecution < COOLDOWN_MS) {
            Log.d(TAG, "Comando ignorado por enfriamiento de ${COOLDOWN_MS} ms: ${command.action}")
            return
        }

        // Llave de voz: doble filtro. Si está activa y hay vectores guardados,
        // exige que la máxima similitud coseno alcance el umbral configurado.
        val ignoredPrefix = if (wakeMatchedLabel != null) {
            "Ignorado ('$wakeMatchedLabel'): "
        } else {
            "Ignorado: "
        }
        if (voiceKeyActive && storedVoiceVectors.isNotEmpty()) {
            val similarity = voiceSimilarity
            if (speakerVector == null || speakerVector.isEmpty() || similarity == null) {
                VoiceStateStore.setAliasMatch("")
                VoiceStateStore.setNoMatchMessage("${ignoredPrefix}no se pudo verificar tu voz")
                Log.d(
                    LOG_TAG,
                    "Llave de voz: resultado sin vector spk; comando ignorado"
                )
                return
            }
            val percent = voiceSimilarityPercent ?: 0
            val threshold = VoiceKeyRepository.threshold(appContext)
            if (similarity < threshold) {
                VoiceStateStore.setAliasMatch("")
                VoiceStateStore.setNoMatchMessage(
                    "${ignoredPrefix}no coincide tu voz ($percent%)"
                )
                Log.d(
                    LOG_TAG,
                    "Llave de voz: ignorado por baja similitud " +
                        "(maxSimilitud=$similarity, umbral=$threshold, frase=«$effectiveText»)"
                )
                return
            }
            Log.d(
                LOG_TAG,
                "Llave de voz: verificada (maxSimilitud=$similarity, umbral=$threshold, $percent%)"
            )
        }

        lastExecutionTimeMs = now
        lastExecutionByAction[command.action] = now
        VoiceStateStore.setNoMatchMessage("")

        // Si el comando llegó en modo rápido, vibra, desactiva la prioridad y
        // reanuda la escucha continua con todos los filtros normales.
        if (inPriority) {
            endPushToTalk(executed = true)
        }

        val aliasDescription = activeAliasDescriptions[effectiveText].orEmpty()
        if (aliasDescription.isNotBlank()) {
            Log.d(LOG_TAG, "Alias aplicado: $aliasDescription (reconocido=«$effectiveText»)")
        }
        VoiceStateStore.setAliasMatch(aliasDescription)
        val feedback = commandExecutor?.execute(command) ?: "El servicio se está deteniendo."
        val voiceNotice = voiceSimilarityPercent?.let {
            "Voz verificada (similitud: $it%)"
        }
        if (voiceNotice != null) {
            VoiceStateStore.setNoMatchMessage(voiceNotice)
            VoiceStateStore.setActionFeedback("$feedback · $voiceNotice")
        } else {
            VoiceStateStore.setActionFeedback(feedback)
        }
    }

    private data class ExactWakeMatch(
        val remainder: String,
        val alias: String
    )

    /**
     * Busca únicamente coincidencias EXACTAS de palabra(s) completa(s) de los
     * alias configurados sobre el texto ya normalizado. Devuelve el texto
     * posterior a la ÚLTIMA aparición exacta o null si no existe. Equivale a
     * \b(alias1|alias2|...)\b sin prefijos, subcadenas ni fuzzy matching.
     */
    private fun findExactWakeWordMatch(
        normalized: String,
        aliases: List<String>
    ): ExactWakeMatch? {
        val tokens = normalized.split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val aliasTokensList = aliases
            .map { alias -> alias.split(' ').filter { it.isNotEmpty() } }
            .filter { it.isNotEmpty() }
        if (aliasTokensList.isEmpty()) return null

        var lastEnd = -1
        var lastAlias = ""
        var index = 0
        while (index < tokens.size) {
            var matchedLength = 0
            var matchedAlias = ""
            for (aliasTokens in aliasTokensList) {
                if (index + aliasTokens.size > tokens.size) continue
                var matches = true
                for (offset in aliasTokens.indices) {
                    if (tokens[index + offset] != aliasTokens[offset]) {
                        matches = false
                        break
                    }
                }
                if (matches && aliasTokens.size > matchedLength) {
                    matchedLength = aliasTokens.size
                    matchedAlias = aliasTokens.joinToString(" ")
                }
            }
            if (matchedLength > 0) {
                lastEnd = index + matchedLength
                lastAlias = matchedAlias
                index += matchedLength
            } else {
                index += 1
            }
        }
        if (lastEnd < 0) return null
        return ExactWakeMatch(
            remainder = tokens.drop(lastEnd).joinToString(" "),
            alias = lastAlias
        )
    }

    private fun isMusicActive(): Boolean = runCatching {
        audioManager?.isMusicActive == true
    }.getOrDefault(false)

    private fun parseTextField(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "") }.getOrDefault("").trim()

    /** Extrae el vector x-vector «spk» del resultado JSON de Vosk si existe. */
    private fun parseSpeakerVector(json: String): FloatArray? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val array = obj.optJSONArray("spk") ?: return null
        if (array.length() == 0) return null
        val out = FloatArray(array.length())
        for (i in 0 until array.length()) {
            val value = array.optDouble(i, Double.NaN)
            if (value.isNaN() || value.isInfinite()) return null
            out[i] = value.toFloat()
        }
        return out
    }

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
        private const val LOG_TAG = "AsistVoz"
        private const val CHANNEL_ID = "asistvoz_listening"
        private const val NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = 16000
        private const val COOLDOWN_MS = 2000L
        private const val GLOBAL_COOLDOWN_MS = 1500L
        private const val PUSH_TO_TALK_DURATION_MS = 5000L
        private const val PUSH_TO_TALK_VIBRATE_MS = 50L
        private const val PARTIAL_UI_INTERVAL_MS = 250L
        private const val MIN_COMMAND_LENGTH = 2
        private val MUSIC_CONTROL_ACTIONS = setOf(
            ActionType.MUSICA_PLAY_PAUSA,
            ActionType.MUSICA_SIGUIENTE,
            ActionType.MUSICA_ANTERIOR,
            ActionType.SUBIR_VOLUMEN,
            ActionType.BAJAR_VOLUMEN,
            ActionType.MODO_SILENCIO
        )

        const val ACTION_START = "com.asistvoz.app.action.START_LISTENING"
        const val ACTION_STOP = "com.asistvoz.app.action.STOP_LISTENING"
        const val ACTION_RELOAD_GRAMMAR = "com.asistvoz.app.action.RELOAD_GRAMMAR"
        const val ACTION_PUSH_TO_TALK = "com.asistvoz.app.action.PUSH_TO_TALK"

        @Volatile
        private var isRunning = false

        /** True mientras el servicio está activo (cargando o escuchando). */
        fun isSessionRunning(): Boolean = isRunning

        /**
         * Envía siempre una acción explícita al servicio para que detenga y
         * recree el Recognizer y el SpeechService con los datos frescos de
         * SharedPreferences. Si el servicio está activo, ACTION_RELOAD_GRAMMAR
         * fuerza la recarga; si no está activo, simplemente se detiene sin
         * iniciar la escucha.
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
