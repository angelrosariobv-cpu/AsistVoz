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

    private const val COPY_BUFFER = 64 * 1024

    fun modelDir(context: Context): File =
        File(context.applicationContext.filesDir, MODEL_DIR_NAME)

    fun speakerModelDir(context: Context): File =
        File(context.applicationContext.filesDir, SPK_DIR_NAME)

    private fun isSpeechModelReady(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, "am/final.mdl").isFile &&
            File(dir, "conf/model.conf").isFile &&
            File(dir, "graph/HCLr.fst").isFile &&
            File(dir, "graph/Gr.fst").isFile &&
            File(dir, "ivector/final.ie").isFile
    }

    fun isSpeakerModelReady(context: Context): Boolean {
        val dir = speakerModelDir(context)
        return File(dir, "final.ext.raw").isFile &&
            File(dir, "mean.vec").isFile &&
            File(dir, "transform.mat").isFile &&
            File(dir, "mfcc.conf").isFile
    }

    fun isModelReady(context: Context): Boolean =
        isSpeechModelReady(context) && isSpeakerModelReady(context)

    /** Alias usado por la capa de presentación: extrae ambos modelos si faltan. */
    fun extractIfNeeded(context: Context): File {
        ensureModelExtracted(context)
        ensureSpeakerModelExtracted(context)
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
     * Garantiza que el modelo de locutor vosk-model-spk-0.4 esté extraído.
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
