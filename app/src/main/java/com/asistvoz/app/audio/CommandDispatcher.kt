package com.asistvoz.app.audio

import android.content.Context

/**
 * Instancia única de [CommandExecutor] por proceso para que la escucha de voz,
 * los botones del Panel, el botón «Probar» y la burbuja flotante compartan el
 * mismo estado (especialmente el bucle activo y su parada de emergencia).
 */
object CommandDispatcher {

    @Volatile
    private var executor: CommandExecutor? = null

    fun executor(context: Context): CommandExecutor {
        executor?.let { return it }
        return synchronized(this) {
            executor ?: CommandExecutor(context.applicationContext).also { executor = it }
        }
    }

    fun stopLoop(context: Context): Boolean = executor(context).stopRepeating()
}
