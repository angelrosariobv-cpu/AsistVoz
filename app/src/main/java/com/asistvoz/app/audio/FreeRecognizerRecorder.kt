package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.asistvoz.app.data.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.IOException
import kotlin.math.max

/**
 * Captura libre de ~3 segundos con Vosk SIN gramática restringida.
 *
 * Sirve para descubrir cómo transcribe Vosk una pronunciación concreta y
 * añadir esa transcripción como alias fonético en el diccionario de jerga.
 * El servicio de escucha debe estar detenido antes de llamar a [capture],
 * porque el micrófono no se puede compartir.
 */
object FreeRecognizerRecorder {

    private const val SAMPLE_RATE = 16000

    suspend fun capture(
        context: Context,
        durationMs: Long = 2000L,
        stopRequested: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val modelDir = ModelInstaller.modelDir(appContext)
        if (!ModelInstaller.isModelReady(appContext)) {
            throw IOException("El modelo de voz aún no está listo. Espera a que termine de cargarse.")
        }

        var model: Model? = null
        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null

        try {
            model = Model(modelDir.absolutePath)
            // Sin tercer argumento: reconocimiento en modo libre, sin gramática.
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

            notifyProgress(onProgress, 0f)

            val samples = ShortArray(2048)
            val parts = ArrayList<String>()
            val startedAt = SystemClock.elapsedRealtime()
            var lastProgress = 0f

            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                if (elapsed >= durationMs || stopRequested()) break

                val read = record.read(samples, 0, samples.size)
                if (read < 0) {
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
                if (read == 0) continue

                if (recognizer.acceptWaveForm(samples, read)) {
                    val text = parseText(recognizer.result, "text")
                    if (text.isNotBlank()) parts.add(text)
                }

                val progress = ((SystemClock.elapsedRealtime() - startedAt).toFloat() / durationMs)
                    .coerceIn(0f, 1f)
                if (progress - lastProgress >= 0.02f) {
                    lastProgress = progress
                    notifyProgress(onProgress, progress)
                }
            }

            if (!isActive) return@withContext ""

            val finalText = parseText(recognizer.finalResult, "text")
            if (finalText.isNotBlank()) parts.add(finalText)
            notifyProgress(onProgress, 1f)

            val raw = parts.joinToString(" ").trim()
            val normalized = collapseRepeatedTokens(TextNormalizer.normalizePhrase(raw))
            // "[unk]" se normaliza a "unk": no es un alias fonético útil.
            if (normalized == "unk") "" else normalized
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
        }
    }

    private suspend fun notifyProgress(onProgress: (Float) -> Unit, value: Float) {
        withContext(Dispatchers.Main.immediate) {
            onProgress(value)
        }
    }

    private fun parseText(json: String, key: String): String =
        runCatching { JSONObject(json).optString(key, "").trim() }.getOrDefault("")

    /** Evita transcripciones como «chueco chueco chueco» al repetir palabras seguidas. */
    private fun collapseRepeatedTokens(text: String): String {
        if (text.isBlank()) return ""
        val result = ArrayList<String>()
        for (token in text.split(' ')) {
            if (token.isBlank()) continue
            if (result.lastOrNull() == token) continue
            result.add(token)
        }
        return result.joinToString(" ")
    }
}
