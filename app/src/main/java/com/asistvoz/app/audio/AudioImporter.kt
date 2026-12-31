package com.asistvoz.app.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

data class AudioImportProgress(
    val fileIndex: Int,
    val totalFiles: Int,
    val fileName: String,
    val validSegments: Int,
    val fileSegments: Int
)

data class AudioImportResult(
    val embeddings: List<FloatArray>,
    val validSegments: Int,
    val filesProcessed: Int,
    val filesFailed: Int,
    val failedFiles: List<String>
)

/**
 * Importador nativo de audios de voz para construir el perfil maestro de
 * Sherpa-ONNX sin FFmpeg:
 * - Lee el archivo con MediaExtractor + MediaCodec.
 * - Convierte cualquier frecuencia/canales a PCM Float mono a 16 kHz.
 * - Divide en ventanas de 2,5 s (40 000 muestras), descarta silencios y
 *   extrae como máximo 10 segmentos válidos por archivo y 60 en total.
 */
object AudioImporter {

    private const val TAG = "AsistVozAudioImport"
    const val SEGMENT_SAMPLES = 40_000 // 2,5 s a 16 kHz
    const val MAX_SEGMENTS_PER_FILE = 10
    const val SEGMENT_RMS_THRESHOLD = 0.015f
    private const val MAX_DECODE_MS = 180_000L

    suspend fun importAudios(
        context: Context,
        uris: List<Uri>,
        maxTotalSegments: Int = SherpaVoiceKey.MAX_PROFILE_SEGMENTS,
        onProgress: (AudioImportProgress) -> Unit = {}
    ): AudioImportResult = withContext(Dispatchers.Default) {
        val appContext = context.applicationContext
        val embeddings = ArrayList<FloatArray>()
        val failedFiles = ArrayList<String>()
        var filesProcessed = 0
        var filesFailed = 0
        val totalFiles = uris.size
        val limitTotal = maxTotalSegments
            .coerceIn(0, SherpaVoiceKey.MAX_PROFILE_SEGMENTS)

        if (limitTotal <= 0 || totalFiles == 0) {
            return@withContext AudioImportResult(emptyList(), 0, 0, 0, emptyList())
        }

        for ((index, uri) in uris.withIndex()) {
            ensureActive()
            if (embeddings.size >= limitTotal) break
            val name = displayName(appContext, uri)
            onProgress(
                AudioImportProgress(
                    fileIndex = index + 1,
                    totalFiles = totalFiles,
                    fileName = name,
                    validSegments = embeddings.size,
                    fileSegments = 0
                )
            )

            val mono16k = decodeToMono16k(appContext, uri)
            if (mono16k == null || mono16k.isEmpty()) {
                filesFailed++
                failedFiles.add("$name (no se pudo decodificar)")
                continue
            }

            val totalWindows = mono16k.size / SEGMENT_SAMPLES
            if (totalWindows <= 0) {
                filesFailed++
                failedFiles.add("$name (demasiado corto)")
                continue
            }

            val validWindowIndices = ArrayList<Int>()
            for (window in 0 until totalWindows) {
                ensureActive()
                val start = window * SEGMENT_SAMPLES
                if (segmentRms(mono16k, start, SEGMENT_SAMPLES) >= SEGMENT_RMS_THRESHOLD) {
                    validWindowIndices.add(window)
                }
            }
            if (validWindowIndices.isEmpty()) {
                filesFailed++
                failedFiles.add("$name (sin voz clara)")
                continue
            }

            val remaining = limitTotal - embeddings.size
            val maxThisFile = minOf(MAX_SEGMENTS_PER_FILE, remaining)
            if (maxThisFile <= 0) break
            val selectedWindows = pickEvenlySpaced(validWindowIndices, maxThisFile)

            var addedForFile = 0
            for (windowIndex in selectedWindows) {
                ensureActive()
                if (embeddings.size >= limitTotal) break
                val start = windowIndex * SEGMENT_SAMPLES
                val segment = mono16k.copyOfRange(start, start + SEGMENT_SAMPLES)
                val embedding = SherpaVoiceKey.extractEmbeddingFloat(appContext, segment)
                if (embedding == null || embedding.isEmpty()) continue
                embeddings.add(embedding)
                addedForFile++
                onProgress(
                    AudioImportProgress(
                        fileIndex = index + 1,
                        totalFiles = totalFiles,
                        fileName = name,
                        validSegments = embeddings.size,
                        fileSegments = addedForFile
                    )
                )
            }
            if (addedForFile == 0) {
                filesFailed++
                failedFiles.add("$name (no se pudo extraer huella)")
            } else {
                filesProcessed++
            }
        }

        AudioImportResult(
            embeddings = embeddings,
            validSegments = embeddings.size,
            filesProcessed = filesProcessed,
            filesFailed = filesFailed,
            failedFiles = failedFiles
        )
    }

    private fun pickEvenlySpaced(indices: List<Int>, max: Int): List<Int> {
        if (indices.size <= max) return indices
        if (max <= 1) return listOf(indices[indices.size / 2])
        val result = ArrayList<Int>(max)
        val used = HashSet<Int>()
        for (i in 0 until max) {
            val position = (i.toLong() * (indices.size - 1) / (max - 1)).toInt()
            val value = indices[position]
            if (used.add(value)) result.add(value)
        }
        return result
    }

