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

data class VoiceKeyCalibrationResult(
    val vector: FloatArray,
    val wordsRead: Int,
    val totalWords: Int,
    val samples: Int
)

/**
 * Calibración guiada de la Llave de voz (teleprompter tipo karaoke):
 * - Lee un texto fonéticamente variado durante un máximo de 30 s.
 * - Compara en orden secuencial las palabras reconocidas por onPartialResult
 *   y onResult con las del texto guía, con un pequeño margen de tolerancia,
 *   para iluminar las palabras ya pronunciadas.
 * - Captura los vectores x-vector (`spk`) de cada resultado y, si se completó
 *   el texto o se alcanzó al menos el 60 % al agotarse los 30 s, promedia y
 *   normaliza las muestras válidas.
 *
 * Requiere que el servicio de escucha esté detenido (micrófono exclusivo).
 */
object VoiceKeyCalibrator {

    private const val SAMPLE_RATE = 16000
    const val GUIDE_TEXT =
        "Jarvis, enciende la linterna, abre WhatsApp y pon música mientras reviso mis mensajes. " +
            "Sube el volumen, toma una captura de pantalla y cuéntame cinco minutos antes de bajar la lista de videos."
    const val MAX_DURATION_MS = 30_000L
    private const val MIN_WORD_RATIO_TO_SAVE = 0.60f
    private const val MATCH_LOOKAHEAD = 2

    suspend fun capture(
        context: Context,
        maxDurationMs: Long = MAX_DURATION_MS,
        stopRequested: () -> Boolean = { false },
        onProgress: (
            progress: Float,
            secondsLeft: Int,
            samples: Int,
            wordsRead: Int,
            totalWords: Int
        ) -> Unit = { _, _, _, _, _ -> }
    ): VoiceKeyCalibrationResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!ModelInstaller.isModelReady(appContext)) {
            throw IOException(
                "El modelo de voz o el modelo de locutor aún no están listos. " +
                    "Espera a que termine la carga."
            )
        }

        val guideWords = GUIDE_TEXT.split(Regex("\\s+")).filter { it.isNotBlank() }
        val guideNormalized = guideWords.map { TextNormalizer.normalizePhrase(it) }
        val totalWords = guideWords.size

        var model: Model? = null
        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null
        val validSamples = ArrayList<FloatArray>()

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

            val totalSeconds = ceil(maxDurationMs / 1000.0).toInt().coerceAtLeast(1)
            onProgress(0f, totalSeconds, 0, 0, totalWords)

            val buffer = ShortArray(2048)
            val startedAt = SystemClock.elapsedRealtime()
            var litWords = 0
            var previewWords = 0
            var lastReportedWords = -1
            var lastReportedSecond = -1

            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                val remaining = maxDurationMs - elapsed
                if (remaining <= 0L || stopRequested()) break
                if (previewWords >= totalWords) break

                val read = record.read(buffer, 0, buffer.size)
                if (read < 0) {
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
                if (read == 0) continue

                if (recognizer.acceptWaveForm(buffer, read)) {
                    val resultJson = recognizer.result
                    parseSpeakerVector(resultJson)?.let { validSamples.add(it) }
                    val resultText = parseText(resultJson, "text")
                    if (resultText.isNotBlank()) {
                        litWords = advanceGuideMatch(
                            guide = guideNormalized,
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
                                guide = guideNormalized,
                                start = litWords,
                                spoken = normalizeTokens(partialText)
                            )
                        )
                    }
                }

                val wordsReadUi = maxOf(litWords, previewWords).coerceIn(0, totalWords)
                val elapsedNow = SystemClock.elapsedRealtime() - startedAt
                val secondsLeft = ceil(
                    (maxDurationMs - elapsedNow).coerceAtLeast(0L) / 1000.0
                ).toInt()
                if (wordsReadUi != lastReportedWords || secondsLeft != lastReportedSecond) {
                    lastReportedWords = wordsReadUi
                    lastReportedSecond = secondsLeft
                    onProgress(
                        wordsReadUi.toFloat() / totalWords.toFloat(),
                        secondsLeft,
                        validSamples.size,
                        wordsReadUi,
                        totalWords
                    )
                }
                if (wordsReadUi >= totalWords) break
            }

            if (!isActive) {
                return@withContext VoiceKeyCalibrationResult(
                    vector = FloatArray(0),
                    wordsRead = litWords,
                    totalWords = totalWords,
                    samples = validSamples.size
                )
            }

            // Cierra la última frase para capturar su vector spk y su texto.
            val finalJson = recognizer.finalResult
            parseSpeakerVector(finalJson)?.let { validSamples.add(it) }
            val finalText = parseText(finalJson, "text")
            if (finalText.isNotBlank()) {
                litWords = advanceGuideMatch(
                    guide = guideNormalized,
                    start = litWords,
                    spoken = normalizeTokens(finalText)
                )
                previewWords = maxOf(previewWords, litWords)
            }

            val wordsRead = maxOf(litWords, previewWords).coerceIn(0, totalWords)
            val ratio = if (totalWords > 0) wordsRead.toFloat() / totalWords else 0f
            onProgress(ratio, 0, validSamples.size, wordsRead, totalWords)

            if (ratio < MIN_WORD_RATIO_TO_SAVE) {
                throw IllegalStateException(
                    "Lectura insuficiente: leíste $wordsRead de $totalWords palabras. " +
                        "Repite la lectura más claro y completa para no guardar una huella deficiente."
                )
            }

            val normalized = SpeakerKeyMath.averageAndNormalize(validSamples)
                ?: throw IllegalStateException(
                    "No se capturaron muestras de voz suficientes. Repite la lectura con voz clara."
                )
            VoiceKeyCalibrationResult(
                vector = normalized,
                wordsRead = wordsRead,
                totalWords = totalWords,
                samples = validSamples.size
            )
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
            // SpeakerModel es compartido por SpeakerModelHolder: no se cierra aquí.
        }
    }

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
