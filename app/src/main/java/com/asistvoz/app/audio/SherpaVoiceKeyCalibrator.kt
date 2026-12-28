package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max

data class SherpaVoiceCaptureProgress(
    val takeIndex: Int,
    val totalTakes: Int,
    val secondsLeft: Int,
    val phrase: String,
    val captured: Int
)

/**
 * Calibración rápida de la Llave de voz Sherpa-ONNX:
 * - 3 tomas de 2,5 s con AudioRecord 16 kHz mono PCM 16 bits.
 * - Extrae un embedding normalizado por toma con SherpaVoiceKey.
 * - Requiere que el servicio de escucha esté detenido (micrófono exclusivo).
 */
object SherpaVoiceKeyCalibrator {

    private const val SAMPLE_RATE = SherpaVoiceKey.SAMPLE_RATE
    const val DEFAULT_TAKES = 3
    const val TAKE_DURATION_MS = 2500L

    val PHRASES: List<String> = listOf(
        "Jarvis enciende la linterna",
        "Jarvis abre WhatsApp",
        "Jarvis pon música"
    )

    suspend fun capture(
        context: Context,
        onProgress: (SherpaVoiceCaptureProgress) -> Unit = {}
    ): List<FloatArray> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!ModelInstaller.isSpeechModelReady(appContext)) {
            throw IOException(
                "El modelo de voz aún no está listo. Espera a que termine la carga."
            )
        }
        if (!ModelInstaller.isSherpaSpeakerModelReady(appContext)) {
            ModelInstaller.ensureSherpaSpeakerModelExtracted(appContext)
        }

        var recorder: AudioRecord? = null
        try {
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

            val capacity = (TAKE_DURATION_MS * SAMPLE_RATE / 1000L).toInt() + 4096
            val embeddings = ArrayList<FloatArray>()

            for (take in 1..DEFAULT_TAKES) {
                if (!isActive) break
                val phrase = PHRASES[(take - 1) % PHRASES.size]
                val pcm = ShortArray(capacity)
                var sampleCount = 0
                var lastReportedSecond = -1
                val startedAt = SystemClock.elapsedRealtime()

                while (isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    val remaining = TAKE_DURATION_MS - elapsed
                    if (remaining <= 0L || sampleCount >= capacity) break
                    val secondsLeft = ceil(remaining.coerceAtLeast(0L) / 1000.0).toInt()
                    if (secondsLeft != lastReportedSecond) {
                        lastReportedSecond = secondsLeft
                        onProgress(
                            SherpaVoiceCaptureProgress(
                                takeIndex = take,
                                totalTakes = DEFAULT_TAKES,
                                secondsLeft = secondsLeft,
                                phrase = phrase,
                                captured = embeddings.size
                            )
                        )
                    }
                    val room = capacity - sampleCount
                    val read = record.read(pcm, sampleCount, minOf(1024, room))
                    if (read < 0) {
                        throw IllegalStateException("Error al leer el micrófono (código $read).")
                    }
                    if (read == 0) continue
                    sampleCount += read
                }

                if (!isActive) break
                val embedding = SherpaVoiceKey.extractEmbedding(
                    appContext,
                    pcm.copyOf(sampleCount)
                ) ?: throw IllegalStateException(
                    "No se pudo extraer la huella de voz en la toma $take. " +
                        "Acércate al micrófono y repite la grabación."
                )
                embeddings.add(embedding)
                onProgress(
                    SherpaVoiceCaptureProgress(
                        takeIndex = take,
                        totalTakes = DEFAULT_TAKES,
                        secondsLeft = 0,
                        phrase = phrase,
                        captured = embeddings.size
                    )
                )
                if (take < DEFAULT_TAKES && isActive) {
                    delay(250L)
                }
            }

            if (embeddings.size < DEFAULT_TAKES) {
                throw IllegalStateException(
                    "Solo se capturaron ${embeddings.size} de $DEFAULT_TAKES tomas. Repite la grabación."
                )
            }
            embeddings
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
        }
    }
}
