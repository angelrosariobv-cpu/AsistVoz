package com.asistvoz.app.ui

import android.content.Context
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.material.icons.filled.WbSunny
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
    ActionType.MENSAJE_WHATSAPP,
    ActionType.BUSCAR_GRUPO_WHATSAPP -> ActionCategory.LLAMADAS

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

    ActionType.ENCENDER_PANTALLA,
    ActionType.WAKE_AND_OPEN_LOCKSCREEN,
    ActionType.KEEP_SCREEN_ON,
    ActionType.ALLOW_SCREEN_OFF,
    ActionType.BLOQUEAR_PANTALLA,
    ActionType.MENU_APAGADO,
    ActionType.CAPTURA_PANTALLA,
    ActionType.DESLIZAR_ABAJO,
    ActionType.DESLIZAR_ARRIBA,
    ActionType.CLICK_PANTALLA,
    ActionType.DOBLE_CLICK_PANTALLA,
    ActionType.CLICK_MANTENIDO -> ActionCategory.SISTEMA

    ActionType.MACRO -> ActionCategory.MACRO
}

internal fun actionTitle(action: ActionType): String = when (action) {
    ActionType.LINTERNA_ON -> "Encender linterna"
    ActionType.LINTERNA_OFF -> "Apagar linterna"
    ActionType.LLAMAR_CONTACTO -> "Llamar a un contacto"
    ActionType.ABRIR_CHAT_WHATSAPP -> "Abrir contacto (WhatsApp)"
    ActionType.MENSAJE_WHATSAPP -> "Mensaje rápido (WhatsApp)"
    ActionType.BUSCAR_GRUPO_WHATSAPP -> "Buscar grupo (WhatsApp)"
    ActionType.ABRIR_APP -> "Abrir una aplicación"
    ActionType.ABRIR_URL -> "Abrir página web / enlace"
    ActionType.REPRODUCIR_AUDIO -> "Reproducir un audio"
    ActionType.BUSCAR_MUSICA -> "Buscar música"
    ActionType.ENCENDER_PANTALLA -> "Encender pantalla"
    ActionType.WAKE_AND_OPEN_LOCKSCREEN -> "Encender y mostrar desbloqueo"
    ActionType.KEEP_SCREEN_ON -> "Mantener pantalla encendida"
    ActionType.ALLOW_SCREEN_OFF -> "Permitir apagar pantalla"
    ActionType.BLOQUEAR_PANTALLA -> "Bloquear pantalla"
    ActionType.MENU_APAGADO -> "Menú de apagado"
    ActionType.CAPTURA_PANTALLA -> "Captura de pantalla"
    ActionType.DESLIZAR_ABAJO -> "Deslizar pantalla abajo"
    ActionType.DESLIZAR_ARRIBA -> "Deslizar pantalla arriba"
    ActionType.CLICK_PANTALLA -> "Click en pantalla"
    ActionType.DOBLE_CLICK_PANTALLA -> "Doble click en pantalla"
    ActionType.CLICK_MANTENIDO -> "Click mantenido"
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
    ActionType.BUSCAR_GRUPO_WHATSAPP -> "Abre WhatsApp y busca un grupo por su nombre exacto (requiere accesibilidad)"
    ActionType.ABRIR_APP -> "Abre una app por su packageName"
    ActionType.ABRIR_URL -> "Abre una página web o enlace (YouTube Music, etc.)"
    ActionType.REPRODUCIR_AUDIO -> "Reproduce un MP3 o WAV de tu teléfono"
    ActionType.BUSCAR_MUSICA -> "Busca y reproduce una canción o playlist"
    ActionType.ENCENDER_PANTALLA -> "Despierta la pantalla con un wake lock temporal de 3 s"
    ActionType.WAKE_AND_OPEN_LOCKSCREEN ->
        "Enciende la pantalla y desliza el bloqueo hacia arriba sin teclear PIN (requiere accesibilidad)"
    ActionType.KEEP_SCREEN_ON ->
        "Mantiene la pantalla encendida con un WakeLock dedicado hasta 30 min (se libera al detener la escucha)"
    ActionType.ALLOW_SCREEN_OFF ->
        "Libera la pantalla fija y devuelve el tiempo normal de suspensión"
    ActionType.BLOQUEAR_PANTALLA -> "Bloquea la pantalla (requiere accesibilidad)"
    ActionType.MENU_APAGADO -> "Abre el menú de energía para apagar o reiniciar"
    ActionType.CAPTURA_PANTALLA -> "Toma una captura de pantalla (requiere accesibilidad)"
    ActionType.DESLIZAR_ABAJO -> "Desliza hacia abajo para bajar o siguiente video (requiere accesibilidad)"
    ActionType.DESLIZAR_ARRIBA -> "Desliza hacia arriba para avanzar al siguiente video o contenido (requiere accesibilidad)"
    ActionType.CLICK_PANTALLA -> "Toca un punto exacto de la pantalla (requiere accesibilidad)"
    ActionType.DOBLE_CLICK_PANTALLA -> "Toca dos veces un punto exacto de la pantalla (requiere accesibilidad)"
    ActionType.CLICK_MANTENIDO -> "Mantiene pulsado un punto exacto de la pantalla (requiere accesibilidad)"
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
    ActionType.BUSCAR_GRUPO_WHATSAPP -> Icons.Default.Group
    ActionType.ABRIR_APP -> Icons.Default.Apps
    ActionType.ABRIR_URL -> Icons.Default.Language
    ActionType.REPRODUCIR_AUDIO -> Icons.Default.MusicNote
    ActionType.BUSCAR_MUSICA -> Icons.Default.Search
    ActionType.ENCENDER_PANTALLA -> Icons.Default.WbSunny
    ActionType.WAKE_AND_OPEN_LOCKSCREEN -> Icons.Default.WbSunny
    ActionType.KEEP_SCREEN_ON -> Icons.Default.WbSunny
    ActionType.ALLOW_SCREEN_OFF -> Icons.Default.PowerSettingsNew
    ActionType.BLOQUEAR_PANTALLA -> Icons.Default.Lock
    ActionType.MENU_APAGADO -> Icons.Default.PowerSettingsNew
    ActionType.CAPTURA_PANTALLA -> Icons.Default.PhotoCamera
    ActionType.DESLIZAR_ABAJO -> Icons.Default.KeyboardArrowDown
    ActionType.DESLIZAR_ARRIBA -> Icons.Default.KeyboardArrowUp
    ActionType.CLICK_PANTALLA -> Icons.Default.TouchApp
    ActionType.DOBLE_CLICK_PANTALLA -> Icons.Default.TouchApp
    ActionType.CLICK_MANTENIDO -> Icons.Default.TouchApp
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

internal fun resolveAppLabel(context: Context, packageName: String): String? {
    val pkg = packageName.trim()
    if (pkg.isEmpty()) return null
    return runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString().trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
}

/**
 * Resumen legible de una acción y su valor. Se usa en los pasos de MACRO y en
 * la tarjeta del comando para mostrar nombres comprensibles en lugar del
 * código o packageName crudo.
 */
internal fun actionStepSummary(
    action: ActionType,
    value: String,
    appLabelResolver: (String) -> String? = { null }
): String = when (action) {
    ActionType.LINTERNA_ON -> "Encender linterna"
    ActionType.LINTERNA_OFF -> "Apagar linterna"
    ActionType.LLAMAR_CONTACTO -> "Llamar: ${value.ifBlank { "sin número" }}"
    ActionType.ABRIR_CHAT_WHATSAPP -> "WhatsApp: ${value.ifBlank { "sin número" }}"
    ActionType.MENSAJE_WHATSAPP -> {
        val number = value.substringBefore('|').trim()
        val message = value.substringAfter('|', "").trim()
        when {
            number.isEmpty() -> "Mensaje WhatsApp: sin número"
            message.isEmpty() -> "Mensaje WhatsApp: $number"
            else -> "Mensaje WhatsApp: $number · $message"
        }
    }

    ActionType.BUSCAR_GRUPO_WHATSAPP ->
        "Buscar grupo WhatsApp: ${value.ifBlank { "sin nombre" }}"

    ActionType.ABRIR_APP -> {
        val pkg = value.trim()
        if (pkg.isEmpty()) {
            "Abrir app: sin configurar"
        } else {
            val label = appLabelResolver(pkg)?.takeIf { it.isNotBlank() }
            "Abrir app: ${label ?: pkg}"
        }
    }

    ActionType.ABRIR_URL -> "Abrir enlace: ${value.ifBlank { "sin URL" }}"

    ActionType.REPRODUCIR_AUDIO ->
        "Reproducir audio: ${if (value.isBlank()) "sin audio" else audioDisplayName(value)}"

    ActionType.BUSCAR_MUSICA -> "Buscar música: ${value.ifBlank { "sin búsqueda" }}"

    ActionType.TEMPORIZADOR ->
        "Temporizador: ${if (value.isBlank()) "sin duración" else TimerValue.describe(value)}"

    ActionType.ALARMA -> "Alarma: ${value.ifBlank { "sin hora" }}"

    ActionType.CLICK_PANTALLA -> {
        val point = ScreenPoint.parse(value)
        if (point == null) {
            "Click en pantalla: sin punto"
        } else {
            val x = (point.xPercent * 100f).roundToInt()
            val y = (point.yPercent * 100f).roundToInt()
            "Click en pantalla: $x%, $y%"
        }
    }

    ActionType.DOBLE_CLICK_PANTALLA -> {
        val point = ScreenPoint.parse(value)
        if (point == null) {
            "Doble click: sin punto"
        } else {
            val x = (point.xPercent * 100f).roundToInt()
            val y = (point.yPercent * 100f).roundToInt()
            "Doble click: $x%, $y%"
        }
    }

    ActionType.CLICK_MANTENIDO -> {
        val point = ScreenPoint.parse(value)
        if (point == null) {
            "Click mantenido: sin punto"
        } else {
            val x = (point.xPercent * 100f).roundToInt()
            val y = (point.yPercent * 100f).roundToInt()
            val holdMs = ScreenPoint.parseHoldDurationMs(value)
            "Click mantenido: $x%, $y% ($holdMs ms)"
        }
    }

    ActionType.MODO_SILENCIO -> "Modo silencio"
    ActionType.MODO_VIBRAR -> "Modo vibración"
    ActionType.MODO_NORMAL -> "Modo normal"
    ActionType.SUBIR_VOLUMEN -> "Subir volumen"
    ActionType.BAJAR_VOLUMEN -> "Bajar volumen"
    ActionType.MUSICA_ANTERIOR -> "Canción anterior"
    ActionType.MUSICA_PLAY_PAUSA -> "Reproducir / pausar música"
    ActionType.MUSICA_SIGUIENTE -> "Siguiente canción"
    ActionType.ENCENDER_PANTALLA -> "Encender pantalla"
    ActionType.WAKE_AND_OPEN_LOCKSCREEN -> "Encender y mostrar desbloqueo"
    ActionType.KEEP_SCREEN_ON -> "Mantener pantalla encendida"
    ActionType.ALLOW_SCREEN_OFF -> "Permitir apagar pantalla"
    ActionType.BLOQUEAR_PANTALLA -> "Bloquear pantalla"
    ActionType.MENU_APAGADO -> "Menú de apagado"
    ActionType.CAPTURA_PANTALLA -> "Captura de pantalla"
    ActionType.DESLIZAR_ABAJO -> "Deslizar pantalla abajo"
    ActionType.DESLIZAR_ARRIBA -> "Deslizar pantalla arriba"
    ActionType.MACRO -> "Secuencia"
}

internal fun actionValueSummary(
    command: VoiceCommand,
    appLabelResolver: (String) -> String? = { null }
): String {
    val base = when (command.action) {
        ActionType.LINTERNA_ON,
        ActionType.LINTERNA_OFF,
        ActionType.ENCENDER_PANTALLA,
        ActionType.WAKE_AND_OPEN_LOCKSCREEN,
        ActionType.KEEP_SCREEN_ON,
        ActionType.ALLOW_SCREEN_OFF,
        ActionType.BLOQUEAR_PANTALLA,
        ActionType.MENU_APAGADO,
        ActionType.CAPTURA_PANTALLA,
        ActionType.DESLIZAR_ABAJO,
        ActionType.DESLIZAR_ARRIBA,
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

        ActionType.BUSCAR_GRUPO_WHATSAPP ->
            if (command.value.isBlank()) "Sin grupo configurado" else "Grupo: ${command.value}"

        ActionType.ABRIR_APP -> {
            if (command.value.isBlank()) {
                "Sin app configurada"
            } else {
                val label = appLabelResolver(command.value)?.takeIf { it.isNotBlank() }
                if (label != null) "App: $label (${command.value})" else "App: ${command.value}"
            }
        }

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

        ActionType.DOBLE_CLICK_PANTALLA -> {
            val point = ScreenPoint.parse(command.value)
            if (point == null) {
                "Sin punto configurado"
            } else {
                val x = (point.xPercent * 100f).roundToInt()
                val y = (point.yPercent * 100f).roundToInt()
                "Doble click: $x %, $y % (${point.format()})"
            }
        }

        ActionType.CLICK_MANTENIDO -> {
            val point = ScreenPoint.parse(command.value)
            if (point == null) {
                "Sin punto configurado"
            } else {
                val x = (point.xPercent * 100f).roundToInt()
                val y = (point.yPercent * 100f).roundToInt()
                val holdMs = ScreenPoint.parseHoldDurationMs(command.value)
                "Click mantenido: $x %, $y % ($holdMs ms)"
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
                    val type = ActionType.entries.firstOrNull { it.name == step.actionType }
                    val summary = if (type != null) {
                        actionStepSummary(type, step.value, appLabelResolver)
                    } else {
                        step.actionType
                    }
                    "Paso ${index + 1}: $summary"
                }.joinToString(" → ")
                "Secuencia: ${steps.size} pasos ($detail)"
            }
        }
    }
    return if (command.hasRepeat) {
        "$base · Bucle: cada ${command.repeatIntervalSeconds} s durante ${command.repeatDurationSeconds} s"
    } else {
        base
    }
}

internal fun audioDisplayName(uriString: String): String {
    val last = runCatching { Uri.parse(uriString).lastPathSegment }.getOrNull()
        ?.let { Uri.decode(it) }
        ?.takeIf { it.isNotBlank() }
    return last ?: "archivo de audio seleccionado"
}
