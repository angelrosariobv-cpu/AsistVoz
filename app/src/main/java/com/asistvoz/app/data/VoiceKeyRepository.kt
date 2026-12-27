package com.asistvoz.app.data

import android.content.Context
import org.json.JSONArray
import kotlin.math.sqrt

/**
 * Persistencia de la «Llave de voz» (verificación de locutor offline):
 * - Interruptor de activación.
 * - Umbral de similitud coseno (0.40–0.85, por defecto 0.65).
 * - Vector x-vector promedio normalizado guardado como JSON.
 */
object VoiceKeyRepository {

    private const val PREFS_NAME = "asistvoz_voice_key"
    private const val KEY_ENABLED = "voice_key_enabled"
    private const val KEY_THRESHOLD = "voice_key_threshold"
    private const val KEY_VECTOR = "voice_key_vector"

    const val DEFAULT_THRESHOLD = 0.65f
    const val MIN_THRESHOLD = 0.40f
    const val MAX_THRESHOLD = 0.85f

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

    fun hasVector(context: Context): Boolean =
        !prefs(context).getString(KEY_VECTOR, null).isNullOrBlank()

    fun saveVector(context: Context, vector: FloatArray): Boolean {
        if (vector.isEmpty()) return false
        val array = JSONArray()
        for (value in vector) {
            if (value.isNaN() || value.isInfinite()) return false
            array.put(value.toDouble())
        }
        prefs(context).edit().putString(KEY_VECTOR, array.toString()).apply()
        return true
    }

    fun loadVector(context: Context): FloatArray? {
        val raw = prefs(context).getString(KEY_VECTOR, null) ?: return null
        if (raw.isBlank()) return null
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        if (array.length() == 0) return null
        val out = FloatArray(array.length())
        for (i in 0 until array.length()) {
            val value = array.optDouble(i, Double.NaN)
            if (value.isNaN() || value.isInfinite()) return null
            out[i] = value.toFloat()
        }
        return out
    }

    fun clearVector(context: Context) {
        prefs(context).edit().remove(KEY_VECTOR).apply()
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
}
