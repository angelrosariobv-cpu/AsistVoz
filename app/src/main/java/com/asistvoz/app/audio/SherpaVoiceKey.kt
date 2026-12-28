package com.asistvoz.app.audio

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import org.json.JSONArray
import kotlin.math.sqrt

/** Resultado de validar la voz con sherpa-onnx sobre la frase completa. */
data class SherpaVoiceVerification(
    val checked: Boolean,
    val passed: Boolean,
    val score: Float,
    val threshold: Float
)

/**
 * Llave de voz offline basada en sherpa-onnx (Speaker Embedding Extractor).
 *
 * - Usa 3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx extraído a
 *   filesDir/speaker/ (16 kHz, numThreads = 2).
 * - Guarda las huellas normalizadas en SharedPreferences
 *   «asistvoz_sherpa_voice_key» (enabled, threshold, embeddings_v1).
 * - La similitud es el máximo coseno contra las tomas guardadas.
 */
object SherpaVoiceKey {

    private const val TAG = "AsistVozSherpa"
    private const val PREFS_NAME = "asistvoz_sherpa_voice_key"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_THRESHOLD = "threshold"
    private const val KEY_EMBEDDINGS = "embeddings_v1"

    const val DEFAULT_THRESHOLD = 0.55f
    const val MIN_THRESHOLD = 0.30f
    const val MAX_THRESHOLD = 0.80f
    const val SAMPLE_RATE = 16000

    @Volatile
    private var extractor: SpeakerEmbeddingExtractor? = null

