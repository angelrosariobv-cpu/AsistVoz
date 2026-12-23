package com.asistvoz.app.audio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.VoiceCommand

/**
 * Ejecuta las acciones de los comandos. Devuelve un texto breve de resultado
 * para mostrarlo como feedback en la UI (también en caso de error).
 *
 * La reproducción de audio se prepara en el hilo principal con prepareAsync()
 * para que los callbacks de MediaPlayer funcionen correctamente.
 */
class CommandExecutor(context: Context) {

    private val appContext = context.applicationContext
    private val cameraManager: CameraManager? by lazy {
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    }
    private val mainHandler = Handler(Looper.getMainLooper())

    // Solo se accede desde el hilo principal.
    private var currentPlayer: MediaPlayer? = null

    fun execute(command: VoiceCommand): String {
        return try {
            when (command.action) {
                ActionType.LINTERNA_ON -> setTorch(true)
                ActionType.LINTERNA_OFF -> setTorch(false)
                ActionType.LLAMAR_CONTACTO -> callNumber(command.value)
                ActionType.ABRIR_CHAT_WHATSAPP -> openWhatsAppChat(command.value)
                ActionType.ABRIR_APP -> openApp(command.value)
                ActionType.REPRODUCIR_AUDIO -> playAudio(command.value)
            }
        } catch (e: SecurityException) {
            "Permiso denegado: ${e.message ?: command.action.name.lowercase()}."
        } catch (e: Exception) {
            e.message?.takeIf { it.isNotBlank() }
                ?: "No se pudo ejecutar ${command.action.name.lowercase()}."
        }
    }

    private fun setTorch(enabled: Boolean): String {
        val manager = cameraManager ?: return "Este dispositivo no tiene servicio de cámara."
        val cameraId = findFlashCameraId(manager) ?: return "Este dispositivo no tiene flash."
        return try {
            manager.setTorchMode(cameraId, enabled)
            if (enabled) "Linterna encendida" else "Linterna apagada"
        } catch (e: CameraAccessException) {
            "No se pudo ${if (enabled) "encender" else "apagar"} la linterna: la cámara está en uso."
        } catch (e: IllegalArgumentException) {
            "Este dispositivo no permite controlar el flash."
        } catch (e: SecurityException) {
            "El sistema no permitió usar el flash."
        }
    }

    private fun findFlashCameraId(manager: CameraManager): String? {
        return try {
            manager.cameraIdList.firstOrNull { id ->
                val characteristics = manager.getCameraCharacteristics(id)
                characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: CameraAccessException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    private fun callNumber(rawValue: String): String {
        val phone = rawValue.trim().filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (phone.isEmpty()) return "El comando de llamada no tiene un número válido."
        val uri = Uri.fromParts("tel", phone, null)

        val canCall = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        return if (canCall) {
            appContext.startActivity(
                Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Llamando a $phone…"
        } else {
            // Sin CALL_PHONE no se puede usar ACTION_CALL: abrimos el marcador para
            // que el usuario solo tenga que pulsar llamar.
            appContext.startActivity(
                Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "Permiso de llamadas no concedido; se abrió el marcador con $phone."
        }
    }

    /**
     * Abre directamente el chat de WhatsApp con el número guardado.
     *
     * Si el número ya incluye el código de país de Panamá (507) o supera los
     * 8 dígitos (se asume que ya trae otro código de país), se conserva tal
     * cual. Si es un número local de 8 dígitos o menos, se le antepone 507.
     */
    private fun openWhatsAppChat(rawValue: String): String {
        val digits = normalizePhoneDigits(rawValue)
        if (digits.isEmpty()) {
            val message = "El comando de WhatsApp no tiene un número de teléfono válido."
            showToast(message)
            return message
        }

        val phone = buildWhatsAppPhone(digits)
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$phone")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(WHATSAPP_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(intent)
            "Abriendo contacto de WhatsApp…"
        } catch (e: Exception) {
            val message = "No se pudo abrir WhatsApp. Comprueba que esté instalado."
            showToast(message)
            message
        }
    }

    private fun buildWhatsAppPhone(rawDigits: String): String {
        return if (rawDigits.startsWith(PANAMA_COUNTRY_CODE) ||
            rawDigits.length > WHATSAPP_LOCAL_DIGITS
        ) {
            rawDigits
        } else {
            "$PANAMA_COUNTRY_CODE$rawDigits"
        }
    }

    private fun normalizePhoneDigits(raw: String): String =
        raw.filter { it.isDigit() }

    private fun showToast(message: String) {
        mainHandler.post {
            Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun openApp(rawPackage: String): String {
        val packageName = rawPackage.trim()
        if (packageName.isEmpty()) return "El comando no tiene una app configurada."
        val launchIntent = appContext.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "No se encontró la app $packageName en este dispositivo."
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(launchIntent)
        return "Abriendo $packageName…"
    }

    private fun playAudio(rawUri: String): String {
        val value = rawUri.trim()
        if (value.isEmpty()) return "El comando no tiene un archivo de audio configurado."
        val uri = Uri.parse(value)

        mainHandler.post {
            stopCurrentPlayer()
            val player = MediaPlayer()
            currentPlayer = player
            try {
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                player.setDataSource(appContext, uri)
                player.setOnPreparedListener { mp ->
                    if (currentPlayer === mp) {
                        mp.start()
                        VoiceStateStore.setFeedback("Reproduciendo audio.")
                    }
                }
                player.setOnCompletionListener { mp -> releasePlayer(mp) }
                player.setOnErrorListener { mp, _, _ ->
                    releasePlayer(mp)
                    VoiceStateStore.setFeedback("No se pudo reproducir el audio seleccionado.")
                    true
                }
                player.prepareAsync()
            } catch (e: Exception) {
                releasePlayer(player)
                VoiceStateStore.setFeedback(
                    "No se pudo reproducir el audio: " +
                        (e.message?.takeIf { it.isNotBlank() } ?: "archivo no disponible.")
                )
            }
        }
        return "Preparando audio…"
    }

    /** Debe llamarse en el hilo principal. */
    private fun stopCurrentPlayer() {
        currentPlayer?.let { player ->
            currentPlayer = null
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }

    /** Debe llamarse en el hilo principal. */
    private fun releasePlayer(player: MediaPlayer) {
        if (currentPlayer === player) currentPlayer = null
        runCatching { player.release() }
    }

    /** Libera el reproductor al destruirse el servicio. */
    fun release() {
        mainHandler.post { stopCurrentPlayer() }
    }

    companion object {
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val PANAMA_COUNTRY_CODE = "507"
        private const val WHATSAPP_LOCAL_DIGITS = 8
    }
}
