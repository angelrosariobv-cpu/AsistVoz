package com.asistvoz.app.audio

import android.content.Context
import org.vosk.SpeakerModel
import java.io.IOException

/**
 * Mantiene una única instancia de [SpeakerModel] (vosk-model-spk-0.4)
 * reutilizable por el reconocimiento en vivo y por la calibración de la
 * Llave de voz. El modelo es de solo lectura y se mantiene en memoria durante
 * toda la vida del proceso.
 */
object SpeakerModelHolder {

    @Volatile
    private var cached: SpeakerModel? = null

    @Synchronized
    fun get(context: Context): SpeakerModel {
        cached?.let { return it }
        val appContext = context.applicationContext
        if (!ModelInstaller.isSpeakerModelReady(appContext)) {
            ModelInstaller.ensureSpeakerModelExtracted(appContext)
        }
        val dir = ModelInstaller.speakerModelDir(appContext)
        if (!ModelInstaller.isSpeakerModelReady(appContext)) {
            throw IOException(
                "El modelo de locutor vosk-model-spk-0.4 no está listo. " +
                    "Abre la app para extraerlo de nuevo."
            )
        }
        val loaded = SpeakerModel(dir.absolutePath)
        cached = loaded
        return loaded
    }
}
