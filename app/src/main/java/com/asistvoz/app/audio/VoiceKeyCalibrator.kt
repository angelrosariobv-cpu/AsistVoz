package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.asistvoz.app.data.SpeakerKeyMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max

/**
 * Grabación de calibración de la Llave de voz: captura durante ~20 s el vector
 * x-vector (`spk`) que devuelve el Recognizer con SpeakerModel en cada
 * resultado, promedia todas las muestras válidas y devuelve el vector
 * resultante normalizado.
 *
 * Requiere que el servicio de escucha esté detenido (el micrófono es exclusivo).
 */
object VoiceKeyCalibrator {

    private const val SAMPLE_RATE = 16000

    suspend fun capture(
        context: Context,
        durationMs: Long = 20_000L,
        stopRequested: () -> Boolean = { false },
        onProgress: (progress: Float, secondsLeft: Int, samples: Int) -> Unit = { _, _, _ -> }
    ): FloatArray = withContext(Dispatchers.IO) {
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

            onProgress(0f, ceil(durationMs / 1000.0).toInt(), 0)

            val buffer = ShortArray(2048)
            val startedAt = SystemClock.elapsedRealtime()
            var lastProgress = 0f
            var lastSampleCount = 0

            while (isActive) {
                val elapsed = SystemClock.elapsedRealtime() - startedAt
                val remaining = durationMs - elapsed
                if (remaining <= 0L || stopRequested()) break

                val read = record.read(buffer, 0, buffer.size)
                if (read < 0) {
                    throw IllegalStateException("Error al leer el micrófono (código $read).")
                }
                if (read == 0) continue

                if (recognizer.acceptWaveForm(buffer, read)) {
                    parseSpeakerVector(recognizer.result)?.let { validSamples.add(it) }
                }

                val progress = (SystemClock.elapsedRealtime() - startedAt)
                    .toFloat()
                    .div(durationMs.toFloat())
                    .coerceIn(0f, 1f)
                if (progress - lastProgress >= 0.005f || validSamples.size != lastSampleCount) {
                    lastProgress = progress
                    lastSampleCount = validSamples.size
                    val left = ceil(remaining.coerceAtLeast(0L) / 1000.0).toInt()
                    onProgress(progress, left, validSamples.size)
                }
            }

            if (!isActive) return@withContext FloatArray(0)

            parseSpeakerVector(recognizer.finalResult)?.let { validSamples.add(it) }
            onProgress(1f, 0, validSamples.size)

            SpeakerKeyMath.averageAndNormalize(validSamples)
                ?: throw IllegalStateException(
                    "No se capturaron muestras de voz suficientes. Habla claro y con pausas durante los 20 s."
                )
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { recognizer?.close() }
            runCatching { model?.close() }
            // SpeakerModel es compartido por SpeakerModelHolder: no se cierra aquí.
        }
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
}
