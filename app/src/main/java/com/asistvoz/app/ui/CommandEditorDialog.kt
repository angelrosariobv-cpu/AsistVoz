package com.asistvoz.app.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.MacroStep
import com.asistvoz.app.data.ScreenPoint
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.TimerValue
import com.asistvoz.app.data.UrlHelper
import com.asistvoz.app.data.VoiceCommand
import java.util.UUID

private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
private val ALARM_TIME_REGEX = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")

@Composable
fun CommandEditorDialog(
    command: VoiceCommand?,
    onDismiss: () -> Unit,
    onSave: (VoiceCommand) -> Unit,
    onRequestCallPermission: () -> Unit
) {
    val initialAction = command?.action ?: ActionType.LINTERNA_ON
    val initialRawValue = command?.value.orEmpty()

    var phrasesText by remember(command?.id) {
        mutableStateOf(command?.phrases?.joinToString(", ").orEmpty())
    }
    var action by remember(command?.id) {
        mutableStateOf(initialAction)
    }
    var value by remember(command?.id) {
        mutableStateOf(if (initialAction == ActionType.MACRO) "" else initialRawValue)
    }
    var macroSteps by remember(command?.id) {
        mutableStateOf(
            if (initialAction == ActionType.MACRO) {
                MacroStep.parseList(initialRawValue)
            } else {
                emptyList()
            }
        )
    }
    var macroError by remember(command?.id) { mutableStateOf<String?>(null) }
    var phrasesError by remember(command?.id) { mutableStateOf<String?>(null) }
    var valueError by remember(command?.id) { mutableStateOf<String?>(null) }
    var actionMenuExpanded by remember { mutableStateOf(false) }
    var showInPanel by remember(command?.id) {
        mutableStateOf(command?.mostrarEnPanel ?: true)
    }
    var repeatEnabled by remember(command?.id) {
        mutableStateOf(command?.hasRepeat ?: false)
    }
    var repeatDurationText by remember(command?.id) {
        mutableStateOf(
            command?.repeatDurationSeconds?.takeIf { it > 0 }?.toString() ?: "60"
        )
    }
    var repeatIntervalText by remember(command?.id) {
        mutableStateOf(
            command?.repeatIntervalSeconds?.takeIf { it > 0 }?.toString() ?: "5"
        )
    }
    var repeatError by remember(command?.id) { mutableStateOf<String?>(null) }

    fun trySave() {
        val normalizedPhrases = TextNormalizer.normalizePhrases(phrasesText)
        if (normalizedPhrases.isEmpty()) {
            phrasesError = "Escribe al menos una frase para activar el comando."
            return
        }

        var repeatDurationSeconds = 0
        var repeatIntervalSeconds = 0
        if (repeatEnabled) {
            val duration = repeatDurationText.trim().toIntOrNull()
            if (duration == null || duration <= 0) {
                repeatError = "Escribe una duración total válida en segundos (por ejemplo 60)."
                return
            }
            val interval = repeatIntervalText.trim().toIntOrNull()
            if (interval == null || interval <= 0) {
                repeatError = "Escribe un intervalo válido en segundos (por ejemplo 5)."
                return
            }
            repeatError = null
            repeatDurationSeconds = duration.coerceAtMost(24 * 3600)
            repeatIntervalSeconds = interval.coerceAtMost(24 * 3600)
        }

        val finalValue: String = when (action) {
            ActionType.LINTERNA_ON,
            ActionType.LINTERNA_OFF,
            ActionType.ENCENDER_PANTALLA,
            ActionType.WAKE_AND_OPEN_LOCKSCREEN,
            ActionType.KEEP_SCREEN_ON,
            ActionType.ALLOW_SCREEN_OFF,
            ActionType.BLOQUEAR_PANTALLA,
            ActionType.MENU_APAGADO,
            ActionType.MODO_SILENCIO,
            ActionType.MODO_VIBRAR,
            ActionType.MODO_NORMAL,
            ActionType.SUBIR_VOLUMEN,
            ActionType.BAJAR_VOLUMEN,
            ActionType.MUSICA_ANTERIOR,
            ActionType.MUSICA_PLAY_PAUSA,
            ActionType.MUSICA_SIGUIENTE,
            ActionType.CAPTURA_PANTALLA,
            ActionType.DESLIZAR_ABAJO,
            ActionType.DESLIZAR_ARRIBA -> ""

            ActionType.LLAMAR_CONTACTO,
            ActionType.ABRIR_CHAT_WHATSAPP -> {
                val phone = value.trim()
                if (phone.none { it.isDigit() }) {
                    valueError = "Escribe un número de teléfono válido."
                    return
                }
                phone
            }

            ActionType.MENSAJE_WHATSAPP -> {
                val phone = value.substringBefore('|').trim()
                val message = value.substringAfter('|', "").trim()
                if (phone.none { it.isDigit() }) {
                    valueError = "Escribe un número de teléfono válido."
                    return
                }
                if (message.isNotBlank()) "$phone|$message" else phone
            }

            ActionType.BUSCAR_GRUPO_WHATSAPP -> {
                val groupName = value.trim()
                if (groupName.isEmpty()) {
                    valueError = "Escribe el nombre exacto del grupo de WhatsApp."
                    return
                }
                groupName
            }

            ActionType.ABRIR_APP -> {
                val packageName = value.trim()
                if (!PACKAGE_NAME_REGEX.matches(packageName)) {
                    valueError = "Escribe un packageName válido (por ejemplo, com.whatsapp)."
                    return
                }
                packageName
            }

            ActionType.ABRIR_URL -> {
                val rawUrl = value.trim()
                if (rawUrl.isEmpty() || rawUrl.any { it.isWhitespace() }) {
                    valueError =
                        "Escribe una URL válida sin espacios (ej. https://music.youtube.com/)."
                    return
                }
                val normalized = UrlHelper.normalize(rawUrl)
                if (Uri.parse(normalized).host.isNullOrBlank()) {
                    valueError =
                        "Escribe una página web válida (ej. https://music.youtube.com/)."
                    return
                }
                normalized
            }

            ActionType.CLICK_PANTALLA, ActionType.DOBLE_CLICK_PANTALLA -> {
                val point = ScreenPoint.parse(value)
                if (point == null) {
                    valueError =
                        "Elige un punto en pantalla o escribe X e Y entre 0 y 100."
                    return
                }
                point.format()
            }

            ActionType.CLICK_MANTENIDO -> {
                val point = ScreenPoint.parse(value)
                if (point == null) {
                    valueError =
                        "Elige un punto en pantalla o escribe X e Y entre 0 y 100."
                    return
                }
                ScreenPoint.formatWithDuration(
                    point.xPercent,
                    point.yPercent,
                    ScreenPoint.parseHoldDurationMs(value)
                )
            }

            ActionType.REPRODUCIR_AUDIO -> {
                val uri = value.trim()
                if (uri.isEmpty()) {
                    valueError = "Elige un archivo de audio de tu teléfono."
                    return
                }
                uri
            }

            ActionType.TEMPORIZADOR -> {
                val normalized = TimerValue.normalizeForStorage(value)
                if (normalized == null) {
                    valueError =
                        "Escribe minutos (5 = 5 min) o duración con unidad (5m, 30s)."
                    return
                }
                normalized
            }

            ActionType.BUSCAR_MUSICA -> {
                val query = value.trim()
                if (query.isEmpty()) {
                    valueError = "Escribe la canción, playlist o enlace que quieres abrir."
                    return
                }
                query
            }

            ActionType.MACRO -> {
                if (macroSteps.isEmpty()) {
                    macroError = "Añade al menos un paso a la secuencia."
                    return
                }
                val invalid = macroSteps.firstOrNull { step ->
                    step.actionType == ActionType.MACRO.name ||
                        ActionType.entries.none { it.name == step.actionType }
                }
                if (invalid != null) {
                    macroError = "La secuencia contiene una acción no válida."
                    return
                }
                MacroStep.encodeList(
                    macroSteps.map { step -> step.copy(delayMs = step.delayMs.coerceAtLeast(0L)) }
                )
            }

            ActionType.ALARMA -> {
                val match = ALARM_TIME_REGEX.matchEntire(value.trim())
                if (match == null) {
                    valueError = "Escribe la hora en formato HH:mm (ej. 07:00)."
                    return
                }
                val hour = match.groupValues[1].toInt().toString().padStart(2, '0')
                val minute = match.groupValues[2].toInt().toString().padStart(2, '0')
                "$hour:$minute"
            }
        }

        val saved = VoiceCommand(
            id = command?.id ?: UUID.randomUUID().toString(),
            phrases = normalizedPhrases,
            action = action,
            value = finalValue,
            mostrarEnPanel = showInPanel,
            repeatDurationSeconds = repeatDurationSeconds,
            repeatIntervalSeconds = repeatIntervalSeconds
        )
        onSave(saved)
        when (action) {
            ActionType.LLAMAR_CONTACTO -> onRequestCallPermission()
            else -> Unit
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 680.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (command == null) "Nuevo comando" else "Editar comando",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Elige qué dirás y qué hará AsistVoz.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Cerrar"
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    OutlinedTextField(
                        value = phrasesText,
                        onValueChange = {
                            phrasesText = it
                            phrasesError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Frase(s) que dirás (separadas por coma)") },
                        placeholder = { Text("cell proyectate, cel proyecta") },
                        supportingText = {
                            Text(
                                phrasesError
                                    ?: "Sepáralas con comas para añadir variantes. Se guardan en minúsculas y sin tildes."
                            )
                        },
                        isError = phrasesError != null,
                        minLines = 2,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None
                        )
                    )

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = "Acción",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Box {
                        OutlinedButton(
                            onClick = { actionMenuExpanded = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Icon(
                                imageVector = actionIcon(action),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = actionTitle(action),
                                modifier = Modifier.weight(1f),
                                textAlign = TextAlign.Start,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null
                            )
                        }
                        DropdownMenu(
                            expanded = actionMenuExpanded,
                            onDismissRequest = { actionMenuExpanded = false }
                        ) {
                            ActionCategory.entries.forEach { category ->
                                val options = ActionType.entries.filter {
                                    actionCategory(it) == category
                                }
                                if (options.isNotEmpty()) {
                                    Text(
                                        text = category.label,
                                        modifier = Modifier.padding(
                                            start = 16.dp,
                                            end = 16.dp,
                                            top = 10.dp,
                                            bottom = 4.dp
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    options.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Column {
                                                    Text(
                                                        text = actionTitle(option),
                                                        style = MaterialTheme.typography.bodyLarge
                                                    )
                                                    Text(
                                                        text = actionShortHint(option),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = actionIcon(option),
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            },
                                            onClick = {
                                                if (option != action) {
                                                    action = option
                                                    val originalValue =
                                                        if (command != null && command.action == option) {
                                                            command.value
                                                        } else {
                                                            ""
                                                        }
                                                    if (option == ActionType.MACRO) {
                                                        value = ""
                                                        macroSteps =
                                                            MacroStep.parseList(originalValue)
                                                    } else {
                                                        value = originalValue
                                                        macroSteps = emptyList()
                                                    }
                                                    valueError = null
                                                    macroError = null
                                                    when (option) {
                                                        ActionType.LLAMAR_CONTACTO ->
                                                            onRequestCallPermission()
                                                        else -> Unit
                                                    }
                                                }
                                                actionMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    if (action == ActionType.MACRO) {
                        Text(
                            text = "Pasos de la secuencia (se ejecutan en orden con su pausa):",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        MacroStepsEditor(
                            steps = macroSteps,
                            error = macroError,
                            onStepsChange = { updated ->
                                macroSteps = updated
                                macroError = null
                            }
                        )
                    } else {
                        ActionValueInput(
                            action = action,
                            value = value,
                            onValueChange = {
                                value = it
                                valueError = null
                            },
                            error = valueError
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (showInPanel) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Mostrar en el panel",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Aparecerá como botón táctil en la pestaña Panel.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(
                                checked = showInPanel,
                                onCheckedChange = { showInPanel = it }
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    RepeatActionSection(
                        enabled = repeatEnabled,
                        durationText = repeatDurationText,
                        intervalText = repeatIntervalText,
                        error = repeatError,
                        onEnabledChange = {
                            repeatEnabled = it
                            if (!it) repeatError = null
                        },
                        onDurationChange = {
                            repeatDurationText = filterRepeatSecondsInput(it)
                            repeatError = null
                        },
                        onIntervalChange = {
                            repeatIntervalText = filterRepeatSecondsInput(it)
                            repeatError = null
                        }
                    )

                    Spacer(Modifier.height(22.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancelar")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { trySave() }) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (command == null) "Guardar comando" else "Guardar cambios")
                        }
                    }
                }
            }
        }
    }
}
