package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.asistvoz.app.data.SpeakerKeyMath
import com.asistvoz.app.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

data class VoiceKeyProgress(
    val textIndex: Int,
    val repetitionIndex: Int,
    val text: String,
    val progress: Float,
    val secondsLeft: Int,
    val samples: Int,
    val wordsRead: Int,
    val totalWords: Int
)

data class VoiceKeyCalibrationResult(
    val centroids: List<FloatArray>,
    val globalVector: FloatArray,
    val totalSamples: Int,
    val textsCalibrated: Int
)

/**
 * Calibración guiada de la Llave de voz: 3 textos fonéticamente variados ×
 * 2 repeticiones (6 pasadas). Ilumina las palabras reconocidas en cada pasada
 * y captura los vectores x-vector (`spk`) de Vosk con SpeakerModel.
 *
 * Mejoras anti-caída:
 * - Descarta vectores vacíos y segmentos con menos de 3 palabras o duración
 *   de voz demasiado corta.
 * - Guarda un centroide normalizado por cada texto (3 en total) además del
 *   promedio global, para validar luego con la máxima similitud coseno.
 *
 * Requiere que el servicio de escucha esté detenido (micrófono exclusivo).
 */
object VoiceKeyCalibrator {

    private const val SAMPLE_RATE = 16000
    const val REPETITIONS_PER_TEXT = 2
    const val PASS_MAX_DURATION_MS = 30_000L
    private const val MIN_WORDS_PER_SEGMENT = 3
    private const val MIN_SEGMENT_DURATION_MS = 900L
    private const val MATCH_LOOKAHEAD = 2

    const val TEXT_1 =
        "Jarvis, enciende la linterna, abre WhatsApp y pon música mientras reviso mis mensajes importantes. " +
            "Sube el volumen, toma una captura de pantalla y cuéntame cinco minutos antes de bajar la lista de videos."

    const val TEXT_2 =
        "Cuando estoy en casa o camino por la calle, prefiero controlar el teléfono con mi propia voz " +
            "para ahorrar tiempo, escuchar canciones favoritas y responder rápido sin tocar la pantalla."

    const val TEXT_3 =
        "Necesito revisar el reloj, activar el temporizador, bloquear el sistema cuando termine y mantener " +
            "el asistente preparado para cualquier orden precisa en silencio o con música de fondo."

    val CALIBRATION_TEXTS: List<String> = listOf(TEXT_1, TEXT_2, TEXT_3)

