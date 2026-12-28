package com.asistvoz.app.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class AudioFeatureFrame(
    val mfcc: FloatArray,
    val energy: Float
)

/** Diagnóstico del emparejamiento acústico de Etapa 1. */
data class KeywordMatchResult(
    val bestScore: Float,
    val bestTemplateIndex: Int,
    val candidateFrames: Int,
    val rejectedByDuration: Boolean
)

/**
 * Motor acústico ligero en Kotlin para la Etapa 1 (reposo):
 * - Extrae MFCC (13 coeficientes) de audio PCM 16 kHz mono en tramas de 25 ms
 *   con salto de 10 ms.
 * - Recorta silencios por energía y normaliza cada coeficiente (CMVN).
 * - Compara ventanas entrantes contra las plantillas grabadas de la palabra
 *   clave mediante DTW (Dynamic Time Warping) normalizado.
 */
object AudioKeywordMatcher {

    const val SAMPLE_RATE = 16000
    const val FRAME_SIZE = 400
    const val HOP_SIZE = 160
    private const val FFT_SIZE = 512
    private const val SPECTRUM_BINS = FFT_SIZE / 2 + 1
    private const val MEL_BANDS = 26
    private const val MFCC_COEFFS = 13
    private const val MIN_ACTIVE_FRAMES = 12
    private const val MAX_TEMPLATE_FRAMES = 170
    private const val MAX_MATCH_FRAMES = 190
    const val DEFAULT_MATCH_THRESHOLD = 0.50f
    const val TRIM_ENERGY_RATIO = 0.015f
    private const val MIN_DURATION_RATIO = 0.35f
    private const val MAX_DURATION_RATIO = 2.6f

    private val window: FloatArray = FloatArray(FRAME_SIZE) { index ->
        (0.54 - 0.46 * cos(2.0 * PI * index / (FRAME_SIZE - 1))).toFloat()
    }
    private val melFilters: Array<FloatArray> = buildMelFilters()
    private val dctMatrix: Array<FloatArray> = Array(MFCC_COEFFS) { coefficient ->
        FloatArray(MEL_BANDS) { band ->
            (cos(PI * coefficient * (band + 0.5) / MEL_BANDS) *
                sqrt(2.0 / MEL_BANDS)).toFloat()
        }
    }

