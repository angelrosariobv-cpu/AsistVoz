package com.asistvoz.app.ui

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.ui.graphics.vector.ImageVector
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.MacroStep
import com.asistvoz.app.data.ScreenPoint
import com.asistvoz.app.data.TimerValue
import com.asistvoz.app.data.VoiceCommand
import kotlin.math.roundToInt

internal enum class ActionCategory(val label: String) {
    LLAMADAS("Llamadas y WhatsApp"),
    LINTERNA("Linterna"),
    APPS("Apps y multimedia"),
    SONIDO("Sonido y música"),
    TIEMPO("Temporizador y alarma"),
    SISTEMA("Sistema y pantalla"),
    MACRO("Macros / Secuencias")
}

internal fun actionCategory(action: ActionType): ActionCategory = when (action) {
    ActionType.LLAMAR_CONTACTO,
    ActionType.ABRIR_CHAT_WHATSAPP,
    ActionType.MENSAJE_WHATSAPP -> ActionCategory.LLAMADAS

    ActionType.LINTERNA_ON,
    ActionType.LINTERNA_OFF -> ActionCategory.LINTERNA

    ActionType.ABRIR_APP,
    ActionType.ABRIR_URL,
    ActionType.REPRODUCIR_AUDIO,
    ActionType.BUSCAR_MUSICA -> ActionCategory.APPS

    ActionType.MODO_SILENCIO,
    ActionType.MODO_VIBRAR,
    ActionType.MODO_NORMAL,
    ActionType.SUBIR_VOLUMEN,
    ActionType.BAJAR_VOLUMEN,
    ActionType.MUSICA_ANTERIOR,
    ActionType.MUSICA_PLAY_PAUSA,
    ActionType.MUSICA_SIGUIENTE -> ActionCategory.SONIDO

    ActionType.TEMPORIZADOR,
    ActionType.ALARMA -> ActionCategory.TIEMPO

    ActionType.BLOQUEAR_PANTALLA,
    ActionType.MENU_APAGADO,
    ActionType.CAPTURA_PANTALLA,
    ActionType.DESLIZAR_ABAJO,
    ActionType.CLICK_PANTALLA -> ActionCategory.SISTEMA

    ActionType.MACRO -> ActionCategory.MACRO
}

internal fun actionTitle(action: ActionType): String = when (action) {
    ActionType.LINTERNA_ON -> "Encender linterna"
    ActionType.LINTERNA_OFF -> "Apagar linterna"
    ActionType.LLAMAR_CONTACTO -> "Llamar a un contacto"
    ActionType.ABRIR_CHAT_WHATSAPP -> "Abrir contacto (WhatsApp)"
    ActionType.MENSAJE_WHATSAPP -> "Mensaje rápido (WhatsApp)"
    ActionType.ABRIR_APP -> "Abrir una aplicación"
    ActionType.ABRIR_URL -> "Abrir página web / enlace"
    ActionType.REPRODUCIR_AUDIO -> "Reproducir un audio"
    ActionType.BUSCAR_MUSICA -> "Buscar música"
    ActionType.BLOQUEAR_PANTALLA -> "Bloquear pantalla"
    ActionType.MENU_APAGADO -> "Menú de apagado"
    ActionType.CAPTURA_PANTALLA -> "Captura de pantalla"
    ActionType.DESLIZAR_ABAJO -> "Deslizar pantalla abajo"
    ActionType.CLICK_PANTALLA -> "Click en pantalla"
    ActionType.MODO_SILENCIO -> "Modo silencio"
    ActionType.MODO_VIBRAR -> "Modo vibración"
    ActionType.MODO_NORMAL -> "Modo normal"
    ActionType.SUBIR_VOLUMEN -> "Subir volumen"
    ActionType.BAJAR_VOLUMEN -> "Bajar volumen"
    ActionType.MUSICA_SIGUIENTE -> "Siguiente canción"
    ActionType.MUSICA_ANTERIOR -> "Canción anterior"
    ActionType.MUSICA_PLAY_PAUSA -> "Reproducir / pausar música"
    ActionType.TEMPORIZADOR -> "Temporizador"
    ActionType.ALARMA -> "Alarma"
    ActionType.MACRO -> "Macro / Secuencia"
}

