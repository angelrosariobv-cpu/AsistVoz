package com.asistvoz.app.audio

import android.content.Context
import android.content.res.AssetManager
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Extrae el modelo Vosk desde assets/model-es a filesDir/model-es en el primer
 * arranque. La extracción se hace en una carpeta temporal y se renombra al
 * final para no dejar un modelo a medio copiar si la app se cierra.
 */
object ModelInstaller {

    private const val ASSET_ROOT = "model-es"
    private const val MODEL_DIR_NAME = "model-es"
    private const val TEMP_DIR_NAME = "model-es.tmp"
    private const val COPY_BUFFER = 64 * 1024

    fun modelDir(context: Context): File = File(context.applicationContext.filesDir, MODEL_DIR_NAME)

    fun isModelReady(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, "am/final.mdl").isFile &&
            File(dir, "conf/model.conf").isFile &&
            File(dir, "graph/HCLr.fst").isFile &&
            File(dir, "graph/Gr.fst").isFile &&
            File(dir, "ivector/final.ie").isFile
    }

    /** Alias usado por la capa de presentación. */
    fun extractIfNeeded(context: Context): File = ensureModelExtracted(context)

    /**
     * Garantiza que el modelo esté extraído. Si ya existe y está completo no
     * vuelve a copiarlo. Lanza IOException si los assets no contienen el modelo.
     */
    @Synchronized
    fun ensureModelExtracted(context: Context): File {
        val appContext = context.applicationContext
        val target = modelDir(appContext)
        if (isModelReady(appContext)) return target

        val assets = appContext.assets
        val rootChildren = try {
            assets.list(ASSET_ROOT)
        } catch (e: IOException) {
            throw IOException("No se pudo leer assets/$ASSET_ROOT: ${e.message}", e)
        }
        if (rootChildren.isNullOrEmpty()) {
            throw IOException(
                "No se encontró el modelo de voz en assets/model-es. " +
                    "Compila con el workflow de GitHub Actions para incluirlo."
            )
        }

        val temp = File(appContext.filesDir, TEMP_DIR_NAME)
        if (temp.exists()) temp.deleteRecursively()
        target.deleteRecursively()
        if (!temp.mkdirs()) {
            throw IOException("No se pudo crear la carpeta temporal del modelo.")
        }

        copyAssetDirectory(assets, ASSET_ROOT, temp)

        if (!temp.renameTo(target)) {
            // En algunos sistemas de archivos el rename falla; copiamos como alternativa.
            temp.copyRecursively(target, overwrite = true)
            temp.deleteRecursively()
        }

        if (!isModelReady(appContext)) {
            target.deleteRecursively()
            throw IOException(
                "El modelo de voz extraído está incompleto. " +
                    "Vuelve a instalar una compilación que incluya vosk-model-small-es-0.42."
            )
        }
        return target
    }

    private fun copyAssetDirectory(assets: AssetManager, assetPath: String, destination: File) {
        val children = assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            // AssetManager.list devuelve vacío tanto para carpetas vacías como para archivos.
            // En el modelo Vosk no hay carpetas vacías relevantes, así que lo tratamos como archivo.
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
