package com.asistvoz.app.ui

import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Phone
import androidx.compose.ui.graphics.vector.ImageVector
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.VoiceCommand

internal fun actionTitle(action: ActionType): String = when (action) {
    ActionType.LINTERNA_ON -> "Encender linterna"
    ActionType.LINTERNA_OFF -> "Apagar linterna"
    ActionType.LLAMAR_CONTACTO -> "Llamar a un contacto"
    ActionType.LLAMAR_WHATSAPP -> "Llamar por WhatsApp"
    ActionType.ABRIR_CHAT_WHATSAPP -> "Abrir chat de WhatsApp"
    ActionType.ABRIR_APP -> "Abrir una aplicación"
    ActionType.REPRODUCIR_AUDIO -> "Reproducir un audio"
}

internal fun actionShortHint(action: ActionType): String = when (action) {
    ActionType.LINTERNA_ON -> "Enciende el flash de la cámara"
    ActionType.LINTERNA_OFF -> "Apaga el flash de la cámara"
    ActionType.LLAMAR_CONTACTO -> "Llama a un número de teléfono"
    ActionType.LLAMAR_WHATSAPP -> "Llama por voz a un contacto de WhatsApp"
    ActionType.ABRIR_CHAT_WHATSAPP -> "Abre el chat de WhatsApp con ese número (respaldo si la llamada VoIP falla)"
    ActionType.ABRIR_APP -> "Abre una app por su packageName"
    ActionType.REPRODUCIR_AUDIO -> "Reproduce un MP3 o WAV de tu teléfono"
}

internal fun actionIcon(action: ActionType): ImageVector = when (action) {
    ActionType.LINTERNA_ON -> Icons.Default.FlashOn
    ActionType.LINTERNA_OFF -> Icons.Default.FlashOff
    ActionType.LLAMAR_CONTACTO -> Icons.Default.Phone
    ActionType.LLAMAR_WHATSAPP -> Icons.Default.Phone
    ActionType.ABRIR_CHAT_WHATSAPP -> Icons.Default.Chat
    ActionType.ABRIR_APP -> Icons.Default.Apps
    ActionType.REPRODUCIR_AUDIO -> Icons.Default.MusicNote
}

internal fun actionValueSummary(command: VoiceCommand): String = when (command.action) {
    ActionType.LINTERNA_ON, ActionType.LINTERNA_OFF -> "No necesita configuración adicional"
    ActionType.LLAMAR_CONTACTO, ActionType.LLAMAR_WHATSAPP, ActionType.ABRIR_CHAT_WHATSAPP ->
        if (command.value.isBlank()) "Sin número configurado" else "Número: ${command.value}"
    ActionType.ABRIR_APP ->
        if (command.value.isBlank()) "Sin app configurada" else "App: ${command.value}"
    ActionType.REPRODUCIR_AUDIO ->
        if (command.value.isBlank()) "Sin audio configurado" else "Audio: ${audioDisplayName(command.value)}"
}

internal fun audioDisplayName(uriString: String): String {
    val last = runCatching { Uri.parse(uriString).lastPathSegment }.getOrNull()
        ?.let { Uri.decode(it) }
        ?.takeIf { it.isNotBlank() }
    return last ?: "archivo de audio seleccionado"
}