internal fun actionShortHint(action: ActionType): String = when (action) {
    ActionType.LINTERNA_ON -> "Enciende el flash de la cámara"
    ActionType.LINTERNA_OFF -> "Apaga el flash de la cámara"
    ActionType.LLAMAR_CONTACTO -> "Llama a un número de teléfono"
    ActionType.ABRIR_CHAT_WHATSAPP -> "Abre el chat de WhatsApp con el número guardado"
    ActionType.MENSAJE_WHATSAPP -> "Abre WhatsApp con un mensaje preescrito"
    ActionType.ABRIR_APP -> "Abre una app por su packageName"
    ActionType.ABRIR_URL -> "Abre una página web o enlace (YouTube Music, etc.)"
    ActionType.REPRODUCIR_AUDIO -> "Reproduce un MP3 o WAV de tu teléfono"
    ActionType.BUSCAR_MUSICA -> "Busca y reproduce una canción o playlist"
    ActionType.BLOQUEAR_PANTALLA -> "Bloquea la pantalla (requiere accesibilidad)"
    ActionType.MENU_APAGADO -> "Abre el menú de energía para apagar o reiniciar"
    ActionType.CAPTURA_PANTALLA -> "Toma una captura de pantalla (requiere accesibilidad)"
    ActionType.DESLIZAR_ABAJO -> "Desliza hacia abajo para bajar o siguiente video (requiere accesibilidad)"
    ActionType.CLICK_PANTALLA -> "Toca un punto exacto de la pantalla (requiere accesibilidad)"
    ActionType.MODO_SILENCIO -> "Silencia el teléfono (requiere acceso a No molestar)"
    ActionType.MODO_VIBRAR -> "Pone el teléfono en vibración"
    ActionType.MODO_NORMAL -> "Restaura el timbre normal"
    ActionType.SUBIR_VOLUMEN -> "Sube el volumen de música o multimedia"
    ActionType.BAJAR_VOLUMEN -> "Baja el volumen de música o multimedia"
    ActionType.MUSICA_SIGUIENTE -> "Salta a la siguiente canción"
    ActionType.MUSICA_ANTERIOR -> "Salta a la canción anterior"
    ActionType.MUSICA_PLAY_PAUSA -> "Alterna entre reproducir y pausar"
    ActionType.TEMPORIZADOR -> "Minutos directos (5) o con unidad (5m, 30s)"
    ActionType.ALARMA -> "Programa una alarma a la hora indicada"
    ActionType.MACRO -> "Ejecuta varios pasos en orden con pausas"
}

internal fun actionIcon(action: ActionType): ImageVector = when (action) {
    ActionType.LINTERNA_ON -> Icons.Default.FlashOn
    ActionType.LINTERNA_OFF -> Icons.Default.FlashOff
    ActionType.LLAMAR_CONTACTO -> Icons.Default.Phone
    ActionType.ABRIR_CHAT_WHATSAPP -> Icons.Default.Chat
    ActionType.MENSAJE_WHATSAPP -> Icons.Default.Send
    ActionType.ABRIR_APP -> Icons.Default.Apps
    ActionType.ABRIR_URL -> Icons.Default.Language
    ActionType.REPRODUCIR_AUDIO -> Icons.Default.MusicNote
    ActionType.BUSCAR_MUSICA -> Icons.Default.Search
    ActionType.BLOQUEAR_PANTALLA -> Icons.Default.Lock
    ActionType.MENU_APAGADO -> Icons.Default.PowerSettingsNew
    ActionType.CAPTURA_PANTALLA -> Icons.Default.PhotoCamera
    ActionType.DESLIZAR_ABAJO -> Icons.Default.KeyboardArrowDown
    ActionType.CLICK_PANTALLA -> Icons.Default.TouchApp
    ActionType.MODO_SILENCIO -> Icons.Default.NotificationsOff
    ActionType.MODO_VIBRAR -> Icons.Default.Vibration
    ActionType.MODO_NORMAL -> Icons.Default.Notifications
    ActionType.SUBIR_VOLUMEN -> Icons.Default.VolumeUp
    ActionType.BAJAR_VOLUMEN -> Icons.Default.VolumeDown
    ActionType.MUSICA_SIGUIENTE -> Icons.Default.SkipNext
    ActionType.MUSICA_ANTERIOR -> Icons.Default.SkipPrevious
    ActionType.MUSICA_PLAY_PAUSA -> Icons.Default.PlayArrow
    ActionType.TEMPORIZADOR -> Icons.Default.Timer
    ActionType.ALARMA -> Icons.Default.Alarm
    ActionType.MACRO -> Icons.Default.List
}

