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
import com.asistvoz.app.data.KeywordTemplateRepository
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
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.FileNotFoundException
import java.io.IOException
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Servicio en primer plano con motor de escucha en 2 etapas estrictas:
 *
 * Etapa 1 — Reposo (escucha de palabra clave):
 * - AudioRecord PCM 16 kHz mono.
 * - Extrae MFCC en Kotlin y compara ventanas activas contra las 3 plantillas
 *   acústicas grabadas de «Jarvis» mediante DTW (sin depender de la
 *   transcripción de texto de Vosk ni de modo libre continuo).
 * - La Llave de voz en Etapa 1 es opcional (voice_key_on_stage1): si está
 *   activa, verifica el vector spk del audio candidato con umbral permisivo.
 * - Cada evaluación deja telemetría en Logcat (tag AsistVozWake) y en
 *   VoiceState para diagnosticar sin descartes ciegos.
 *
 * Etapa 2 — Ventana de comando (máximo 5 s):
 * - Vibración corta y reconocedor Vosk en modo gramática restringida con los
 *   comandos reales + SlangDictionary (sin prefijo de wake word).
 * - Cualquier resultado pasa primero por el filtro duro de voz (SpkModel); si
 *   falla se registra el motivo en Logcat y VoiceState. Si coincide un comando
 *   exacto, se ejecuta y se vuelve a la Etapa 1; si pasan 5 s sin comando, se
 *   vuelve en silencio.
 *
 * También conserva el modo rápido push-to-talk (burbuja/Tile/notificación),
 * que abre directamente la Etapa 2 en prioridad durante 5 s y silencia
 * temporalmente STREAM_MUSIC.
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
    private var loadedRevision: Long = -1L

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
        val stats: GrammarStats,
        val aliasDescriptions: Map<String, String>,
        val maxCommandWords: Int
    )

    private enum class Stage1Result {
        WAKE,
        PTT,
        STOP
    }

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
                "El modelo de voz o el modelo de locutor todavía no están listos. " +
                    "Espera a que termine de cargarse."
            )
            isRunning = false
            stopSelf()
            return false
        }

        // La escucha continua en 2 etapas necesita la plantilla acústica de la
        // palabra clave. El modo push-to-talk (burbuja/Tile/notificación) puede
        // iniciar directamente la Etapa 2 sin plantilla.
        if (!pushToTalkPending && !KeywordTemplateRepository.hasTemplates(this)) {
            VoiceStateStore.markError(
                "Graba la palabra clave «Jarvis» (3 tomas) antes de activar la escucha continua."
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
            val speakerModel = runCatching { SpeakerModelHolder.get(appContext) }
                .onFailure {
                    Log.w(LOG_TAG, "No se pudo cargar el modelo de locutor (Llave de voz)", it)
                }
                .getOrNull()

            val revisionBefore = GrammarRevision.current(appContext)
            val snapshot = loadGrammarSnapshot()
            applySnapshot(snapshot)
            loadedRevision = revisionBefore
            Log.d(LOG_TAG, "Gramática de Etapa 2 cargada: ${snapshot.grammarJson}")
            Log.i(
                TAG,
                "Motor 2 etapas iniciado: ${snapshot.stats.phraseCount} frases, " +
                    "${snapshot.stats.aliasCount} alias, ${snapshot.commands.size} comandos"
            )

            val templates = KeywordTemplateRepository.loadTemplates(appContext)
                .map { it.frames }
                .filter { it.isNotEmpty() }
            if (templates.isEmpty() && !initialPushToTalk) {
                failSession(
                    IllegalStateException(
                        "No hay plantilla acústica de la palabra clave. Graba «Jarvis» (3 tomas)."
                    )
                )
                return
            }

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

            while (sessionActive && !stopRequested.get()) {
                if (priorityActive) {
                    runCommandWindow(record, model, speakerModel, priority = true)
                    if (templates.isEmpty()) {
                        failSession(
                            IllegalStateException(
                                "Graba la palabra clave «Jarvis» (3 tomas) para continuar escuchando."
                            )
                        )
                        break
                    }
                    continue
                }
                when (runWakeStage(record, model, speakerModel, templates)) {
                    Stage1Result.WAKE -> {
                        vibrateShort()
                        // Descartar el final de «Jarvis» (-vis) antes de abrir
                        // el Recognizer de Etapa 2 para que no se cuele como
                        // «avisa» al inicio del comando.
                        discardAudioBeforeCommand(record)
                        VoiceStateStore.setActionFeedback(
                            "Palabra clave detectada. Di tu comando (5 s)…"
                        )
                        runCommandWindow(record, model, speakerModel, priority = false)
                    }

                    Stage1Result.PTT -> {
                        beginPriorityPushToTalk()
                        runCommandWindow(record, model, speakerModel, priority = true)
                    }

                    Stage1Result.STOP -> break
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

    // ------------------------------------------------------- Etapa 1: reposo

    private data class WakeVoiceCheck(
        val checked: Boolean,
        val passed: Boolean,
        val similarity: Float,
        val threshold: Float
    )

    private data class WakeAcousticEvaluation(
        val shouldEvaluate: Boolean,
        val match: KeywordMatchResult
    )

    private fun runWakeStage(
        record: AudioRecord,
        model: Model,
        speakerModel: org.vosk.SpeakerModel?,
        templates: List<List<FloatArray>>
    ): Stage1Result {
        val appContext = applicationContext
        val frameRing = ArrayDeque<AudioFeatureFrame>()
        val pcmRing = ShortRingBuffer(SAMPLE_RATE * 2)
        val chunk = ShortArray(CHUNK_SAMPLES)
        var leftover = ShortArray(0)
        var lastRevisionCheckMs = 0L
        var lastRejectedAtMs = 0L
        var lastDiagnosticAtMs = 0L
        var lastDiagnosticText = ""
        val configChanged = AtomicBoolean(false)
        val configListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            configChanged.set(true)
        }
        KeywordTemplateRepository.registerChangeListener(appContext, configListener)

        fun publishDiagnostic(text: String, force: Boolean = false) {
            val nowDiag = SystemClock.elapsedRealtime()
            if (!force) {
                if (nowDiag - lastDiagnosticAtMs < WAKE_DIAG_INTERVAL_MS) return
                if (text == lastDiagnosticText) return
            }
            lastDiagnosticAtMs = nowDiag
            lastDiagnosticText = text
            VoiceStateStore.setWakeDiagnostic(text)
            if (text.startsWith("Etapa 1 | ACEPTADO")) {
                Log.i(WAKE_LOG_TAG, text)
            } else {
                Log.d(WAKE_LOG_TAG, text)
            }
        }

        try {
            while (sessionActive && !stopRequested.get()) {
                if (pushToTalkRequested.getAndSet(false)) return Stage1Result.PTT

                if (configChanged.getAndSet(false)) {
                    val liveThreshold = KeywordTemplateRepository.wakeDtwThreshold(appContext)
                    val stage1Voice = KeywordTemplateRepository.isVoiceKeyOnStage1(appContext)
                    Log.i(
                        WAKE_LOG_TAG,
                        "Configuración Etapa 1 en vivo: DTW=${percent(liveThreshold)}% | " +
                            "Voz en Etapa 1=${if (stage1Voice) "activada" else "desactivada"}"
                    )
                }

                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastRevisionCheckMs >= 1000L) {
                    lastRevisionCheckMs = nowMs
                    val currentRevision = GrammarRevision.current(applicationContext)
                    if (reloadRequested.getAndSet(false) || currentRevision != loadedRevision) {
                        loadedRevision = currentRevision
                        val snapshot = loadGrammarSnapshot()
                        applySnapshot(snapshot)
                        Log.d(LOG_TAG, "Gramática de Etapa 2 actualizada: ${snapshot.grammarJson}")
                    }
                }

                val read = record.read(chunk, 0, chunk.size)
                if (read < 0) {
                    if (stopRequested.get() || !sessionActive) return Stage1Result.STOP
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
                if (read == 0) continue

                pcmRing.append(chunk, read)

                val work = ShortArray(leftover.size + read)
                System.arraycopy(leftover, 0, work, 0, leftover.size)
                System.arraycopy(chunk, 0, work, leftover.size, read)
                var start = 0
                while (start + AudioKeywordMatcher.FRAME_SIZE <= work.size) {
                    frameRing.addLast(AudioKeywordMatcher.computeFrame(work, start))
                    if (frameRing.size > MAX_RING_FRAMES) frameRing.removeFirst()
                    start += AudioKeywordMatcher.HOP_SIZE
                }
                leftover = if (start < work.size) {
                    work.copyOfRange(start, work.size)
                } else {
                    ShortArray(0)
                }

                val now = SystemClock.elapsedRealtime()
                if (now - lastRejectedAtMs < WAKE_REJECT_COOLDOWN_MS) continue
                val evaluation = evaluateWakeSimilarity(frameRing, templates)
                if (!evaluation.shouldEvaluate) continue

                val match = evaluation.match
                val dtwPercent = percent(match.bestScore)
                val dtwThreshold = KeywordTemplateRepository.wakeDtwThreshold(appContext)
                val thresholdPercent = percent(dtwThreshold)

                if (match.rejectedByDuration) {
                    publishDiagnostic(
                        "Etapa 1 | Rechazado duración (tramas: ${match.candidateFrames})"
                    )
                    continue
                }
                if (match.bestScore < dtwThreshold) {
                    publishDiagnostic(
                        "Etapa 1 | Rechazado DTW: $dtwPercent% < $thresholdPercent% " +
                            "(tramas: ${match.candidateFrames})"
                    )
                    continue
                }

                val voiceCheck = if (KeywordTemplateRepository.isVoiceKeyOnStage1(appContext)) {
                    verifyWakeSpeaker(pcmRing, frameRing, model, speakerModel)
                } else {
                    WakeVoiceCheck(
                        checked = false,
                        passed = true,
                        similarity = 0f,
                        threshold = 0f
                    )
                }
                if (!voiceCheck.passed) {
                    val voicePercent = percent(voiceCheck.similarity)
                    val voiceThresholdPercent = percent(voiceCheck.threshold)
                    publishDiagnostic(
                        "Etapa 1 | Rechazado voz: $voicePercent% < $voiceThresholdPercent% " +
                            "(DTW: $dtwPercent%)",
                        force = true
                    )
                    // Evitar reevaluar el mismo audio durante un breve periodo.
                    lastRejectedAtMs = SystemClock.elapsedRealtime()
                    frameRing.clear()
                    pcmRing.clear()
                    leftover = ShortArray(0)
                    continue
                }

                val voiceLabel = if (voiceCheck.checked) {
                    "${percent(voiceCheck.similarity)}%"
                } else {
                    "no exigida"
                }
                publishDiagnostic(
                    "Etapa 1 | ACEPTADO | DTW: $dtwPercent% (≥ $thresholdPercent%) | " +
                        "Voz: $voiceLabel",
                    force = true
                )
                return Stage1Result.WAKE
            }
        } finally {
            KeywordTemplateRepository.unregisterChangeListener(appContext, configListener)
        }
        return Stage1Result.STOP
    }

    private fun evaluateWakeSimilarity(
        frameRing: ArrayDeque<AudioFeatureFrame>,
        templates: List<List<FloatArray>>
    ): WakeAcousticEvaluation {
        val empty = WakeAcousticEvaluation(
            shouldEvaluate = false,
            match = KeywordMatchResult(0f, -1, 0, false)
        )
        if (frameRing.size < 12 || templates.isEmpty()) return empty
        val snapshot = frameRing.toList()
        var maxEnergy = 0f
        for (frame in snapshot) if (frame.energy > maxEnergy) maxEnergy = frame.energy
        if (maxEnergy < 4f) return empty
        val threshold = maxEnergy * AudioKeywordMatcher.TRIM_ENERGY_RATIO
        var lastActiveIndex = -1
        for (index in snapshot.indices) {
            if (snapshot[index].energy >= threshold) lastActiveIndex = index
        }
        // Solo evaluar si hubo voz reciente en los últimos ~450 ms.
        if (lastActiveIndex < 0 || lastActiveIndex < snapshot.lastIndex - 45) return empty
        val active = AudioKeywordMatcher.trimAndNormalize(snapshot, MAX_MATCH_FRAMES)
        if (active == null) {
            return WakeAcousticEvaluation(
                shouldEvaluate = true,
                match = KeywordMatchResult(
                    bestScore = 0f,
                    bestTemplateIndex = -1,
                    candidateFrames = snapshot.size,
                    rejectedByDuration = true
                )
            )
        }
        return WakeAcousticEvaluation(
            shouldEvaluate = true,
            match = AudioKeywordMatcher.bestTemplateSimilarity(active, templates)
        )
    }

    private fun verifyWakeSpeaker(
        pcmRing: ShortRingBuffer,
        frameRing: ArrayDeque<AudioFeatureFrame>,
        model: Model,
        speakerModel: org.vosk.SpeakerModel?
    ): WakeVoiceCheck {
        val appContext = applicationContext
        if (!VoiceKeyRepository.isEnabled(appContext)) {
            return WakeVoiceCheck(false, true, 0f, 0f)
        }
        val references = VoiceKeyRepository.loadVectors(appContext)
        if (references.isEmpty()) {
            return WakeVoiceCheck(false, true, 0f, 0f)
        }
        // Umbral permisivo de Etapa 1: como máximo 0.30 y 65 % del umbral normal.
        val threshold = (VoiceKeyRepository.threshold(appContext) * 0.65f)
            .coerceAtMost(0.30f)
        if (speakerModel == null) {
            Log.w(WAKE_LOG_TAG, "Llave de voz activa pero SpeakerModel no disponible; se rechaza")
            return WakeVoiceCheck(true, false, 0f, threshold)
        }
        val active = AudioKeywordMatcher.trimAndNormalize(frameRing.toList(), MAX_MATCH_FRAMES)
        val durationSamples = if (active != null) {
            active.size * AudioKeywordMatcher.HOP_SIZE +
                AudioKeywordMatcher.FRAME_SIZE + 1600
        } else {
            SAMPLE_RATE
        }
        val sampleCount = durationSamples.coerceAtMost(pcmRing.size())
        if (sampleCount < 1600) {
            return WakeVoiceCheck(true, false, 0f, threshold)
        }
        val pcm = pcmRing.copyLast(sampleCount)
        val spk = SpeakerModelHolder.extractSpkVector(appContext, model, pcm, pcm.size)
        if (spk == null || spk.isEmpty()) {
            return WakeVoiceCheck(true, false, 0f, threshold)
        }
        val similarity = SpeakerKeyMath.maxCosineSimilarity(spk, references)
        return WakeVoiceCheck(
            checked = true,
            passed = similarity >= threshold,
            similarity = similarity,
            threshold = threshold
        )
    }

    // ------------------------------------------------------- Etapa 2: comando

    /** Lee y descarta audio del micrófono durante [WAKE_TO_COMMAND_FLUSH_MS]. */
    private fun discardAudioBeforeCommand(record: AudioRecord) {
        val scratch = ShortArray(CHUNK_SAMPLES)
        val deadline = SystemClock.elapsedRealtime() + WAKE_TO_COMMAND_FLUSH_MS
        while (sessionActive && !stopRequested.get()) {
            val remainingMs = deadline - SystemClock.elapsedRealtime()
            if (remainingMs <= 0L) break
            val want = ((remainingMs * SAMPLE_RATE) / 1000L)
                .toInt()
                .coerceIn(1, scratch.size)
            val read = record.read(scratch, 0, want)
            if (read < 0) {
                if (stopRequested.get() || !sessionActive) break
                throw IllegalStateException("Error al leer el micrófono (código $read).")
            }
        }
    }

    private fun runCommandWindow(
        record: AudioRecord,
        model: Model,
        speakerModel: org.vosk.SpeakerModel?,
        priority: Boolean
    ) {
        lastPartialUiMs = 0L
        lastPartialUiText = ""
        var executed = false
        val grammar = activeGrammarJson.ifBlank { "[\"[unk]\"]" }
        val recognizer = try {
            Recognizer(model, SAMPLE_RATE.toFloat(), grammar).apply {
                if (speakerModel != null) {
                    runCatching { setSpeakerModel(speakerModel) }
                        .onFailure { Log.w(LOG_TAG, "No se pudo activar SpeakerModel en Etapa 2", it) }
                }
            }
        } catch (t: Throwable) {
            Log.e(LOG_TAG, "No se pudo crear Recognizer de Etapa 2", t)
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
                    if (processStage2Result(resultJson, priority)) {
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
            Log.d(LOG_TAG, "Etapa 2 finalizada (comandoEjecutado=$executed, prioridad=$priority)")
        } finally {
            runCatching { recognizer.close() }
            if (priority) {
                endPriorityPushToTalk(executed)
            }
        }
    }

    private fun processStage2Result(json: String, priority: Boolean): Boolean {
        val appContext = applicationContext
        val rawText = parseTextField(json, "text")
        // Filtro duro de voz ANTES de evaluar texto/comandos.
        val voiceKeyActive = VoiceKeyRepository.isEnabled(appContext)
        val storedVectors = if (voiceKeyActive) {
            VoiceKeyRepository.loadVectors(appContext)
        } else {
            emptyList()
        }
        var similarityPercent: Int? = null
        var shortClipWithoutSpk = false
        if (voiceKeyActive && storedVectors.isNotEmpty()) {
            val speakerVector = parseSpeakerVector(json)
            if (speakerVector == null || speakerVector.isEmpty()) {
                // Vosk/vosk-model-spk-0.4 no devuelve vector spk en clips de
                // una sola palabra corta («enciende», «pausa», «captura»).
                // No se descarta: más abajo solo se acepta si el texto
                // coincide exactamente con un comando válido de activeLookup.
                shortClipWithoutSpk = true
            } else {
                val similarity = SpeakerKeyMath.maxCosineSimilarity(speakerVector, storedVectors)
                val threshold = VoiceKeyRepository.threshold(appContext)
                if (similarity < threshold) {
                    val diagnostic =
                        "Etapa 2 | Rechazado por voz: ${percent(similarity)}% < " +
                            "${percent(threshold)}% | «$rawText»"
                    Log.d(WAKE_LOG_TAG, diagnostic)
                    VoiceStateStore.setWakeDiagnostic(diagnostic)
                    return false
                }
                similarityPercent = percent(similarity)
                Log.d(
                    LOG_TAG,
                    "Etapa 2: voz verificada (maxSim=$similarity, umbral=$threshold, $similarityPercent%)"
                )
            }
        }

        if (rawText.isEmpty()) return false
        val normalized = TextNormalizer.normalizePhrase(rawText)
        if (normalized.isEmpty() ||
            normalized == "unk" ||
            rawText.contains("[unk]", ignoreCase = true)
        ) {
            return false
        }

        VoiceStateStore.setLastPhrase(rawText)
        VoiceStateStore.setVoiceSimilarity(similarityPercent)

        val words = normalized.split(' ').filter { it.isNotEmpty() }
        var lookupText = normalized
        var droppedLeadingWord: String? = null
        var command = if (words.size > activeMaxCommandWords) {
            null
        } else {
            activeLookup[normalized]
        }
        // Filtro anti-basura inicial: solo se recorta la primera palabra si
        // es el ruido residual conocido («avisa») o una interjección suelta,
        // nunca en cualquier frase de 2 o más palabras.
        if (command == null && words.size >= 2 && words.first() in LEADING_NOISE_WORDS) {
            val trimmedText = words.drop(1).joinToString(" ")
            if (trimmedText.isNotEmpty() && words.size - 1 <= activeMaxCommandWords) {
                val trimmedCommand = activeLookup[trimmedText]
                if (trimmedCommand != null) {
                    command = trimmedCommand
                    droppedLeadingWord = words.first()
                    lookupText = trimmedText
                }
            }
        }
        if (command == null) {
            if (shortClipWithoutSpk) {
                val diagnostic = "Etapa 2 | Sin vector de voz (clip corto) | «$rawText»"
                Log.d(WAKE_LOG_TAG, diagnostic)
                VoiceStateStore.setWakeDiagnostic(diagnostic)
            }
            Log.d(LOG_TAG, "Etapa 2: texto sin comando exacto: «$normalized»")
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
            Log.d(LOG_TAG, "Etapa 2: comando ignorado por multimedia activa")
            return false
        }

        val now = SystemClock.elapsedRealtime()
        if (lastExecutionTimeMs > 0L && now - lastExecutionTimeMs < GLOBAL_COOLDOWN_MS) {
            Log.d(LOG_TAG, "Etapa 2: comando ignorado por anti-rebote global")
            return false
        }
        val lastExecution = lastExecutionByAction[command.action]
        if (lastExecution != null && now - lastExecution < COOLDOWN_MS) {
            Log.d(TAG, "Comando ignorado por enfriamiento de ${COOLDOWN_MS} ms: ${command.action}")
            return false
        }

        lastExecutionTimeMs = now
        lastExecutionByAction[command.action] = now
        VoiceStateStore.setNoMatchMessage("")

        if (droppedLeadingWord != null) {
            val diagnostic =
                "Etapa 2 | Limpiado '$droppedLeadingWord' → ejecutó '$lookupText'"
            Log.i(WAKE_LOG_TAG, diagnostic)
            VoiceStateStore.setWakeDiagnostic(diagnostic)
        } else if (shortClipWithoutSpk) {
            val diagnostic = "Etapa 2 | Aceptado (clip corto sin spk) | «$rawText»"
            Log.i(WAKE_LOG_TAG, diagnostic)
            VoiceStateStore.setWakeDiagnostic(diagnostic)
        }

        val aliasDescription = activeAliasDescriptions[lookupText].orEmpty()
        if (aliasDescription.isNotBlank()) {
            Log.d(LOG_TAG, "Alias aplicado: $aliasDescription (reconocido=«$lookupText»)")
        }
        VoiceStateStore.setAliasMatch(aliasDescription)
        val feedback = commandExecutor?.execute(command) ?: "El servicio se está deteniendo."
        val voiceNotice = similarityPercent?.let { "Voz verificada (similitud: $it%)" }
        if (voiceNotice != null) {
            VoiceStateStore.setNoMatchMessage(voiceNotice)
            VoiceStateStore.setActionFeedback("$feedback · $voiceNotice")
        } else {
            VoiceStateStore.setActionFeedback(feedback)
        }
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
        // Gramática de Etapa 2: comandos reales + alias del diccionario de jerga.
        // Sin prefijo de wake word porque la palabra clave se detecta en Etapa 1.
        val grammarJson = buildGrammarFromLookup(lookup, "")
        val stats = GrammarStats(
            phraseCount = lookup.size,
            aliasCount = countSlangAliases(slangEntries)
        )
        return GrammarSnapshot(
            commands = commands,
            slangEntries = slangEntries,
            lookup = lookup,
            grammarJson = grammarJson,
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
        VoiceStateStore.setActiveGrammar(snapshot.grammarJson, snapshot.stats, false)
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
        private const val CHANNEL_ID = "asistvoz_listening"
        private const val NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = AudioKeywordMatcher.SAMPLE_RATE
        private const val CHUNK_SAMPLES = 1600 // 100 ms a 16 kHz
        private const val MAX_RING_FRAMES = 200
        private const val MAX_MATCH_FRAMES = 190
        private const val COMMAND_WINDOW_MS = 5000L
        private const val WAKE_TO_COMMAND_FLUSH_MS = 200L
        private const val WAKE_REJECT_COOLDOWN_MS = 350L
        private const val WAKE_DIAG_INTERVAL_MS = 250L
        private const val COOLDOWN_MS = 800L
        private const val GLOBAL_COOLDOWN_MS = 600L
        private const val VIBRATE_MS = 50L
        private const val PARTIAL_UI_INTERVAL_MS = 250L
        private val LEADING_NOISE_WORDS = setOf(
            "avisa", "eh", "ah", "oh", "um", "mmm", "em", "amm",
            "jarvis", "yarvis", "yarbis"
        )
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