    @Volatile
    private var extractorPath: String? = null

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        return enabled
    }

    fun threshold(context: Context): Float = prefs(context)
        .getFloat(KEY_THRESHOLD, DEFAULT_THRESHOLD)
        .coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)

    fun setThreshold(context: Context, value: Float): Float {
        val clamped = value.coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
        prefs(context).edit().putFloat(KEY_THRESHOLD, clamped).apply()
        return clamped
    }

    fun hasEmbeddings(context: Context): Boolean = loadEmbeddings(context).isNotEmpty()

    fun loadEmbeddings(context: Context): List<FloatArray> {
        val raw = prefs(context).getString(KEY_EMBEDDINGS, null)
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val result = ArrayList<FloatArray>()
        for (i in 0 until array.length()) {
            val vec = array.optJSONArray(i) ?: continue
            if (vec.length() == 0) continue
            val values = FloatArray(vec.length())
            var valid = true
            for (c in 0 until vec.length()) {
                val v = vec.optDouble(c, Double.NaN)
                if (v.isNaN() || v.isInfinite()) {
                    valid = false
                    break
                }
                values[c] = v.toFloat()
            }
            if (!valid) continue
            normalize(values)?.let { result.add(it) }
        }
        return result
    }

    fun saveEmbeddings(context: Context, embeddings: List<FloatArray>): Boolean {
        val normalized = embeddings.mapNotNull { normalize(it) }.filter { it.isNotEmpty() }
        if (normalized.isEmpty()) return false
        val array = JSONArray()
        for (vector in normalized) {
            val vec = JSONArray()
            for (value in vector) vec.put(value.toDouble())
            array.put(vec)
        }
        prefs(context).edit().putString(KEY_EMBEDDINGS, array.toString()).apply()
        return true
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_EMBEDDINGS)
            .putBoolean(KEY_ENABLED, false)
            .apply()
    }

    /**
     * Extrae un embedding L2-normalizado de un bloque PCM 16 kHz mono 16 bits.
     * Debe llamarse desde un hilo de fondo.
     */
    @Synchronized
    fun extractEmbedding(context: Context, pcm: ShortArray): FloatArray? {
        if (pcm.isEmpty()) return null
        val appContext = context.applicationContext
        val ext = getExtractor(appContext) ?: return null
        val samples = FloatArray(pcm.size) { i -> pcm[i] / 32768f }
        var stream: OnlineStream? = null
        return try {
            stream = ext.createStream()
            stream.acceptWaveform(samples, SAMPLE_RATE)
            stream.inputFinished()
            val raw = ext.compute(stream)
            normalize(raw)
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo extraer el embedding de voz", t)
            null
        } finally {
            runCatching { stream?.release() }
        }
    }

    /**
     * Verifica el audio contra las huellas guardadas. Si el portero está
     * apagado o no hay huellas, devuelve checked = false (no filtra).
     */
    fun verify(context: Context, pcm: ShortArray): SherpaVoiceVerification {
        val appContext = context.applicationContext
        if (!isEnabled(appContext)) {
            return SherpaVoiceVerification(
                checked = false,
                passed = true,
                score = 0f,
                threshold = threshold(appContext)
            )
        }
        val references = loadEmbeddings(appContext)
        if (references.isEmpty()) {
            return SherpaVoiceVerification(
                checked = false,
                passed = true,
                score = 0f,
                threshold = threshold(appContext)
            )
        }
        val thresholdValue = threshold(appContext)
        val embedding = extractEmbedding(appContext, pcm)
        if (embedding == null || embedding.isEmpty()) {
            return SherpaVoiceVerification(
                checked = true,
                passed = false,
                score = 0f,
                threshold = thresholdValue
            )
        }
        val score = maxCosineSimilarity(embedding, references)
        return SherpaVoiceVerification(
            checked = true,
            passed = score >= thresholdValue,
            score = score,
            threshold = thresholdValue
        )
    }

    fun maxCosineSimilarity(embedding: FloatArray, references: List<FloatArray>): Float {
        if (embedding.isEmpty() || references.isEmpty()) return 0f
        var best = -1f
        for (reference in references) {
            val similarity = cosineSimilarity(embedding, reference)
            if (similarity > best) best = similarity
        }
        return best.coerceAtLeast(0f)
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            normA += x * x
            normB += y * y
        }
        if (normA <= 1e-9 || normB <= 1e-9) return 0f
        return (dot / (sqrt(normA) * sqrt(normB)))
            .coerceIn(-1.0, 1.0)
            .toFloat()
    }

    private fun normalize(vector: FloatArray): FloatArray? {
        if (vector.isEmpty()) return null
        var sumSq = 0.0
        for (value in vector) {
            if (!value.isFinite()) return null
            sumSq += value.toDouble() * value.toDouble()
        }
        val norm = sqrt(sumSq)
        if (norm <= 1e-9) return null
        return FloatArray(vector.size) { i -> (vector[i] / norm).toFloat() }
    }

    @Synchronized
    private fun getExtractor(appContext: Context): SpeakerEmbeddingExtractor? {
        val modelFile = ModelInstaller.sherpaModelFile(appContext)
        if (!ModelInstaller.isSherpaSpeakerModelReady(appContext)) {
            runCatching { ModelInstaller.ensureSherpaSpeakerModelExtracted(appContext) }
                .onFailure { Log.w(TAG, "No se pudo extraer el modelo sherpa", it) }
        }
        if (!modelFile.isFile || modelFile.length() <= 0L) {
            Log.w(TAG, "Modelo sherpa no disponible: ${modelFile.absolutePath}")
            return null
        }
        val path = modelFile.absolutePath
        val existing = extractor
        if (existing != null && extractorPath == path) return existing
        if (existing != null) {
            runCatching { existing.release() }
            extractor = null
            extractorPath = null
        }
        return try {
            val created = SpeakerEmbeddingExtractor(
                config = SpeakerEmbeddingExtractorConfig(
                    model = path,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu"
                )
            )
            extractor = created
            extractorPath = path
            Log.i(TAG, "SpeakerEmbeddingExtractor inicializado (numThreads=2, 16 kHz)")
            created
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo inicializar SpeakerEmbeddingExtractor", t)
            null
        }
    }
}
