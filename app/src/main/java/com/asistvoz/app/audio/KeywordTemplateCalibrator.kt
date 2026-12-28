package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import com.asistvoz.app.data.KeywordTemplate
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

data class KeywordTemplateProgress(
    val takeIndex: Int,
    val totalTakes: Int,
    val secondsLeft: Int,
    val captured: Int
)

/**
 * Grabación limpia de la palabra clave ("Jarvis"):
 * - 3 tomas de ~1,5 s cada una con AudioRecord PCM 16 kHz.
 * - Extrae una plantilla acústica normalizada (MFCC) por toma.
 * - Extrae también el vector spk de esa toma con SpeakerModel.
 *
 * Requiere que el servicio de escucha esté detenido (micrófono exclusivo).
 */
object KeywordTemplateCalibrator {

    private const val SAMPLE_RATE = AudioKeywordMatcher.SAMPLE_RATE
    const val DEFAULT_TAKES = 3
    const val DEFAULT_TAKE_DURATION_MS = 1500L

    suspend fun capture(
        context: Context,
        takeCount: Int = DEFAULT_TAKES,
        takeDurationMs: Long = DEFAULT_TAKE_DURATION_MS,
        stopRequested: () -> Boolean = { false },
        onProgress: (KeywordTemplateProgress) -> Unit = {}
    ): List<KeywordTemplate> = withContext(Dispatchers.IO) {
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
        val templates = ArrayList<KeywordTemplate>()
        val totalTakes = takeCount.coerceAtLeast(1)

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

            val capacity = (takeDurationMs * SAMPLE_RATE / 1000L).toInt() + 4096
            val totalSeconds = ceil(takeDurationMs / 1000.0).toInt().coerceAtLeast(1)

            for (take in 1..totalTakes) {
                if (!isActive || stopRequested()) break
                onProgress(
                    KeywordTemplateProgress(
                        takeIndex = take,
                        totalTakes = totalTakes,
                        secondsLeft = totalSeconds,
                        captured = templates.size
                    )
                )

                val pcm = ShortArray(capacity)
                var sampleCount = 0
                var lastReportedSecond = -1
                val startedAt = SystemClock.elapsedRealtime()

                while (isActive) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAt
                    val remaining = takeDurationMs - elapsed
                    if (remaining <= 0L || stopRequested() || sampleCount >= capacity) break
                    val secondsLeft = ceil(remaining.coerceAtLeast(0L) / 1000.0).toInt()
                    if (secondsLeft != lastReportedSecond) {
                        lastReportedSecond = secondsLeft
                        onProgress(
                            KeywordTemplateProgress(
                                takeIndex = take,
                                totalTakes = totalTakes,
                                secondsLeft = secondsLeft,
                                captured = templates.size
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

                val features = AudioKeywordMatcher.extractNormalizedTemplate(pcm, sampleCount)
                    ?: throw IllegalStateException(
                        "No se detectó «Jarvis» en la toma $take. " +
                            "Acércate al micrófono y repite la grabación con voz clara."
                    )

                // Vector spk de esta toma (reutiliza el Recognizer con SpeakerModel).
                val spkVector = runCatching {
                    recognizer.reset()
                    val endpoint = recognizer.acceptWaveForm(pcm, sampleCount)
                    val json = if (endpoint) recognizer.result else recognizer.finalResult
                    parseSpeakerVector(json)
                }.getOrNull()
                runCatching { recognizer.reset() }

                templates.add(KeywordTemplate(frames = features, spkVector = spkVector))
                onProgress(
                    KeywordTemplateProgress(
                        takeIndex = take,
                        totalTakes = totalTakes,
                        secondsLeft = 0,
                        captured = templates.size
                    )
                )

                if (take < totalTakes && isActive && !stopRequested()) {
                    delay(250L)
                }
            }

            if (!isActive) return@withContext emptyList()
            if (templates.size < totalTakes) {
                throw IllegalStateException(
                    "Solo se capturaron ${templates.size} de $totalTakes tomas. Repite la grabación."
                )
            }
            templates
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
