package com.asistvoz.app.audio

/**
 * Buffer circular ligero en memoria para PCM 16 bits mono a 16 kHz.
 * Por defecto guarda 2,5 s (40 000 muestras) para poder validar la frase
 * completa «Jarvis + comando» sin bloquear el Recognizer de Vosk.
 */
class AudioRingBuffer(val capacity: Int = DEFAULT_CAPACITY) {

    private val buffer = ShortArray(capacity)
    private var writeIndex = 0
    private var count = 0
    private val lock = Any()

    /** Añade [length] muestras desde [samples] al buffer circular. */
    fun append(samples: ShortArray, length: Int = samples.size) {
        val n = length.coerceIn(0, minOf(samples.size, capacity))
        if (n <= 0) return
        synchronized(lock) {
            for (i in 0 until n) {
                buffer[writeIndex] = samples[i]
                writeIndex += 1
                if (writeIndex >= capacity) writeIndex = 0
                if (count < capacity) count += 1
            }
        }
    }

    /** Devuelve una copia de las últimas [requested] muestras (o menos si aún no hay). */
    fun snapshotLast(requested: Int): ShortArray {
        synchronized(lock) {
            val n = requested.coerceIn(0, count)
            if (n == 0) return ShortArray(0)
            val out = ShortArray(n)
            val start = (writeIndex - n + capacity) % capacity
            for (i in 0 until n) {
                out[i] = buffer[(start + i) % capacity]
            }
            return out
        }
    }

    fun size(): Int = synchronized(lock) { count }

    fun clear() {
        synchronized(lock) {
            writeIndex = 0
            count = 0
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 40_000 // 2,5 s a 16 kHz
        const val TWO_SECONDS = 32_000 // 2,0 s a 16 kHz
        const val PREFILL_1_5S = 24_000 // 1,5 s a 16 kHz
    }
}