    suspend fun capture(
        context: Context,
        passMaxDurationMs: Long = PASS_MAX_DURATION_MS,
        stopRequested: () -> Boolean = { false },
        onProgress: (VoiceKeyProgress) -> Unit = {}
    ): VoiceKeyCalibrationResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!ModelInstaller.isModelReady(appContext)) {
            throw IOException(
                "El modelo de voz o el modelo de locutor aún no están listos. " +
                    "Espera a que termine la carga."
            )
        }

        val normalizedTexts = CALIBRATION_TEXTS.map { normalizeTokens(it) }
        val textSamples = List(CALIBRATION_TEXTS.size) { ArrayList<FloatArray>() }
        val allValidSamples = ArrayList<FloatArray>()

        var model: Model? = null
        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null

        try {
            model = Model(ModelInstaller.modelDir(appContext).absolutePath)
            val speakerModel = SpeakerModelHolder.get(appContext)
            recognizer = Recognizer(model, SAMPLE_RATE.toFloat()).apply {
                setSpeakerModel(speakerModel)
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
            recorder = record
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("No se pudo inicializar el micrófono.")
            }
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("El micrófono no pudo iniciar la grabación.")
            }

            val buffer = ShortArray(2048)

            for (textIndex in CALIBRATION_TEXTS.indices) {
                val rawText = CALIBRATION_TEXTS[textIndex]
                val guide = normalizedTexts[textIndex]
                val totalWords = guide.size

                for (repetition in 1..REPETITIONS_PER_TEXT) {
                    if (!isActive || stopRequested()) {
                        return@withContext emptyResult()
                    }

                    var litWords = 0
                    var previewWords = 0
                    var framesSinceResult = 0L
                    var lastReportedWords = -1
                    var lastReportedSecond = -1
                    val passStartedAt = SystemClock.elapsedRealtime()

                    val totalSeconds = ceil(passMaxDurationMs / 1000.0).toInt().coerceAtLeast(1)
                    onProgress(
                        VoiceKeyProgress(
                            textIndex = textIndex + 1,
                            repetitionIndex = repetition,
                            text = rawText,
                            progress = 0f,
                            secondsLeft = totalSeconds,
                            samples = allValidSamples.size,
                            wordsRead = 0,
                            totalWords = totalWords
                        )
                    )

                    while (isActive) {
                        val elapsed = SystemClock.elapsedRealtime() - passStartedAt
                        val remaining = passMaxDurationMs - elapsed
                        if (remaining <= 0L || stopRequested()) break

                        val read = record.read(buffer, 0, buffer.size)
                        if (read < 0) {
                            throw IllegalStateException("Error al leer el micrófono (código $read).")
                        }
                        if (read == 0) continue
                        framesSinceResult += read

                        if (recognizer.acceptWaveForm(buffer, read)) {
                            val resultJson = recognizer.result
                            val resultText = parseText(resultJson, "text")
                            val durationMs = framesSinceResult * 1000L / SAMPLE_RATE
                            framesSinceResult = 0L
                            collectValidSample(
                                resultJson = resultJson,
                                wordCount = countWords(resultText),
                                durationMs = durationMs,
                                target = textSamples[textIndex],
                                all = allValidSamples
                            )
                            if (resultText.isNotBlank()) {
                                litWords = advanceGuideMatch(
                                    guide = guide,
                                    start = litWords,
                                    spoken = normalizeTokens(resultText)
                                )
                                previewWords = maxOf(previewWords, litWords)
                            }
                        } else {
                            val partialText = parseText(recognizer.partialResult, "partial")
                            if (partialText.isNotBlank()) {
                                previewWords = maxOf(
                                    previewWords,
                                    advanceGuideMatch(
                                        guide = guide,
                                        start = litWords,
                                        spoken = normalizeTokens(partialText)
                                    )
                                )
                            }
                        }

                        val wordsReadUi = maxOf(litWords, previewWords).coerceIn(0, totalWords)
                        val elapsedNow = SystemClock.elapsedRealtime() - passStartedAt
                        val secondsLeft = ceil(
                            (passMaxDurationMs - elapsedNow).coerceAtLeast(0L) / 1000.0
                        ).toInt()
                        if (wordsReadUi != lastReportedWords || secondsLeft != lastReportedSecond) {
                            lastReportedWords = wordsReadUi
                            lastReportedSecond = secondsLeft
                            onProgress(
                                VoiceKeyProgress(
                                    textIndex = textIndex + 1,
                                    repetitionIndex = repetition,
                                    text = rawText,
                                    progress = wordsReadUi.toFloat() / totalWords.toFloat(),
                                    secondsLeft = secondsLeft,
                                    samples = allValidSamples.size,
                                    wordsRead = wordsReadUi,
                                    totalWords = totalWords
                                )
                            )
                        }
                        if (wordsReadUi >= totalWords) break
                    }

                    if (!isActive) {
                        return@withContext emptyResult()
                    }

                    // Cierra la última frase de la pasada para capturar su spk.
                    val finalJson = recognizer.finalResult
                    val finalText = parseText(finalJson, "text")
                    val finalDurationMs = framesSinceResult * 1000L / SAMPLE_RATE
                    framesSinceResult = 0L
                    collectValidSample(
                        resultJson = finalJson,
                        wordCount = countWords(finalText),
                        durationMs = finalDurationMs,
                        target = textSamples[textIndex],
                        all = allValidSamples
                    )
                    if (finalText.isNotBlank()) {
                        litWords = advanceGuideMatch(
                            guide = guide,
                            start = litWords,
                            spoken = normalizeTokens(finalText)
                        )
                        previewWords = maxOf(previewWords, litWords)
                    }
                    // Limpia el estado del Recognizer para la siguiente pasada.
                    recognizer.reset()
                }
            }

            val centroids = ArrayList<FloatArray>()
            for (textIndex in CALIBRATION_TEXTS.indices) {
                val centroid = SpeakerKeyMath.averageAndNormalize(textSamples[textIndex])
                if (centroid == null || centroid.isEmpty()) {
                    throw IllegalStateException(
                        "No se capturaron muestras de voz válidas en el Texto ${textIndex + 1}. " +
                            "Repite la calibración leyendo con voz clara y completa."
                    )
                }
                centroids.add(centroid)
            }

            val global = SpeakerKeyMath.averageAndNormalize(allValidSamples)
                ?: throw IllegalStateException(
                    "No se capturaron muestras de voz suficientes. Repite la calibración con voz clara."
                )

            VoiceKeyCalibrationResult(
                centroids = centroids,
                globalVector = global,
                totalSamples = allValidSamples.size,
                textsCalibrated = centroids.size
            )
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
            // SpeakerModel es compartido por SpeakerModelHolder: no se cierra aquí.
        }
    }

    private fun emptyResult(): VoiceKeyCalibrationResult =
        VoiceKeyCalibrationResult(
            centroids = emptyList(),
            globalVector = FloatArray(0),
            totalSamples = 0,
            textsCalibrated = 0
        )

    private fun collectValidSample(
        resultJson: String,
        wordCount: Int,
        durationMs: Long,
        target: MutableList<FloatArray>,
        all: MutableList<FloatArray>
    ) {
        if (wordCount < MIN_WORDS_PER_SEGMENT) return
        if (durationMs < MIN_SEGMENT_DURATION_MS) return
        val vector = parseSpeakerVector(resultJson) ?: return
        if (vector.isEmpty()) return
        target.add(vector)
        all.add(vector)
    }

    private fun countWords(text: String): Int = normalizeTokens(text).size

    private fun normalizeTokens(text: String): List<String> =
        TextNormalizer.normalizePhrase(text)
            .split(' ')
            .filter { it.isNotEmpty() }

    /**
     * Avanza el cursor de palabras del texto guía según las palabras habladas,
     * en orden secuencial y con un margen de hasta [MATCH_LOOKAHEAD] palabras
     * saltadas por posibles errores de Vosk.
     */
    private fun advanceGuideMatch(
        guide: List<String>,
        start: Int,
        spoken: List<String>
    ): Int {
        var cursor = start.coerceIn(0, guide.size)
        for (token in spoken) {
            if (token.isEmpty()) continue
            var found = -1
            val limit = minOf(guide.lastIndex, cursor + MATCH_LOOKAHEAD)
            for (index in cursor..limit) {
                if (index in guide.indices && tokensSimilar(token, guide[index])) {
                    found = index
                    break
                }
            }
            if (found >= 0) cursor = found + 1
        }
        return cursor
    }

    private fun tokensSimilar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length < 4 || b.length < 4) return false
        if (abs(a.length - b.length) > 1) return false
        return levenshteinAtMostOne(a, b)
    }

    private fun levenshteinAtMostOne(a: String, b: String): Boolean {
        if (a.length == b.length) {
            var differences = 0
            for (i in a.indices) {
                if (a[i] != b[i]) {
                    differences++
                    if (differences > 1) return false
                }
            }
            return true
        }
        val longer = if (a.length > b.length) a else b
        val shorter = if (a.length > b.length) b else a
        if (longer.length - shorter.length != 1) return false
        var i = 0
        var j = 0
        var skipped = false
        while (i < longer.length && j < shorter.length) {
            if (longer[i] == shorter[j]) {
                i++
                j++
            } else {
                if (skipped) return false
                skipped = true
                i++
            }
        }
        return true
    }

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

    private fun parseText(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "") }.getOrDefault("").trim()
}
