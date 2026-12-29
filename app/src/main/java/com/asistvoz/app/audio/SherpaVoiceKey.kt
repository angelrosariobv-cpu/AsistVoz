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
    val peakScore: Float,
    val avgScore: Float,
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
    private const val KEY_CENTROID = "centroid_v1"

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
        val centroid = averageAndNormalize(normalized) ?: return false
        val array = JSONArray()
        for (vector in normalized) {
            array.put(encodeVector(vector))
        }
        prefs(context).edit()
            .putString(KEY_EMBEDDINGS, array.toString())
            .putString(KEY_CENTROID, encodeVector(centroid).toString())
            .apply()
        return true
    }

    /**
     * Centroide normalizado (promedio de todas las tomas guardadas). Si falta
     * por provenir de una versión anterior, se calcula desde embeddings_v1 y
     * se persiste sin borrar las tomas.
     */
    fun loadCentroid(context: Context): FloatArray? {
        val raw = prefs(context).getString(KEY_CENTROID, null)
        if (!raw.isNullOrBlank()) {
            val array = runCatching { JSONArray(raw) }.getOrNull()
            if (array != null) {
                val values = decodeVector(array)
                if (values != null) {
                    val normalized = normalize(values)
                    if (normalized != null) return normalized
                }
            }
        }
        val embeddings = loadEmbeddings(context)
        if (embeddings.isEmpty()) return null
        val computed = averageAndNormalize(embeddings) ?: return null
        prefs(context).edit()
            .putString(KEY_CENTROID, encodeVector(computed).toString())
            .apply()
        return computed
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_EMBEDDINGS)
            .remove(KEY_CENTROID)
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
                peakScore = 0f,
                avgScore = 0f,
                threshold = threshold(appContext)
            )
        }
        val references = loadEmbeddings(appContext)
        if (references.isEmpty()) {
            return SherpaVoiceVerification(
                checked = false,
                passed = true,
                score = 0f,
                peakScore = 0f,
                avgScore = 0f,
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
                peakScore = 0f,
                avgScore = 0f,
                threshold = thresholdValue
            )
        }
        val peakScore = maxCosineSimilarity(embedding, references)
        val centroid = loadCentroid(appContext) ?: averageAndNormalize(references)
        val avgScore = if (centroid != null) {
            cosineSimilarity(embedding, centroid)
        } else {
            peakScore
        }
        // Puntuación combinada más estable: nunca empeora el pico individual.
        val finalScore = maxOf(peakScore, peakScore * 0.7f + avgScore * 0.3f)
        return SherpaVoiceVerification(
            checked = true,
            passed = finalScore >= thresholdValue,
            score = finalScore,
            peakScore = peakScore,
            avgScore = avgScore,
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

    private fun averageAndNormalize(vectors: List<FloatArray>): FloatArray? {
        if (vectors.isEmpty()) return null
        val dimension = vectors.first().size
        if (dimension <= 0) return null
        val valid = vectors.filter { it.size == dimension && it.all { v -> v.isFinite() } }
        if (valid.isEmpty()) return null
        val sum = DoubleArray(dimension)
        for (vector in valid) {
            for (i in 0 until dimension) {
                sum[i] += vector[i].toDouble()
            }
        }
        val average = FloatArray(dimension) { i -> (sum[i] / valid.size).toFloat() }
        return normalize(average)
    }

    private fun encodeVector(vector: FloatArray): JSONArray {
        val array = JSONArray()
        for (value in vector) array.put(value.toDouble())
        return array
    }

    private fun decodeVector(array: JSONArray): FloatArray? {
        if (array.length() == 0) return null
        val out = FloatArray(array.length())
        for (i in 0 until array.length()) {
            val value = array.optDouble(i, Double.NaN)
            if (value.isNaN() || value.isInfinite()) return null
            out[i] = value.toFloat()
        }
        return out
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
