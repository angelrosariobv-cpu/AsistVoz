package com.asistvoz.app.tile

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.asistvoz.app.audio.VoiceListenerService

/**
 * Tile de Ajustes Rápidos de Android / HyperOS para añadir AsistVoz al panel.
 *
 * Al pulsarlo envía ACTION_PUSH_TO_TALK a VoiceListenerService: limpia el
 * búfer de audio actual, activa el modo prioridad de 5 s (ignora multimedia y
 * wake word) y ejecuta el comando directo que se diga.
 */
class AsistVozTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, VoiceListenerService::class.java)
            .setAction(VoiceListenerService.ACTION_PUSH_TO_TALK)
        runCatching { ContextCompat.startForegroundService(this, intent) }
            .onFailure { error ->
                runCatching { startService(intent) }
                    .onFailure { fallbackError ->
                        android.util.Log.w(
                            TAG,
                            "No se pudo iniciar la escucha rápida desde el Tile",
                            fallbackError ?: error
                        )
                    }
            }
        updateTile()
    }

    private fun updateTile() {
        val tile: Tile = qsTile ?: return
        tile.label = "AsistVoz"
        tile.state = if (VoiceListenerService.isSessionRunning()) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (VoiceListenerService.isSessionRunning()) {
                "Escuchar ahora"
            } else {
                "Toca para escuchar"
            }
        }
        tile.updateTile()
    }

    companion object {
        private const val TAG = "AsistVozTile"
    }
}