internal fun actionValueSummary(command: VoiceCommand): String = when (command.action) {
    ActionType.LINTERNA_ON,
    ActionType.LINTERNA_OFF,
    ActionType.BLOQUEAR_PANTALLA,
    ActionType.MENU_APAGADO,
    ActionType.CAPTURA_PANTALLA,
    ActionType.DESLIZAR_ABAJO,
    ActionType.MODO_SILENCIO,
    ActionType.MODO_VIBRAR,
    ActionType.MODO_NORMAL,
    ActionType.SUBIR_VOLUMEN,
    ActionType.BAJAR_VOLUMEN,
    ActionType.MUSICA_SIGUIENTE,
    ActionType.MUSICA_ANTERIOR,
    ActionType.MUSICA_PLAY_PAUSA -> "No necesita configuración adicional"

    ActionType.LLAMAR_CONTACTO, ActionType.ABRIR_CHAT_WHATSAPP ->
        if (command.value.isBlank()) "Sin número configurado" else "Número: ${command.value}"

    ActionType.MENSAJE_WHATSAPP -> {
        val number = command.value.substringBefore('|').trim()
        val message = command.value.substringAfter('|', "").trim()
        when {
            number.isEmpty() -> "Sin número configurado"
            message.isEmpty() -> "Número: $number"
            else -> "Número: $number · Mensaje: $message"
        }
    }

    ActionType.ABRIR_APP ->
        if (command.value.isBlank()) "Sin app configurada" else "App: ${command.value}"

    ActionType.ABRIR_URL ->
        if (command.value.isBlank()) "Sin URL configurada" else "URL: ${command.value}"

    ActionType.CLICK_PANTALLA -> {
        val point = ScreenPoint.parse(command.value)
        if (point == null) {
            "Sin punto configurado"
        } else {
            val x = (point.xPercent * 100f).roundToInt()
            val y = (point.yPercent * 100f).roundToInt()
            "Punto: $x %, $y % (${point.format()})"
        }
    }

    ActionType.REPRODUCIR_AUDIO ->
        if (command.value.isBlank()) "Sin audio configurado" else "Audio: ${audioDisplayName(command.value)}"

    ActionType.BUSCAR_MUSICA ->
        if (command.value.isBlank()) "Sin búsqueda configurada" else "Buscar: ${command.value}"

    ActionType.TEMPORIZADOR ->
        if (command.value.isBlank()) {
            "Sin duración configurada"
        } else {
            "Duración: ${TimerValue.describe(command.value)}"
        }

    ActionType.ALARMA ->
        if (command.value.isBlank()) "Sin hora configurada" else "Hora: ${command.value}"

    ActionType.MACRO -> {
        val steps = MacroStep.parseList(command.value)
        if (steps.isEmpty()) {
            "Secuencia: 0 pasos"
        } else {
            val detail = steps.mapIndexed { index, step ->
                val title = ActionType.entries.firstOrNull { it.name == step.actionType }
                    ?.let { actionTitle(it) }
                    ?: step.actionType
                "Paso ${index + 1}: $title"
            }.joinToString(" → ")
            "Secuencia: ${steps.size} pasos ($detail)"
        }
    }
}

internal fun audioDisplayName(uriString: String): String {
    val last = runCatching { Uri.parse(uriString).lastPathSegment }.getOrNull()
        ?.let { Uri.decode(it) }
        ?.takeIf { it.isNotBlank() }
    return last ?: "archivo de audio seleccionado"
}