    private fun buildMelFilters(): Array<FloatArray> {
        val filters = Array(MEL_BANDS) { FloatArray(SPECTRUM_BINS) }
        val lowMel = hzToMel(40.0)
        val highMel = hzToMel(7600.0)
        val points = DoubleArray(MEL_BANDS + 2) { index ->
            melToHz(lowMel + (highMel - lowMel) * index / (MEL_BANDS + 1))
        }
        for (band in 0 until MEL_BANDS) {
            val left = points[band]
            val center = points[band + 1]
            val right = points[band + 2]
            for (bin in 0 until SPECTRUM_BINS) {
                val hz = bin * SAMPLE_RATE.toDouble() / FFT_SIZE
                val weight = when {
                    hz in left..center && center > left ->
                        ((hz - left) / (center - left)).toFloat()
                    hz in center..right && right > center ->
                        ((right - hz) / (right - center)).toFloat()
                    else -> 0f
                }
                filters[band][bin] = weight
            }
        }
        return filters
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    /** Calcula una trama MFCC + energía desde [samples] en [offset]. */
    fun computeFrame(samples: ShortArray, offset: Int): AudioFeatureFrame {
        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        var energy = 0.0
        var previous = 0.0
        for (i in 0 until FRAME_SIZE) {
            val raw = samples[offset + i].toDouble()
            energy += raw * raw
            val emphasized = if (i == 0) raw else raw - 0.97 * previous
            previous = raw
            real[i] = emphasized * window[i]
        }
        fft(real, imag)

        val logMel = DoubleArray(MEL_BANDS)
        for (band in 0 until MEL_BANDS) {
            var sum = 0.0
            val filter = melFilters[band]
            for (bin in 0 until SPECTRUM_BINS) {
                val weight = filter[bin]
                if (weight != 0f) {
                    val power = real[bin] * real[bin] + imag[bin] * imag[bin]
                    sum += power * weight
                }
            }
            logMel[band] = ln(max(sum, 1e-10))
        }

        val mfcc = FloatArray(MFCC_COEFFS)
        for (coefficient in 0 until MFCC_COEFFS) {
            var sum = 0.0
            val row = dctMatrix[coefficient]
            for (band in 0 until MEL_BANDS) {
                sum += logMel[band] * row[band]
            }
            mfcc[coefficient] = sum.toFloat()
        }
        return AudioFeatureFrame(mfcc = mfcc, energy = (energy / FRAME_SIZE).toFloat())
    }

    private fun fft(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tempReal = real[i]
                real[i] = real[j]
                real[j] = tempReal
                val tempImag = imag[i]
                imag[i] = imag[j]
                imag[j] = tempImag
            }
        }
        var length = 2
        while (length <= n) {
            val angle = -2.0 * PI / length
            val wLengthReal = cos(angle)
            val wLengthImag = sin(angle)
            var start = 0
            while (start < n) {
                var wReal = 1.0
                var wImag = 0.0
                val half = length / 2
                for (k in 0 until half) {
                    val uReal = real[start + k]
                    val uImag = imag[start + k]
                    val vReal = real[start + k + half] * wReal -
                        imag[start + k + half] * wImag
                    val vImag = real[start + k + half] * wImag +
                        imag[start + k + half] * wReal
                    real[start + k] = uReal + vReal
                    imag[start + k] = uImag + vImag
                    real[start + k + half] = uReal - vReal
                    imag[start + k + half] = uImag - vImag
                    val nextWReal = wReal * wLengthReal - wImag * wLengthImag
                    wImag = wReal * wLengthImag + wImag * wLengthReal
                    wReal = nextWReal
                }
                start += length
            }
            length = length shl 1
        }
    }

    /** Extrae y normaliza la plantilla acústica de una toma de palabra clave. */
    fun extractNormalizedTemplate(
        samples: ShortArray,
        sampleCount: Int = samples.size
    ): List<FloatArray>? {
        if (sampleCount < FRAME_SIZE) return null
        val frames = ArrayList<AudioFeatureFrame>()
        var start = 0
        while (start + FRAME_SIZE <= sampleCount) {
            frames.add(computeFrame(samples, start))
            start += HOP_SIZE
        }
        return trimAndNormalize(frames, MAX_TEMPLATE_FRAMES)
    }

    /** Recorta silencios por energía y aplica normalización CMVN por coeficiente. */
    fun trimAndNormalize(
        frames: List<AudioFeatureFrame>,
        maxFrames: Int = MAX_MATCH_FRAMES
    ): List<FloatArray>? {
        if (frames.isEmpty()) return null
        var maxEnergy = 0f
        for (frame in frames) if (frame.energy > maxEnergy) maxEnergy = frame.energy
        if (maxEnergy < 4f) return null
        val threshold = maxEnergy * TRIM_ENERGY_RATIO
        var first = -1
        var last = -1
        for (index in frames.indices) {
            if (frames[index].energy >= threshold) {
                if (first < 0) first = index
                last = index
            }
        }
        if (first < 0) return null
        val start = if (last - first + 1 > maxFrames) last - maxFrames + 1 else first
        val selected = frames.subList(max(0, start), last + 1)
        if (selected.size < MIN_ACTIVE_FRAMES) return null
        return normalizeCmvn(selected)
    }

    private fun normalizeCmvn(frames: List<AudioFeatureFrame>): List<FloatArray>? {
        if (frames.isEmpty()) return null
        val mean = DoubleArray(MFCC_COEFFS)
        val square = DoubleArray(MFCC_COEFFS)
        for (frame in frames) {
            for (c in 0 until MFCC_COEFFS) {
                val value = frame.mfcc[c].toDouble()
                mean[c] += value
                square[c] += value * value
            }
        }
        val count = frames.size.toDouble()
        val std = DoubleArray(MFCC_COEFFS) { c ->
            mean[c] /= count
            val variance = max(0.0, square[c] / count - mean[c] * mean[c])
            val value = sqrt(variance)
            if (value < 1e-4) 1.0 else value
        }
        return List(frames.size) { index ->
            val frame = frames[index]
            FloatArray(MFCC_COEFFS) { c ->
                ((frame.mfcc[c] - mean[c]) / std[c]).toFloat()
            }
        }
    }

    /**
     * Mejor similitud (0..1) entre la ventana activa y las plantillas
     * guardadas usando DTW normalizado y una puerta de duración relativa.
     * Devuelve el máximo contra cualquiera de las plantillas (nunca el
     * promedio) junto con el diagnóstico del intento.
     */
    fun bestTemplateSimilarity(
        activeFeatures: List<FloatArray>,
        templates: List<List<FloatArray>>
    ): KeywordMatchResult {
        val candidateFrames = activeFeatures.size
        if (activeFeatures.isEmpty() || templates.isEmpty()) {
            return KeywordMatchResult(
                bestScore = 0f,
                bestTemplateIndex = -1,
                candidateFrames = candidateFrames,
                rejectedByDuration = false
            )
        }
        var best = 0f
        var bestIndex = -1
        var anyDurationValid = false
        for ((index, template) in templates.withIndex()) {
            if (template.isEmpty()) continue
            val ratio = activeFeatures.size.toFloat() / template.size.toFloat()
            if (ratio < MIN_DURATION_RATIO || ratio > MAX_DURATION_RATIO) continue
            anyDurationValid = true
            val similarity = dtwSimilarity(activeFeatures, template)
            if (bestIndex < 0 || similarity > best) {
                best = similarity
                bestIndex = index
            }
        }
        return KeywordMatchResult(
            bestScore = best,
            bestTemplateIndex = bestIndex,
            candidateFrames = candidateFrames,
            rejectedByDuration = !anyDurationValid
        )
    }

    /** Similitud DTW normalizada (1 = idéntico, 0 = muy distinto). */
    fun dtwSimilarity(a: List<FloatArray>, b: List<FloatArray>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        val n = a.size
        val m = b.size
        val coeffs = min(a[0].size, b[0].size)
        if (coeffs <= 0) return 0f
        var previous = FloatArray(m + 1) { Float.POSITIVE_INFINITY }
        var current = FloatArray(m + 1) { Float.POSITIVE_INFINITY }
        previous[0] = 0f
        for (i in 1..n) {
            current.fill(Float.POSITIVE_INFINITY)
            current[0] = Float.POSITIVE_INFINITY
            for (j in 1..m) {
                var cost = 0f
                val frameA = a[i - 1]
                val frameB = b[j - 1]
                for (c in 0 until coeffs) {
                    cost += abs(frameA[c] - frameB[c])
                }
                cost /= coeffs
                val bestPrevious = min(previous[j], min(current[j - 1], previous[j - 1]))
                current[j] = cost + bestPrevious
            }
            val swap = previous
            previous = current
            current = swap
        }
        val total = previous[m]
        if (!total.isFinite()) return 0f
        val averageCost = total / max(n, m).toFloat()
        return (1f / (1f + averageCost)).coerceIn(0f, 1f)
    }
}
