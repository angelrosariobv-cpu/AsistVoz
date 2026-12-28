package com.asistvoz.app.audio

import android.content.Context
import org.vosk.SpeakerModel
import java.io.IOException

/**
 * Mantiene una única instancia de [SpeakerModel] (vosk-model-spk-0.4)
 * reutilizable por el reconocimiento en vivo y por la calibración de la
 * Llave de voz. El modelo es de solo lectura y se mantiene en memoria durante
 * toda la vida del proceso.
 */
object SpeakerModelHolder {

    @Volatile
    private var cached: SpeakerModel? = null

    @Synchronized
    fun get(context: Context): SpeakerModel {
        cached?.let { return it }
        val appContext = context.applicationContext
        if (!ModelInstaller.isSpeakerModelReady(appContext)) {
            ModelInstaller.ensureSpeakerModelExtracted(appContext)
        }
        val dir = ModelInstaller.speakerModelDir(appContext)
        if (!ModelInstaller.isSpeakerModelReady(appContext)) {
            throw IOException(
                "El modelo de locutor vosk-model-spk-0.4 no está listo. " +
                    "Abre la app para extraerlo de nuevo."
            )
        }
        val loaded = SpeakerModel(dir.absolutePath)
        cached = loaded
        return loaded
    }

    /**
     * Extrae puntualmente el vector x-vector `spk` de un bloque de audio PCM
     * 16 kHz con un Recognizer temporal (no continuo). Devuelve null si no hay
     * vector válido.
     */
    fun extractSpkVector(
        context: Context,
        model: org.vosk.Model,
        pcm: ShortArray,
        sampleCount: Int = pcm.size
    ): FloatArray? {
        if (sampleCount <= 0) return null
        val speakerModel = runCatching { get(context) }.getOrNull() ?: return null
        val recognizer = runCatching {
            org.vosk.Recognizer(model, AudioKeywordMatcher.SAMPLE_RATE.toFloat()).apply {
                setSpeakerModel(speakerModel)
            }
        }.getOrNull() ?: return null
        return try {
            recognizer.acceptWaveForm(pcm, sampleCount)
            val finalJson = runCatching { recognizer.finalResult }.getOrNull()
            parseSpk(finalJson)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { recognizer.close() }
        }
    }

    private fun parseSpk(json: String?): FloatArray? {
        if (json.isNullOrBlank()) return null
        val obj = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return null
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