    private fun segmentRms(samples: FloatArray, start: Int, length: Int): Float {
        val end = minOf(start + length, samples.size)
        if (end <= start) return 0f
        var sum = 0.0
        for (i in start until end) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / (end - start)).toFloat()
    }

    private fun displayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "audio"
    }

    private fun formatInt(format: MediaFormat, key: String, fallback: Int): Int =
        runCatching { format.getInteger(key) }.getOrDefault(fallback)

    private fun decodeToMono16k(context: Context, uri: Uri): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    inputFormat = format
                    break
                }
            }
            if (trackIndex < 0 || inputFormat == null) return null
            extractor.selectTrack(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return null

            var sampleRate = formatInt(inputFormat, MediaFormat.KEY_SAMPLE_RATE, 0)
            var channels = formatInt(inputFormat, MediaFormat.KEY_CHANNEL_COUNT, 1)
                .coerceAtLeast(1)

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            val monoSource = GrowableFloatBuffer()
            var inputDone = false
            var outputDone = false
            val deadline = SystemClock.elapsedRealtime() + MAX_DECODE_MS

            while (!outputDone) {
                if (SystemClock.elapsedRealtime() > deadline) {
                    throw IllegalStateException("Tiempo de decodificación agotado")
                }
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val timeUs = extractor.sampleTime
                                decoder.queueInputBuffer(inIndex, 0, sampleSize, timeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIndex >= 0 -> {
                        try {
                            val outFormat = decoder.outputFormat
                            val outRate = formatInt(
                                outFormat,
                                MediaFormat.KEY_SAMPLE_RATE,
                                sampleRate
                            )
                            val outChannels = formatInt(
                                outFormat,
                                MediaFormat.KEY_CHANNEL_COUNT,
                                channels
                            ).coerceAtLeast(1)
                            val encoding = formatInt(
                                outFormat,
                                MediaFormat.KEY_PCM_ENCODING,
                                AudioFormat.ENCODING_PCM_16BIT
                            )
                            if (outRate > 0) sampleRate = outRate
                            channels = outChannels
                            if (info.size > 0) {
                                val outBuffer = decoder.getOutputBuffer(outIndex)
                                if (outBuffer != null) {
                                    outBuffer.position(info.offset)
                                    outBuffer.limit(info.offset + info.size)
                                    appendPcmToMono(
                                        outBuffer,
                                        encoding,
                                        channels,
                                        monoSource
                                    )
                                }
                            }
                        } finally {
                            decoder.releaseOutputBuffer(outIndex, false)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }

                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = decoder.outputFormat
                        sampleRate = formatInt(
                            outFormat,
                            MediaFormat.KEY_SAMPLE_RATE,
                            sampleRate
                        )
                        channels = formatInt(
                            outFormat,
                            MediaFormat.KEY_CHANNEL_COUNT,
                            channels
                        ).coerceAtLeast(1)
                    }

                    else -> Unit
                }
            }

            val mono = monoSource.toArray()
            if (mono.isEmpty() || sampleRate <= 0) return null
            return resampleTo16k(mono, sampleRate)
        } catch (t: Throwable) {
            Log.w(TAG, "No se pudo decodificar el audio: $uri", t)
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun appendPcmToMono(
        buffer: ByteBuffer,
        encoding: Int,
        channels: Int,
        out: GrowableFloatBuffer
    ) {
        val ch = channels.coerceAtLeast(1)
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = dup.asFloatBuffer()
            val frames = fb.remaining() / ch
            for (frame in 0 until frames) {
                var sum = 0f
                val base = frame * ch
                for (c in 0 until ch) sum += fb.get(base + c)
                out.add(sum / ch)
            }
        } else {
            val sb = dup.asShortBuffer()
            val frames = sb.remaining() / ch
            for (frame in 0 until frames) {
                var sum = 0f
                val base = frame * ch
                for (c in 0 until ch) sum += sb.get(base + c).toFloat() / 32768f
                out.add(sum / ch)
            }
        }
    }

    private fun resampleTo16k(mono: FloatArray, sourceRate: Int): FloatArray {
        val target = SherpaVoiceKey.SAMPLE_RATE
        if (sourceRate == target) return mono
        if (sourceRate <= 0 || mono.isEmpty()) return FloatArray(0)
        val ratio = sourceRate.toDouble() / target.toDouble()
        val outLength = (mono.size / ratio).toInt().coerceAtLeast(0)
        if (outLength <= 0) return FloatArray(0)
        val out = FloatArray(outLength)
        if (ratio >= 1.0) {
            // Downsample con promedio de caja para evitar aliasing.
            for (i in 0 until outLength) {
                val start = (i * ratio).toInt().coerceIn(0, mono.size - 1)
                val end = ((i + 1) * ratio).toInt().coerceIn(start + 1, mono.size)
                var sum = 0f
                for (j in start until end) sum += mono[j]
                out[i] = sum / (end - start).toFloat()
            }
        } else {
            // Upsample con interpolación lineal.
            for (i in 0 until outLength) {
                val position = i * ratio
                val index = position.toInt().coerceIn(0, mono.size - 1)
                val frac = (position - index).toFloat()
                val a = mono[index]
                val b = if (index + 1 < mono.size) mono[index + 1] else a
                out[i] = a + (b - a) * frac
            }
        }
        return out
    }

    private class GrowableFloatBuffer {
        private var data = FloatArray(32_768)
        private var size = 0

        fun add(value: Float) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }
}
