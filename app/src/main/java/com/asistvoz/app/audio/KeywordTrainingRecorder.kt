package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.asistvoz.app.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max

/**
 * Entrenamiento guiado de la palabra clave: pide decir la palabra clave
 * (por ejemplo «Jarvis») en varias tomas de ~2,5 s usando Vosk en Modo Libre
 * (sin gramática) y devuelve la transcripción cruda normalizada de cada toma.
 *
 * Requiere que el servicio de escucha esté detenido (micrófono exclusivo).
 */
object KeywordTrainingRecorder {

    private const val SAMPLE_RATE = 16000
    const val DEFAULT_TAKES = 5
    const val TAKE_DURATION_MS = 2500L

    data class Progress(
        val takeIndex: Int,
        val totalTakes: Int,
        val secondsLeft: Int,
        val partialText: String
    )

    suspend fun capture(
        context: Context,
        takeCount: Int = DEFAULT_TAKES,
        takeDurationMs: Long = TAKE_DURATION_MS,
        stopRequested: () -> Boolean = { false },
        onProgress: (Progress) -> Unit = {},
        onCaptured: (String) -> Unit = {}
    ): List<String> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!ModelInstaller.isModelReady(appContext)) {
            throw IOException(
                "El modelo de voz o el modelo de locutor aún no están listos. " +
                    "Espera a que termine la carga."
            )
        }

        var model: Model? = null
        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null
        val captured = ArrayList<String>()

        try {
            model = Model(ModelInstaller.modelDir(appContext).absolutePath)
            // Modo Libre: sin gramática para ver la transcripción cruda real de Vosk.
            recognizer = Recognizer(model, SAMPLE_RATE.toFloat())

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
            val totalSeconds = ceil(takeDurationMs / 1000.0).toInt().coerceAtLeast(1)
            val totalTakes = takeCount.coerceAtLeast(1)

            for (take in 1..totalTakes) {
                if (!isActive || stopRequested()) break

                var partialText = ""
                var resultText = ""
                var lastReportedSecond = -1
                var lastReportedPartial = ""
                val startedAt = SystemClock.elapsedRealtime()
                onProgress(Progress(take, totalTakes, totalSeconds, ""))

                while (isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    val remaining = takeDurationMs - elapsed
                    if (remaining <= 0L || stopRequested()) break

                    val read = record.read(buffer, 0, buffer.size)
                    if (read < 0) {
                        throw IllegalStateException("Error al leer el micrófono (código $read).")
                    }
                    if (read == 0) continue

                    if (recognizer.acceptWaveForm(buffer, read)) {
                        val text = parseText(recognizer.result, "text")
                        if (text.isNotBlank()) resultText = text
                    } else {
                        val partial = parseText(recognizer.partialResult, "partial")
                        if (partial.isNotBlank()) partialText = partial
                    }

                    val elapsedNow = SystemClock.elapsedRealtime() - startedAt
                    val secondsLeft = ceil(
                        (takeDurationMs - elapsedNow).coerceAtLeast(0L) / 1000.0
                    ).toInt()
                    if (secondsLeft != lastReportedSecond || partialText != lastReportedPartial) {
                        lastReportedSecond = secondsLeft
                        lastReportedPartial = partialText
                        onProgress(Progress(take, totalTakes, secondsLeft, partialText))
                    }
                }

                if (!isActive) break

                val finalText = parseText(recognizer.finalResult, "text")
                val raw = when {
                    finalText.isNotBlank() -> finalText
                    resultText.isNotBlank() -> resultText
                    else -> partialText
                }
                val normalized = TextNormalizer.normalizePhrase(raw)
                if (normalized.isNotEmpty() && normalized != "unk") {
                    captured.add(normalized)
                    onCaptured(normalized)
                }
                runCatching { recognizer.reset() }

                if (take < totalTakes && isActive && !stopRequested()) {
                    delay(250L)
                }
            }
            captured
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }
    }

    private fun parseText(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "") }.getOrDefault("").trim()
}
