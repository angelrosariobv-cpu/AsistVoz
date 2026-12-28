package com.asistvoz.app.audio

import android.content.Context
import android.content.res.AssetManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Extrae los modelos Vosk desde assets a filesDir en el primer arranque:
 * - assets/model-es -> filesDir/model-es (vosk-model-small-es-0.42).
 * - assets/vosk-model-spk-0.4 -> filesDir/vosk-model-spk-0.4 (locutor).
 *
 * La extracción se hace en una carpeta temporal y se renombra al final para
 * no dejar un modelo a medio copiar si la app se cierra.
 */
object ModelInstaller {

    private const val ASSET_ROOT = "model-es"
    private const val MODEL_DIR_NAME = "model-es"
    private const val TEMP_DIR_NAME = "model-es.tmp"

    private const val SPK_ASSET_ROOT = "vosk-model-spk-0.4"
    private const val SPK_DIR_NAME = "vosk-model-spk-0.4"
    private const val SPK_TEMP_DIR_NAME = "vosk-model-spk-0.4.tmp"

    // Nuevo modelo de embeddings de voz para sherpa-onnx (Llave de voz v1.0.33).
    private const val SHERPA_ASSET_ROOT = "speaker"
    private const val SHERPA_DIR_NAME = "speaker"
    private const val SHERPA_TEMP_DIR_NAME = "speaker.tmp"
    const val SHERPA_SPEAKER_MODEL_FILE =
        "3dspeaker_speech_campplus_sv_zh-cn_16k-common.onnx"
    private const val SHERPA_MIN_BYTES = 10L * 1024 * 1024

    private const val COPY_BUFFER = 64 * 1024

    fun modelDir(context: Context): File =
        File(context.applicationContext.filesDir, MODEL_DIR_NAME)

    fun speakerModelDir(context: Context): File =
        File(context.applicationContext.filesDir, SPK_DIR_NAME)

    fun sherpaModelDir(context: Context): File =
        File(context.applicationContext.filesDir, SHERPA_DIR_NAME)

    fun sherpaModelFile(context: Context): File =
        File(sherpaModelDir(context), SHERPA_SPEAKER_MODEL_FILE)

    fun isSpeechModelReady(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, "am/final.mdl").isFile &&
            File(dir, "conf/model.conf").isFile &&
            File(dir, "graph/HCLr.fst").isFile &&
            File(dir, "graph/Gr.fst").isFile &&
            File(dir, "ivector/final.ie").isFile
    }

    /** Modelo ONNX de embeddings de voz extraído a filesDir/speaker/. */
    fun isSherpaSpeakerModelReady(context: Context): Boolean {
        val file = sherpaModelFile(context)
        return file.isFile && file.length() > SHERPA_MIN_BYTES
    }

    fun isSpeakerModelReady(context: Context): Boolean {
        val dir = speakerModelDir(context)
        return File(dir, "final.ext.raw").isFile &&
            File(dir, "mean.vec").isFile &&
            File(dir, "transform.mat").isFile &&
            File(dir, "mfcc.conf").isFile
    }

    fun isModelReady(context: Context): Boolean = isSpeechModelReady(context)

    /**
     * Alias usado por la capa de presentación: extrae el modelo de voz y el
     * modelo de embeddings de sherpa-onnx si faltan (siempre desde IO).
     */
    fun extractIfNeeded(context: Context): File {
        ensureModelExtracted(context)
        ensureSherpaSpeakerModelExtracted(context)
        return modelDir(context)
    }

    /**
     * Garantiza que el modelo de reconocimiento esté extraído. Si ya existe y
     * está completo no vuelve a copiarlo. Lanza IOException si falta en assets.
     */
    @Synchronized
    fun ensureModelExtracted(context: Context): File = extractAssetDirectory(
        context = context,
        assetRoot = ASSET_ROOT,
        targetName = MODEL_DIR_NAME,
        tempName = TEMP_DIR_NAME,
        readyCheck = { ctx -> isSpeechModelReady(ctx) },
        description = "vosk-model-small-es-0.42"
    )

    /**
     * Garantiza que el modelo ONNX de embeddings de voz de sherpa-onnx esté
     * extraído en filesDir/speaker/.
     */
    @Synchronized
    fun ensureSherpaSpeakerModelExtracted(context: Context): File = extractAssetDirectory(
        context = context,
        assetRoot = SHERPA_ASSET_ROOT,
        targetName = SHERPA_DIR_NAME,
        tempName = SHERPA_TEMP_DIR_NAME,
        readyCheck = { ctx -> isSherpaSpeakerModelReady(ctx) },
        description = "sherpa-onnx $SHERPA_SPEAKER_MODEL_FILE"
    )

    /**
     * Garantiza que el modelo de locutor vosk-model-spk-0.4 esté extraído.
     * Se conserva solo por compatibilidad con código heredado; el flujo de
     * escucha v1.0.33 ya no lo usa.
     */
    @Synchronized
    fun ensureSpeakerModelExtracted(context: Context): File = extractAssetDirectory(
        context = context,
        assetRoot = SPK_ASSET_ROOT,
        targetName = SPK_DIR_NAME,
        tempName = SPK_TEMP_DIR_NAME,
        readyCheck = { ctx -> isSpeakerModelReady(ctx) },
        description = "vosk-model-spk-0.4"
    )

    @Synchronized
    private fun extractAssetDirectory(
        context: Context,
        assetRoot: String,
        targetName: String,
        tempName: String,
        readyCheck: (Context) -> Boolean,
        description: String
    ): File {
        val appContext = context.applicationContext
        val target = File(appContext.filesDir, targetName)
        if (readyCheck(appContext)) return target

        val assets = appContext.assets
        val rootChildren = try {
            assets.list(assetRoot)
        } catch (e: IOException) {
            throw IOException("No se pudo leer assets/$assetRoot: ${e.message}", e)
        }
        if (rootChildren.isNullOrEmpty()) {
            throw IOException(
                "No se encontró el modelo $description en assets/$assetRoot. " +
                    "Compila con el workflow de GitHub Actions para incluirlo."
            )
        }

        val temp = File(appContext.filesDir, tempName)
        if (temp.exists()) temp.deleteRecursively()
        target.deleteRecursively()
        if (!temp.mkdirs()) {
            throw IOException("No se pudo crear la carpeta temporal del modelo.")
        }

        copyAssetDirectory(assets, assetRoot, temp)

        if (!temp.renameTo(target)) {
            // En algunos sistemas de archivos el rename falla; copiamos como alternativa.
            temp.copyRecursively(target, overwrite = true)
            temp.deleteRecursively()
        }

        if (!readyCheck(appContext)) {
            target.deleteRecursively()
            throw IOException(
                "El modelo extraído ($description) está incompleto. " +
                    "Vuelve a instalar una compilación que lo incluya."
            )
        }
        return target
    }

    private fun copyAssetDirectory(assets: AssetManager, assetPath: String, destination: File) {
        val children = assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            // AssetManager.list devuelve vacío tanto para carpetas vacías como para archivos.
            // En los modelos Vosk no hay carpetas vacías relevantes, así que lo tratamos como archivo.
            destination.parentFile?.mkdirs()
            assets.open(assetPath).use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output, COPY_BUFFER)
                }
            }
            return
        }
        destination.mkdirs()
        for (child in children) {
            copyAssetDirectory(assets, "$assetPath/$child", File(destination, child))
        }
    }
}
