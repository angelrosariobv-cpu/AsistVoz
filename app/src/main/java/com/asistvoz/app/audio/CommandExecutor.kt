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
import android.os.SystemClock
import android.provider.ContactsContract
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.VoiceCommand

/**
 * Ejecuta las acciones de los comandos. Devuelve un texto breve de resultado
 * para mostrarlo como feedback en la UI (también en caso de error).
 *
 * La reproducción de audio se prepara en el hilo principal con prepareAsync()
 * para no bloquear el hilo de reconocimiento y para que los callbacks de
 * MediaPlayer funcionen correctamente.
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
                ActionType.LLAMAR_WHATSAPP -> callWhatsApp(command.value)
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

        // Liberar el micrófono antes de abrir el marcador/llamada.
        pauseMicrophoneForCall()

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
     * Realiza una llamada de voz por WhatsApp.
     *
     * WhatsApp expone una fila en ContactsContract.Data con MIME
     * "vnd.android.cursor.item/vnd.com.whatsapp.voip.call" por cada contacto
     * que permite llamadas VoIP. El _ID de esa fila es el DATA_ID que se añade
     * a Data.CONTENT_URI para abrir la llamada.
     */
    private fun callWhatsApp(rawValue: String): String {
        val targetDigits = normalizePhoneDigits(rawValue)
        if (targetDigits.isEmpty()) {
            val message = "El comando de WhatsApp no tiene un número de teléfono válido."
            showToast(message)
            return message
        }

        if (ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_CONTACTS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            val message = "No se encontró el contacto en WhatsApp. " +
                "Concede el permiso de contactos para buscar contactos de WhatsApp."
            showToast(message)
            return message
        }

        val dataId = findWhatsAppCallDataId(targetDigits)
        if (dataId == null) {
            val message = "No se encontró el contacto en WhatsApp."
            showToast(message)
            return message
        }

        // Depuración visible: confirma el DATA_ID exacto antes de abrir WhatsApp.
        showToast("WhatsApp dataId: $dataId", Toast.LENGTH_SHORT)

        // CRÍTICO: pausar Vosk y liberar el AudioRecord antes de abrir WhatsApp;
        // si el micrófono sigue retenido, HyperOS/WhatsApp no conecta la llamada VoIP.
        pauseMicrophoneForCall()

        return try {
            val uri = Uri.withAppendedPath(ContactsContract.Data.CONTENT_URI, dataId)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, WHATSAPP_CALL_MIME)
                setPackage(WHATSAPP_PACKAGE)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            appContext.startActivity(intent)
            "Llamando por WhatsApp (dataId $dataId)…"
        } catch (e: Exception) {
            val message = "No se encontró el contacto en WhatsApp o no se pudo iniciar la llamada."
            showToast(message)
            message
        }
    }

    /**
     * Respaldo fiable: abre el chat de WhatsApp con el número formado por
     * 507 + los últimos 8 dígitos del número guardado.
     */
    private fun openWhatsAppChat(rawValue: String): String {
        val digits = normalizePhoneDigits(rawValue)
        if (digits.isEmpty()) {
            val message = "El comando de chat de WhatsApp no tiene un número de teléfono válido."
            showToast(message)
            return message
        }

        val last8 = digits.takeLast(PARTIAL_MATCH_DIGITS)
        val phone = "507$last8"
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$phone")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            setPackage(WHATSAPP_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            appContext.startActivity(intent)
            "Abriendo chat de WhatsApp…"
        } catch (e: Exception) {
            val message = "No se pudo abrir el chat de WhatsApp. Comprueba que WhatsApp esté instalado."
            showToast(message)
            message
        }
    }

    /**
     * Busca estrictamente en ContactsContract.Data las filas de llamada VoIP
     * de WhatsApp (MIMETYPE = WHATSAPP_CALL_MIME) y devuelve el _ID (DATA_ID)
     * cuya número coincide con [targetDigits]. Se compara el número completo y,
     * si no hay coincidencia exacta, los últimos 8 dígitos de ambos números.
     */
    private fun findWhatsAppCallDataId(targetDigits: String): String? {
        val targetSuffix = targetDigits.takeLast(PARTIAL_MATCH_DIGITS)
        val projection = arrayOf(
            ContactsContract.Data._ID,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ?"
        val selectionArgs = arrayOf(WHATSAPP_CALL_MIME)

        return try {
            appContext.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(ContactsContract.Data._ID)
                val numberIndex = cursor.getColumnIndexOrThrow(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                var suffixMatch: String? = null

                while (cursor.moveToNext()) {
                    val dataId = cursor.getLong(idIndex).toString()
                    val rowDigits = normalizePhoneDigits(cursor.getString(numberIndex).orEmpty())
                    if (rowDigits.isEmpty()) continue

                    if (rowDigits == targetDigits) {
                        return@use dataId
                    }
                    if (suffixMatch == null &&
                        rowDigits.takeLast(PARTIAL_MATCH_DIGITS) == targetSuffix
                    ) {
                        suffixMatch = dataId
                    }
                }
                suffixMatch
            }
        } catch (e: SecurityException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Pide a VoiceListenerService que pause Vosk y cierre AudioRecord, espera
     * a que el micrófono quede libre y deja un margen de 300 ms antes de que el
     * comando abra la app de llamadas. Debe ejecutarse fuera del hilo de audio
     * del servicio (la cola de comandos de VoiceListenerService lo garantiza).
     */
    private fun pauseMicrophoneForCall() {
        VoiceListenerService.pauseForCall(appContext)

        val deadline = SystemClock.elapsedRealtime() + MAX_MIC_RELEASE_WAIT_MS
        while (!VoiceListenerService.isMicrophoneReleased() &&
            SystemClock.elapsedRealtime() < deadline
        ) {
            try {
                Thread.sleep(MIC_POLL_INTERVAL_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }

        // Margen de seguridad tras liberar el micrófono (AudioRecord + Vosk).
        try {
            Thread.sleep(MIC_RELEASE_MARGIN_MS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun normalizePhoneDigits(raw: String): String =
        raw.filter { it.isDigit() }

    private fun showToast(message: String, duration: Int = Toast.LENGTH_LONG) {
        mainHandler.post {
            Toast.makeText(appContext, message, duration).show()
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
        private const val WHATSAPP_CALL_MIME =
            "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        private const val PARTIAL_MATCH_DIGITS = 8
        private const val MIC_RELEASE_MARGIN_MS = 300L
        private const val MAX_MIC_RELEASE_WAIT_MS = 1500L
        private const val MIC_POLL_INTERVAL_MS = 25L
    }
}
