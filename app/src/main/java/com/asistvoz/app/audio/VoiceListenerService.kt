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
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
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
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.data.buildAliasDescriptions
import com.asistvoz.app.data.buildExpandedCommandMap
import com.asistvoz.app.data.buildGrammarFromLookup
import com.asistvoz.app.data.countSlangAliases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.FileNotFoundException
import java.io.IOException
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Servicio en primer plano con motor de escucha en un solo paso (v1.0.31):
 *
 * - Escucha continua en modo gramática restringida (comandos reales + alias
 *   del SlangDictionary) SIN motor acústico MFCC + DTW ni filtro SpkModel.
 * - Cada frase debe ir precedida por una palabra de activación en español
 *   (por defecto «asistente» o «compu», configurable). El prefijo se elimina
 *   y el resto debe coincidir exactamente con activeLookup.
 * - Si la palabra de activación se desactiva, la escucha continua no ejecuta
 *   comandos por sí sola: se usa la burbuja flotante verde neón, el Tile de
 *   Ajustes Rápidos o la notificación (ACTION_PUSH_TO_TALK), que abre una
 *   ventana de 5 s con gramática sin prefijo y silencia STREAM_MUSIC.
 */
class VoiceListenerService : Service() {

    private var commandExecutor: CommandExecutor? = null
    private val audioManager: AudioManager? by lazy {
        getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val stopRequested = AtomicBoolean(false)
    private val reloadRequested = AtomicBoolean(false)
    private val pushToTalkRequested = AtomicBoolean(false)

    @Volatile
    private var sessionActive = false

    @Volatile
    private var initialPushToTalk = false

    @Volatile
    private var audioThread: Thread? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var priorityActive = false

    // Snapshot de comandos/gramática (solo hilo de audio y lectura puntual).
    @Volatile
    private var activeLookup: Map<String, VoiceCommand> = emptyMap()
    @Volatile
    private var activeAliasDescriptions: Map<String, String> = emptyMap()
    @Volatile
    private var activeMaxCommandWords: Int = 0
    @Volatile
    private var activeGrammarJson: String = "[\"[unk]\"]"
    @Volatile
    private var activeContinuousGrammarJson: String = "[\"[unk]\"]"
    @Volatile
    private var activeActivationEnabled: Boolean = true
    @Volatile
    private var activeActivationWords: List<String> = emptyList()
    @Volatile
    private var loadedRevision: Long = -1L

    // Últimos 2,5 s de PCM para la verificación Sherpa sobre «jarvis + comando».
    @Volatile
    private var activeAudioRingBuffer: AudioRingBuffer? = null

    private var noiseSuppressor: NoiseSuppressor? = null
    private var echoCanceler: AcousticEchoCanceler? = null

    // Volumen original de STREAM_MUSIC mientras dura el modo rápido (5 s).
    private var savedMusicVolume: Int? = null
    private val volumeLock = Any()

    private var lastPartialUiMs = 0L
    private var lastPartialUiText = ""
    private var lastExecutionTimeMs = 0L
    private val lastExecutionByAction = EnumMap<ActionType, Long>(ActionType::class.java)

    private data class GrammarSnapshot(
        val commands: List<VoiceCommand>,
        val slangEntries: List<SlangEntry>,
        val lookup: Map<String, VoiceCommand>,
        val grammarJson: String,
        val continuousGrammarJson: String,
        val activationEnabled: Boolean,
        val activationWords: List<String>,
        val stats: GrammarStats,
        val aliasDescriptions: Map<String, String>,
        val maxCommandWords: Int
    )

    private enum class ContinuousResult {
        PTT,
        RELOAD,
        STOP
    }

    /** Aprobación asíncrona del Túnel 1 (portero Sherpa) para el bucle de audio. */
    private data class GateApproval(
        val scorePercent: Int,
        val thresholdPercent: Int
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        commandExecutor = CommandDispatcher.executor(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                VoiceStateStore.markStopped()
                stopListening()
                return START_NOT_STICKY
            }

            ACTION_REFRESH_NOTIFICATION -> {
                if (sessionActive) {
                    runCatching {
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION_ID, buildNotification())
                    }
                }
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

            ACTION_PUSH_TO_TALK -> {
                if (sessionActive) {
                    pushToTalkRequested.set(true)
                } else {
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

    private fun startListeningCore(pushToTalkPending: Boolean): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            VoiceStateStore.markError(
                "Falta el permiso de micrófono. Actívalo para poder escuchar comandos."
            )
            isRunning = false
            stopSelf()
            return false
        }

        if (!ModelInstaller.isModelReady(this)) {
            VoiceStateStore.markError(
                "El modelo de voz todavía no está listo. " +
                    "Espera a que termine de cargarse."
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
        pushToTalkRequested.set(false)
        priorityActive = false
        initialPushToTalk = pushToTalkPending

        val thread = Thread({ runListeningLoop() }, "AsistVoz-Escucha").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
            start()
        }
        audioThread = thread
        return true
    }

    private fun runListeningLoop() {
        var localRecord: AudioRecord? = null
        var localModel: Model? = null
        try {
            val appContext = applicationContext
            val model = Model(ModelInstaller.modelDir(appContext).absolutePath)
            localModel = model

            var snapshot = loadGrammarSnapshot()
            applySnapshot(snapshot)
            loadedRevision = GrammarRevision.current(appContext)
            Log.d(LOG_TAG, "Gramática continua activa: $activeContinuousGrammarJson")
            Log.i(
                TAG,
                "Motor en 1 paso iniciado: ${snapshot.stats.phraseCount} frases, " +
                    "${snapshot.stats.aliasCount} alias, ${snapshot.commands.size} comandos, " +
                    "activación=" + if (snapshot.activationEnabled) {
                        snapshot.activationWords.joinToString("/")
                    } else {
                        "desactivada"
                    }
            )

            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) {
                throw IllegalStateException("El micrófono no admite grabación a 16 kHz.")
            }
            val bufferSizeBytes = max(minBuffer * 2, SAMPLE_RATE) * 2
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSizeBytes
            )
            localRecord = record
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("No se pudo inicializar el micrófono.")
            }
            audioRecord = record
            enableAudioEffects(record.audioSessionId)
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("El micrófono no pudo iniciar la grabación.")
            }

            VoiceStateStore.markListening()
            Log.d(LOG_TAG, "AudioRecord iniciado (16 kHz mono PCM, AudioSource.VOICE_RECOGNITION)")

            if (initialPushToTalk) {
                initialPushToTalk = false
                beginPriorityPushToTalk()
            }

            val ringBuffer = AudioRingBuffer(AudioRingBuffer.DEFAULT_CAPACITY)
            activeAudioRingBuffer = ringBuffer

            while (sessionActive && !stopRequested.get()) {
                if (priorityActive) {
                    runCommandWindow(record, model, priority = true)
                    continue
                }
                val currentRevision = GrammarRevision.current(appContext)
                if (reloadRequested.getAndSet(false) || currentRevision != loadedRevision) {
                    loadedRevision = currentRevision
                    snapshot = loadGrammarSnapshot()
                    applySnapshot(snapshot)
                    Log.d(LOG_TAG, "Gramática continua actualizada: $activeContinuousGrammarJson")
                }
                when (runContinuousListening(record, model, ringBuffer)) {
                    ContinuousResult.PTT -> {
                        beginPriorityPushToTalk()
                        runCommandWindow(record, model, priority = true)
                    }
                    ContinuousResult.RELOAD -> continue
                    ContinuousResult.STOP -> break
                }
            }
        } catch (t: Throwable) {
            if (sessionActive && !stopRequested.get()) {
                failSession(t)
            } else {
                Log.w(LOG_TAG, "Motor de escucha detenido", t)
            }
        } finally {
            runCatching { localRecord?.stop() }
            runCatching { localRecord?.release() }
            audioRecord = null
            activeAudioRingBuffer = null
            releaseAudioEffects()
            restoreMusicVolume()
            VoiceStateStore.setPushToTalkActive(false)
            priorityActive = false
            runCatching { localModel?.close() }
            if (sessionActive && stopRequested.get()) {
                sessionActive = false
                reportStoppedIfNeeded()
            }
            if (isRunning && !sessionActive) {
                isRunning = false
            }
        }
    }

    // ------------------------------------------------------- Escucha continua

    private fun runContinuousListening(
        record: AudioRecord,
        model: Model,
        ringBuffer: AudioRingBuffer
    ): ContinuousResult {
        val appContext = applicationContext
        ringBuffer.clear()
        if (!activeActivationEnabled || activeActivationWords.isEmpty()) {
            VoiceStateStore.setActionFeedback(
                "Palabra de activación desactivada: usa la burbuja verde o el Tile (5 s) para dictar tu comando."
            )
            VoiceStateStore.setWakeDiagnostic(
                "En espera | Activación desactivada (usa la burbuja o el Tile)"
            )
            val scratch = ShortArray(CHUNK_SAMPLES)
            var lastRevisionCheckMs = 0L
            while (sessionActive && !stopRequested.get()) {
                if (pushToTalkRequested.getAndSet(false)) return ContinuousResult.PTT
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastRevisionCheckMs >= 500L) {
                    lastRevisionCheckMs = nowMs
                    if (reloadRequested.getAndSet(false) ||
                        GrammarRevision.current(appContext) != loadedRevision
                    ) {
                        return ContinuousResult.RELOAD
                    }
                }
                val read = record.read(scratch, 0, scratch.size)
                if (read < 0) {
                    if (stopRequested.get() || !sessionActive) return ContinuousResult.STOP
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
            }
            return ContinuousResult.STOP
        }

        val activationHint = activeActivationWords.joinToString(" / ")
        VoiceStateStore.setWakeDiagnostic("Escuchando… di «$activationHint» + tu comando")
        VoiceStateStore.setActionFeedback(
            "Escucha continua activa: di «$activationHint» y después tu comando."
        )
        val grammar = activeContinuousGrammarJson.ifBlank { "[\"[unk]\"]" }
        val recognizer = Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
        lastPartialUiMs = 0L
        lastPartialUiText = ""

        // Arquitectura de dos túneles (Sherpa-ONNX delante de Vosk):
        // - gateActive=false (Sherpa apagado/sin huellas): Vosk directo como antes.
        // - gateActive=true: el audio solo llega a Vosk tras validar la voz.
        // La evaluación de Sherpa corre asíncrona en Dispatchers.Default para no
        // bloquear el bucle de record.read(...).
        val gateScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val isEvaluating = AtomicBoolean(false)
        val pendingApproval = AtomicReference<GateApproval?>(null)
        var gateActive = SherpaVoiceKey.isEnabled(appContext) &&
            SherpaVoiceKey.hasEmbeddings(appContext)
        var tunnelOpen = !gateActive
        var lastGateEvalMs = 0L
        var lastVoiceAtMs = 0L
        var gateVoiceActive = false
        var noiseFloor = GATE_NOISE_FLOOR_INITIAL

        fun feedVosk(samples: ShortArray, length: Int, voiceAlreadyVerified: Boolean) {
            if (length <= 0) return
            if (recognizer.acceptWaveForm(samples, length)) {
                processResult(
                    json = recognizer.result,
                    priority = false,
                    requireActivation = true,
                    voiceAlreadyVerified = voiceAlreadyVerified
                )
            } else {
                updatePartialUi(recognizer)
            }
        }

        try {
            val chunk = ShortArray(CHUNK_SAMPLES)
            var lastRevisionCheckMs = 0L
            while (sessionActive && !stopRequested.get()) {
                if (pushToTalkRequested.getAndSet(false)) return ContinuousResult.PTT
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastRevisionCheckMs >= 500L) {
                    lastRevisionCheckMs = nowMs
                    val gateNow = SherpaVoiceKey.isEnabled(appContext) &&
                        SherpaVoiceKey.hasEmbeddings(appContext)
                    if (gateNow != gateActive) return ContinuousResult.RELOAD
                    if (reloadRequested.getAndSet(false) ||
                        GrammarRevision.current(appContext) != loadedRevision
                    ) {
                        return ContinuousResult.RELOAD
                    }
                }
                val read = record.read(chunk, 0, chunk.size)
                if (read < 0) {
                    if (stopRequested.get() || !sessionActive) return ContinuousResult.STOP
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
                if (read == 0) continue

                // Alimenta siempre el buffer circular de 2,5 s en paralelo.
                ringBuffer.append(chunk, read)
                val now = SystemClock.elapsedRealtime()
                val effectiveThreshold = maxOf(
                    GATE_RMS_THRESHOLD,
                    noiseFloor * GATE_NOISE_FLOOR_MULTIPLIER
                )

                if (!gateActive) {
                    // Modo directo: Sherpa apagado o sin huellas guardadas.
                    feedVosk(chunk, read, voiceAlreadyVerified = false)
                    continue
                }

                // Apertura diferida del Túnel 2 cuando la evaluación asíncrona
                // del Túnel 1 aprobó la voz (el bucle nunca dejó de leer audio).
                if (!tunnelOpen) {
                    val approval = pendingApproval.getAndSet(null)
                    if (approval != null) {
                        tunnelOpen = true
                        gateVoiceActive = false
                        lastVoiceAtMs = now
                        lastPartialUiMs = 0L
                        lastPartialUiText = ""
                        val prefill = ringBuffer.snapshotLast(AudioRingBuffer.PREFILL_1_5S)
                        Log.d(
                            GATE_TAG,
                            "Abierto: ${approval.scorePercent}% ≥ " +
                                "${approval.thresholdPercent}% (prefill=${prefill.size} muestras)"
                        )
                        if (prefill.isNotEmpty()) {
                            feedVosk(prefill, prefill.size, voiceAlreadyVerified = true)
                        }
                        continue
                    }
                }

                val rms = computeRms(chunk, read)
                if (tunnelOpen) {
                    // Túnel 2 abierto: audio en tiempo real hacia Vosk.
                    if (rms >= effectiveThreshold) lastVoiceAtMs = now
                    feedVosk(chunk, read, voiceAlreadyVerified = true)
                    if (now - lastVoiceAtMs >= GATE_GRACE_MS) {
                        tunnelOpen = false
                        gateVoiceActive = false
                        runCatching { recognizer.reset() }
                        ringBuffer.clear()
                        lastPartialUiMs = 0L
                        lastPartialUiText = ""
                        lastGateEvalMs = now
                        lastVoiceAtMs = 0L
                        Log.d(
                            GATE_TAG,
                            "Túnel 2 cerrado tras gracia de ${GATE_GRACE_MS} ms; recognizer.reset()"
                        )
                    }
                    continue
                }

                // Túnel 1: portero biométrico (RMS adaptativo + Sherpa).
                // Piso de ruido móvil muy lento: baja rápido con silencios y
                // sube despacio con ruido constante (abanico, calle, video bajo).
                val voiceActive = rms >= effectiveThreshold
                noiseFloor = updateNoiseFloor(noiseFloor, rms)
                val shouldEvaluate = (voiceActive &&
                    now - lastGateEvalMs >= GATE_EVAL_INTERVAL_MS) ||
                    (!voiceActive && gateVoiceActive &&
                        now - lastGateEvalMs >= GATE_EVAL_END_MIN_MS)
                gateVoiceActive = voiceActive
                if (!shouldEvaluate) continue
                if (!isEvaluating.compareAndSet(false, true)) continue
                lastGateEvalMs = now
                val pcmWindow = ringBuffer.snapshotLast(AudioRingBuffer.TWO_SECONDS)
                if (pcmWindow.isEmpty()) {
                    isEvaluating.set(false)
                    continue
                }
                gateScope.launch {
                    try {
                        val verification = SherpaVoiceKey.verify(appContext, pcmWindow)
                        if (!isActive) return@launch
                        if (!verification.checked) return@launch
                        val scorePercent = percent(verification.score)
                        val thresholdPercent = percent(verification.threshold)
                        if (!verification.passed) {
                            Log.d(GATE_TAG, "Bloqueado: $scorePercent% < $thresholdPercent%")
                            // Descarta el audio antiguo rechazado y conserva un
                            // margen corto de seguridad (0,8 s) para el pre-buffer.
                            ringBuffer.retainLast(AudioRingBuffer.PREFILL_SAFETY_800MS)
                            return@launch
                        }
                        pendingApproval.set(GateApproval(scorePercent, thresholdPercent))
                    } catch (t: Throwable) {
                        Log.w(GATE_TAG, "Error en evaluación Sherpa", t)
                    } finally {
                        isEvaluating.set(false)
                    }
                }
            }
        } finally {
            gateScope.cancel()
            pendingApproval.set(null)
            runCatching { recognizer.close() }
        }
        return ContinuousResult.STOP
    }

    private fun updatePartialUi(recognizer: Recognizer) {
        val partial = parseTextField(recognizer.partialResult, "partial")
        if (partial.isEmpty()) return
        val display = if (partial == "unk") "[unk]" else partial
        val nowUi = SystemClock.elapsedRealtime()
        if (display != lastPartialUiText &&
            (lastPartialUiMs == 0L || nowUi - lastPartialUiMs >= PARTIAL_UI_INTERVAL_MS)
        ) {
            lastPartialUiText = display
            lastPartialUiMs = nowUi
            VoiceStateStore.setLastPhrase(display)
        }
    }

    private fun computeRms(samples: ShortArray, length: Int): Double {
        val n = length.coerceAtMost(samples.size)
        if (n <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return kotlin.math.sqrt(sum / n)
    }

    /**
     * Piso de ruido móvil muy lento: sigue rápido los descensos (silencio) y
     * sube despacio con ruido de fondo constante.
     */
    private fun updateNoiseFloor(current: Double, rms: Double): Double {
        val alpha = if (rms < current) {
            GATE_NOISE_FLOOR_DOWN_ALPHA
        } else {
            GATE_NOISE_FLOOR_ALPHA
        }
        return (current + alpha * (rms - current)).coerceAtLeast(0.0)
    }

    /** Devuelve (palabra_de_activación, resto) si el texto empieza por una. */
    private fun stripActivationPrefix(normalizedText: String): Pair<String, String>? {
        val textWords = normalizedText.split(' ').filter { it.isNotEmpty() }
        for (word in activeActivationWords) {
            val activationTokens = word.split(' ').filter { it.isNotEmpty() }
            if (activationTokens.isEmpty() || textWords.size < activationTokens.size) continue
            if (textWords.take(activationTokens.size) == activationTokens) {
                val rest = textWords.drop(activationTokens.size).joinToString(" ")
                return word to rest
            }
        }
        return null
    }

    // ------------------------------------------------------- Ventana de comando (PTT)

    private fun runCommandWindow(
        record: AudioRecord,
        model: Model,
        priority: Boolean
    ) {
        lastPartialUiMs = 0L
        lastPartialUiText = ""
        var executed = false
        val grammar = activeGrammarJson.ifBlank { "[\"[unk]\"]" }
        val recognizer = try {
            Recognizer(model, SAMPLE_RATE.toFloat(), grammar)
        } catch (t: Throwable) {
            Log.e(LOG_TAG, "No se pudo crear Recognizer de comando", t)
            if (priority) endPriorityPushToTalk(executed = false)
            return
        }
        try {
            val startedAt = SystemClock.elapsedRealtime()
            val deadline = startedAt + COMMAND_WINDOW_MS
            val chunk = ShortArray(CHUNK_SAMPLES)
            while (sessionActive && !stopRequested.get()) {
                val now = SystemClock.elapsedRealtime()
                if (now >= deadline) break
                val read = record.read(chunk, 0, chunk.size)
                if (read < 0) {
                    if (stopRequested.get() || !sessionActive) break
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
                if (read == 0) continue

                if (recognizer.acceptWaveForm(chunk, read)) {
                    val resultJson = recognizer.result
                    if (processResult(resultJson, priority = priority, requireActivation = false)) {
                        executed = true
                        break
                    }
                } else {
                    val partial = parseTextField(recognizer.partialResult, "partial")
                    if (partial.isNotEmpty()) {
                        val display = if (partial == "unk") "[unk]" else partial
                        val nowUi = SystemClock.elapsedRealtime()
                        if (display != lastPartialUiText &&
                            (lastPartialUiMs == 0L || nowUi - lastPartialUiMs >= PARTIAL_UI_INTERVAL_MS)
                        ) {
                            lastPartialUiText = display
                            lastPartialUiMs = nowUi
                            VoiceStateStore.setLastPhrase(display)
                        }
                    }
                }
            }
            Log.d(LOG_TAG, "Ventana de comando finalizada (comandoEjecutado=$executed, prioridad=$priority)")
        } finally {
            runCatching { recognizer.close() }
            if (priority) {
                endPriorityPushToTalk(executed)
            }
        }
    }

    private fun processResult(
        json: String,
        priority: Boolean,
        requireActivation: Boolean,
        voiceAlreadyVerified: Boolean = false
    ): Boolean {
        val appContext = applicationContext
        val rawText = parseTextField(json, "text")
        if (rawText.isEmpty()) return false
        val normalizedFull = TextNormalizer.normalizePhrase(rawText)
        if (normalizedFull.isEmpty() ||
            normalizedFull == "unk" ||
            rawText.contains("[unk]", ignoreCase = true)
        ) {
            return false
        }

        VoiceStateStore.setLastPhrase(rawText)
        VoiceStateStore.setVoiceSimilarity(null)

        var lookupText = normalizedFull
        var activationUsed: String? = null
        if (requireActivation) {
            val stripped = stripActivationPrefix(normalizedFull)
            if (stripped == null) {
                val diagnostic = "Sin palabra de activación | «$rawText»"
                Log.d(WAKE_LOG_TAG, diagnostic)
                VoiceStateStore.setWakeDiagnostic(diagnostic)
                return false
            }
            activationUsed = stripped.first
            lookupText = stripped.second
            if (lookupText.isEmpty()) {
                val diagnostic = "Solo palabra de activación | «$rawText»"
                Log.d(WAKE_LOG_TAG, diagnostic)
                VoiceStateStore.setWakeDiagnostic(diagnostic)
                return false
            }
        }

        // Coincidencia EXACTA en activeLookup; sin recortes automáticos.
        val words = lookupText.split(' ').filter { it.isNotEmpty() }
        val command = if (words.size > activeMaxCommandWords) {
            null
        } else {
            activeLookup[lookupText]
        }
        if (command == null) {
            val diagnostic = "Sin comando exacto | «$rawText»"
            Log.d(WAKE_LOG_TAG, diagnostic)
            VoiceStateStore.setWakeDiagnostic(diagnostic)
            Log.d(LOG_TAG, "Texto sin comando exacto: «$lookupText»")
            return false
        }

        val ignoreMultimedia = RecognitionModeRepository.isIgnoreMultimedia(appContext)
        if (!priority &&
            ignoreMultimedia &&
            isMusicActive() &&
            command.action !in MUSIC_CONTROL_ACTIONS
        ) {
            VoiceStateStore.setAliasMatch("")
            VoiceStateStore.setNoMatchMessage("Ignorado: multimedia activa")
            VoiceStateStore.setWakeDiagnostic("Ignorado: multimedia activa | «$rawText»")
            Log.d(LOG_TAG, "Comando ignorado por multimedia activa")
            return false
        }

        val now = SystemClock.elapsedRealtime()
        if (lastExecutionTimeMs > 0L && now - lastExecutionTimeMs < GLOBAL_COOLDOWN_MS) {
            Log.d(LOG_TAG, "Comando ignorado por anti-rebote global")
            VoiceStateStore.setWakeDiagnostic("Ignorado: anti-rebote global | «$rawText»")
            return false
        }
        val lastExecution = lastExecutionByAction[command.action]
        if (lastExecution != null && now - lastExecution < COOLDOWN_MS) {
            Log.d(TAG, "Comando ignorado por enfriamiento de ${COOLDOWN_MS} ms: ${command.action}")
            VoiceStateStore.setWakeDiagnostic("Ignorado: enfriamiento de acción | «$rawText»")
            return false
        }

        // Portero de voz Sherpa-ONNX: solo tras comando válido y exacto.
        // Si el Túnel 1 ya aprobó la apertura (voiceAlreadyVerified), se confía
        // en esa aprobación y no se repite la verificación sobre el silencio
        // final del endpoint. ACTION_PUSH_TO_TALK (priority = true) la salta.
        var sherpaVoiceDiagnostic: String? = null
        if (!priority &&
            !voiceAlreadyVerified &&
            SherpaVoiceKey.isEnabled(appContext) &&
            SherpaVoiceKey.hasEmbeddings(appContext)
        ) {
            val pcm = activeAudioRingBuffer?.snapshotLast(AudioRingBuffer.TWO_SECONDS)
                ?: ShortArray(0)
            val verification = runBlocking(Dispatchers.Default) {
                SherpaVoiceKey.verify(appContext, pcm)
            }
            if (verification.checked) {
                val scorePercent = percent(verification.score)
                val peakPercent = percent(verification.peakScore)
                val thresholdPercent = percent(verification.threshold)
                VoiceStateStore.setVoiceSimilarity(scorePercent)
                if (!verification.passed) {
                    val diagnostic =
                        "Ignorado por voz (Sherpa): $scorePercent% < $thresholdPercent% " +
                            "(pico $peakPercent%) | «$lookupText»"
                    Log.d(WAKE_LOG_TAG, diagnostic)
                    VoiceStateStore.setWakeDiagnostic(diagnostic)
                    return false
                }
                val verifiedDiagnostic =
                    "Voz verificada (Sherpa): $scorePercent% (pico $peakPercent%)"
                sherpaVoiceDiagnostic = verifiedDiagnostic
                Log.d(WAKE_LOG_TAG, verifiedDiagnostic)
            }
        }

        lastExecutionTimeMs = now
        lastExecutionByAction[command.action] = now
        VoiceStateStore.setNoMatchMessage("")

        val diagnostic = sherpaVoiceDiagnostic ?: if (activationUsed != null) {
            "Aceptado | Activación '$activationUsed' → '$lookupText'"
        } else {
            "Aceptado (escucha rápida) | «$lookupText»"
        }
        Log.i(WAKE_LOG_TAG, diagnostic)
        VoiceStateStore.setWakeDiagnostic(diagnostic)

        val aliasDescription = activeAliasDescriptions[lookupText].orEmpty()
        if (aliasDescription.isNotBlank()) {
            Log.d(LOG_TAG, "Alias aplicado: $aliasDescription (reconocido=«$lookupText»)")
        }
        VoiceStateStore.setAliasMatch(aliasDescription)
        val feedback = commandExecutor?.execute(command) ?: "El servicio se está deteniendo."
        VoiceStateStore.setActionFeedback(feedback)
        return true
    }

    // ------------------------------------------------------- Modo rápido / prioridad

    private fun beginPriorityPushToTalk() {
        if (!sessionActive || stopRequested.get()) return
        priorityActive = true
        vibrateShort()
        muteMusicForPushToTalk()
        VoiceStateStore.setPushToTalkActive(true)
        VoiceStateStore.setAliasMatch("")
        VoiceStateStore.setNoMatchMessage("")
        VoiceStateStore.setActionFeedback("Escuchando ahora: di tu comando directo (5 s)…")
        Log.d(LOG_TAG, "Modo prioridad activo ${COMMAND_WINDOW_MS} ms (Escuchar ahora / burbuja)")
    }

    private fun endPriorityPushToTalk(executed: Boolean) {
        if (!priorityActive) return
        priorityActive = false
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

    private fun muteMusicForPushToTalk() {
        val manager = audioManager ?: return
        synchronized(volumeLock) {
            if (savedMusicVolume != null) return
            runCatching {
                val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
                savedMusicVolume = current
                manager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                Log.d(LOG_TAG, "Volumen STREAM_MUSIC silenciado temporalmente (antes=$current)")
            }.onFailure {
                savedMusicVolume = null
                Log.w(LOG_TAG, "No se pudo silenciar STREAM_MUSIC", it)
            }
        }
    }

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
                        VIBRATE_MS,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            }
        }.onFailure { Log.w(LOG_TAG, "No se pudo vibrar", it) }
    }

    // ------------------------------------------------------- Estado y ciclo de vida

    private fun stopListening() {
        stopRequested.set(true)
        sessionActive = false
        isRunning = false
        // Limpieza segura: no dejar la pantalla fija encendida al detener la escucha.
        commandExecutor?.releaseKeepScreenOn()
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
        priorityActive = false
        runCatching { audioRecord?.stop() }
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        stopRequested.set(true)
        sessionActive = false
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
        priorityActive = false
        runCatching { audioRecord?.stop() }
        val thread = audioThread
        audioThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(2500L) }
        }
        releaseAudioEffects()
        reportStoppedIfNeeded()
        isRunning = false
        // Limpieza segura del WakeLock de pantalla fija antes de soltar el executor.
        commandExecutor?.releaseKeepScreenOn()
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

    private fun failSession(t: Throwable) {
        Log.e(TAG, "Fallo en el motor de escucha", t)
        sessionActive = false
        stopRequested.set(true)
        isRunning = false
        commandExecutor?.releaseKeepScreenOn()
        runCatching { audioRecord?.stop() }
        restoreMusicVolume()
        VoiceStateStore.setPushToTalkActive(false)
        priorityActive = false
        VoiceStateStore.markError(humanizeError(t))
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    // ------------------------------------------------------- Gramática / snapshot

    private fun loadGrammarSnapshot(): GrammarSnapshot {
        val appContext = applicationContext
        val commands = CommandRepository.loadCommands(appContext)
        val slangEntries = SlangDictionaryRepository.loadEntries(appContext)
        val lookup = buildExpandedCommandMap(commands, slangEntries)
        val activationEnabled = RecognitionModeRepository.isActivationEnabled(appContext)
        val activationWords = RecognitionModeRepository.activationWords(appContext)
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        // Gramática para push-to-talk: comandos reales + alias, sin prefijo.
        val grammarJson = buildGrammarFromLookup(lookup, "")
        // Gramática de escucha continua: cada frase precedida por las palabras
        // de activación configuradas (por defecto «asistente» y «compu»).
        val continuousGrammarJson = if (activationEnabled && activationWords.isNotEmpty()) {
            buildGrammarFromLookup(lookup, activationWords)
        } else {
            grammarJson
        }
        val stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
        return GrammarSnapshot(
            commands = commands,
            slangEntries = slangEntries,
            lookup = lookup,
            grammarJson = grammarJson,
            continuousGrammarJson = continuousGrammarJson,
            activationEnabled = activationEnabled,
            activationWords = activationWords,
            stats = stats,
            aliasDescriptions = buildAliasDescriptions(commands, slangEntries, lookup),
            maxCommandWords = lookup.keys.maxOfOrNull { phrase ->
                phrase.split(' ').count { it.isNotEmpty() }
            } ?: 0
        )
    }

    private fun applySnapshot(snapshot: GrammarSnapshot) {
        activeLookup = snapshot.lookup
        activeAliasDescriptions = snapshot.aliasDescriptions
        activeMaxCommandWords = snapshot.maxCommandWords
        activeGrammarJson = snapshot.grammarJson
        activeContinuousGrammarJson = snapshot.continuousGrammarJson
        activeActivationEnabled = snapshot.activationEnabled
        activeActivationWords = snapshot.activationWords
        val displayedGrammar = if (snapshot.activationEnabled && snapshot.activationWords.isNotEmpty()) {
            snapshot.continuousGrammarJson
        } else {
            snapshot.grammarJson
        }
        VoiceStateStore.setActiveGrammar(displayedGrammar, snapshot.stats, false)
    }

    // ------------------------------------------------------- Audio / utilidades

    private fun enableAudioEffects(sessionId: Int) {
        releaseAudioEffects()
        if (sessionId <= 0) return
        if (NoiseSuppressor.isAvailable()) {
            val suppressor = runCatching { NoiseSuppressor.create(sessionId) }.getOrNull()
            if (suppressor != null) {
                runCatching { suppressor.enabled = true }
                noiseSuppressor = suppressor
                Log.d(LOG_TAG, "NoiseSuppressor activado (audioSessionId=$sessionId)")
            }
        }
        if (AcousticEchoCanceler.isAvailable()) {
            val canceller = runCatching { AcousticEchoCanceler.create(sessionId) }.getOrNull()
            if (canceller != null) {
                runCatching { canceller.enabled = true }
                echoCanceler = canceller
                Log.d(LOG_TAG, "AcousticEchoCanceler activado (audioSessionId=$sessionId)")
            }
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

    private fun isMusicActive(): Boolean = runCatching {
        audioManager?.isMusicActive == true
    }.getOrDefault(false)

    private fun percent(value: Float): Int =
        (value.coerceIn(0f, 1f) * 100f).roundToInt()

    private fun parseTextField(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "") }.getOrDefault("").trim()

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

    // ------------------------------------------------------- Notificación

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
        val pushToTalkIntent = Intent(this, VoiceListenerService::class.java)
            .setAction(ACTION_PUSH_TO_TALK)
        val pushToTalkPendingIntent = PendingIntent.getService(
            this,
            2,
            pushToTalkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, VoiceListenerService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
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
        if (VoiceStateStore.isScreenKeptOn.value) {
            builder.setSubText(getString(R.string.notification_screen_fixed))
        }
        return builder.build()
    }

    // ------------------------------------------------------- Ring buffer PCM

    private class ShortRingBuffer(private val capacity: Int) {
        private val buffer = ShortArray(capacity)
        private var writeIndex = 0
        private var count = 0

        fun append(data: ShortArray, length: Int) {
            val n = length.coerceAtMost(data.size)
            for (i in 0 until n) {
                buffer[writeIndex] = data[i]
                writeIndex += 1
                if (writeIndex >= capacity) writeIndex = 0
                if (count < capacity) count += 1
            }
        }

        fun size(): Int = count

        fun copyLast(requested: Int): ShortArray {
            val n = requested.coerceIn(0, count)
            if (n == 0) return ShortArray(0)
            val out = ShortArray(n)
            val start = (writeIndex - n + capacity) % capacity
            for (i in 0 until n) {
                out[i] = buffer[(start + i) % capacity]
            }
            return out
        }

        fun clear() {
            writeIndex = 0
            count = 0
        }
    }

    companion object {
        private const val TAG = "VoiceListenerService"
        private const val LOG_TAG = "AsistVoz"
        private const val WAKE_LOG_TAG = "AsistVozWake"
        private const val GATE_TAG = "AsistVozGate"
        private const val GATE_EVAL_INTERVAL_MS = 400L
        private const val GATE_EVAL_END_MIN_MS = 200L
        private const val GATE_GRACE_MS = 2000L
        private const val GATE_RMS_THRESHOLD = 250.0
        private const val GATE_NOISE_FLOOR_MULTIPLIER = 2.2
        private const val GATE_NOISE_FLOOR_INITIAL = 100.0
        private const val GATE_NOISE_FLOOR_ALPHA = 0.005
        private const val GATE_NOISE_FLOOR_DOWN_ALPHA = 0.05
        private const val CHANNEL_ID = "asistvoz_listening"
        private const val NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = AudioKeywordMatcher.SAMPLE_RATE
        private const val CHUNK_SAMPLES = 1600 // 100 ms a 16 kHz
        private const val COMMAND_WINDOW_MS = 5000L
        private const val COOLDOWN_MS = 800L
        private const val GLOBAL_COOLDOWN_MS = 600L
        private const val VIBRATE_MS = 50L
        private const val PARTIAL_UI_INTERVAL_MS = 250L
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
        const val ACTION_REFRESH_NOTIFICATION = "com.asistvoz.app.action.REFRESH_NOTIFICATION"

        @Volatile
        private var isRunning = false

        /** True mientras el servicio está activo (cargando o escuchando). */
        fun isSessionRunning(): Boolean = isRunning

        /** Refresca la notificación persistente si el servicio está activo. */
        fun refreshNotificationIfRunning(context: Context) {
            if (!isRunning) return
            val appContext = context.applicationContext
            val intent = Intent(appContext, VoiceListenerService::class.java)
                .setAction(ACTION_REFRESH_NOTIFICATION)
            runCatching { appContext.startService(intent) }
                .onFailure { Log.w(TAG, "No se pudo refrescar la notificación", it) }
        }

        /**
         * Envía ACTION_RELOAD_GRAMMAR al servicio para que refresque el mapa y
         * la gramática de Etapa 2 con los comandos y la jerga frescos.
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
