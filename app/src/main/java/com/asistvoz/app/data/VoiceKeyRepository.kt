package com.asistvoz.app.data

import android.content.Context
import org.json.JSONArray
import kotlin.math.sqrt

/**
 * Persistencia de la «Llave de voz» (verificación de locutor offline):
 * - Interruptor de activación.
 * - Umbral de similitud coseno (0.25–0.80, por defecto 0.45).
 * - Tres vectores centroide (uno por texto de calibración, normalizados) y
 *   el promedio global, guardados como JSON en SharedPreferences.
 * - Compatibilidad con el vector único de versiones anteriores.
 */
object VoiceKeyRepository {

    private const val PREFS_NAME = "asistvoz_voice_key"
    private const val KEY_ENABLED = "voice_key_enabled"
    // Clave nueva v2: umbral por defecto 0.45 y rango 0.25–0.80.
    private const val KEY_THRESHOLD = "voice_key_threshold_v2"
    private const val KEY_VECTOR = "voice_key_vector"
    private const val KEY_CENTROIDS = "voice_key_centroids_v2"

    const val DEFAULT_THRESHOLD = 0.45f
    const val MIN_THRESHOLD = 0.25f
    const val MAX_THRESHOLD = 0.80f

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

    fun hasVector(context: Context): Boolean {
        val p = prefs(context)
        return !p.getString(KEY_CENTROIDS, null).isNullOrBlank() ||
            !p.getString(KEY_VECTOR, null).isNullOrBlank()
    }

    /** Guarda los 3 centroides por texto (normalizados) + promedio global. */
    fun saveCalibration(
        context: Context,
        centroids: List<FloatArray>,
        globalVector: FloatArray
    ): Boolean {
        if (globalVector.isEmpty()) return false
        val validCentroids = centroids.filter { it.isNotEmpty() && it.all { v -> v.isFinite() } }
        if (validCentroids.isEmpty()) return false
        val centroidsArray = JSONArray()
        for (vector in validCentroids) {
            centroidsArray.put(encodeVector(vector))
        }
        prefs(context).edit()
            .putString(KEY_CENTROIDS, centroidsArray.toString())
            .putString(KEY_VECTOR, encodeVector(globalVector).toString())
            .apply()
        return true
    }

    /** Compatibilidad: guarda un único vector como promedio global. */
    fun saveVector(context: Context, vector: FloatArray): Boolean {
        if (vector.isEmpty() || vector.any { !it.isFinite() }) return false
        prefs(context).edit()
            .putString(KEY_VECTOR, encodeVector(vector).toString())
            .apply()
        return true
    }

    /** Devuelve todos los vectores guardados: centroides por texto + global. */
    fun loadVectors(context: Context): List<FloatArray> {
        val result = ArrayList<FloatArray>()
        val rawCentroids = prefs(context).getString(KEY_CENTROIDS, null)
        if (!rawCentroids.isNullOrBlank()) {
            val array = runCatching { JSONArray(rawCentroids) }.getOrNull()
            if (array != null) {
                for (i in 0 until array.length()) {
                    val vectorArray = array.optJSONArray(i) ?: continue
                    decodeVector(vectorArray)?.let { result.add(it) }
                }
            }
        }
        val rawGlobal = prefs(context).getString(KEY_VECTOR, null)
        if (!rawGlobal.isNullOrBlank()) {
            val array = runCatching { JSONArray(rawGlobal) }.getOrNull()
            if (array != null) {
                decodeVector(array)?.let { result.add(it) }
            }
        }
        return result
    }

    /** Vector único (promedio global o huella heredada). */
    fun loadVector(context: Context): FloatArray? {
        val raw = prefs(context).getString(KEY_VECTOR, null) ?: return null
        if (raw.isBlank()) return null
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        return decodeVector(array)
    }

    fun clearVector(context: Context) {
        prefs(context).edit()
            .remove(KEY_VECTOR)
            .remove(KEY_CENTROIDS)
            .apply()
    }

    private fun encodeVector(vector: FloatArray): JSONArray {
        val array = JSONArray()
        for (value in vector) {
            array.put(value.toDouble())
        }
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
}

/** Operaciones matemáticas de vectores x-vector para la Llave de voz. */
object SpeakerKeyMath {

    fun normalize(vector: FloatArray): FloatArray {
        var sumSq = 0.0
        for (value in vector) sumSq += value.toDouble() * value.toDouble()
        val norm = sqrt(sumSq)
        if (norm <= 1e-9) return FloatArray(0)
        return FloatArray(vector.size) { i -> (vector[i] / norm).toFloat() }
    }

    /** Promedia todas las muestras válidas y normaliza el vector resultante. */
    fun averageAndNormalize(samples: List<FloatArray>): FloatArray? {
        if (samples.isEmpty()) return null
        val dimension = samples.first().size
        if (dimension == 0) return null
        val valid = samples.filter { it.size == dimension }
        if (valid.isEmpty()) return null
        val sum = DoubleArray(dimension)
        for (sample in valid) {
            for (i in 0 until dimension) {
                sum[i] += sample[i].toDouble()
            }
        }
        val average = FloatArray(dimension) { i -> (sum[i] / valid.size).toFloat() }
        return normalize(average).takeIf { it.isNotEmpty() }
    }

    /** Similitud por coseno entre dos vectores (rango -1..1). */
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

    /** Máxima similitud coseno contra una lista de vectores guardados. */
    fun maxCosineSimilarity(vector: FloatArray, references: List<FloatArray>): Float {
        if (vector.isEmpty() || references.isEmpty()) return 0f
        var best = -1f
        for (reference in references) {
            val similarity = cosineSimilarity(vector, reference)
            if (similarity > best) best = similarity
        }
        return best.coerceAtLeast(0f)
    }
}
