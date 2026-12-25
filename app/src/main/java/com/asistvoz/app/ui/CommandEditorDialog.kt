package com.asistvoz.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.MacroStep
import com.asistvoz.app.data.ScreenPoint
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.TimerValue
import com.asistvoz.app.data.UrlHelper
import com.asistvoz.app.data.VoiceCommand
import com.asistvoz.app.overlay.PointPickerOverlayService
import com.asistvoz.app.overlay.ScreenPointPickerState
import java.util.UUID
import kotlin.math.roundToInt

private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
private val ALARM_TIME_REGEX = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")

@Composable
fun CommandEditorDialog(
    command: VoiceCommand?,
    onDismiss: () -> Unit,
    onSave: (VoiceCommand) -> Unit,
    onRequestCallPermission: () -> Unit
) {
    val context = LocalContext.current
    val initialAction = command?.action ?: ActionType.LINTERNA_ON
    val initialRawValue = command?.value.orEmpty()
    val initialIsWhatsAppMessage = initialAction == ActionType.MENSAJE_WHATSAPP

    var phrasesText by remember(command?.id) {
        mutableStateOf(command?.phrases?.joinToString(", ").orEmpty())
    }
    var action by remember(command?.id) {
        mutableStateOf(initialAction)
    }
    var value by remember(command?.id) {
        mutableStateOf(
            when {
                initialAction == ActionType.MENSAJE_WHATSAPP ->
                    initialRawValue.substringBefore('|')
                initialAction == ActionType.MACRO -> ""
                else -> initialRawValue
            }
        )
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
    var whatsAppMessage by remember(command?.id) {
        mutableStateOf(
            if (initialIsWhatsAppMessage) initialRawValue.substringAfter('|', "") else ""
        )
    }
    var phrasesError by remember(command?.id) { mutableStateOf<String?>(null) }
    var valueError by remember(command?.id) { mutableStateOf<String?>(null) }
    var actionMenuExpanded by remember { mutableStateOf(false) }
    var pickedContactName by remember(command?.id) { mutableStateOf<String?>(null) }
    var pickedContactError by remember(command?.id) { mutableStateOf<String?>(null) }
    var pickedAppLabel by remember(command?.id) { mutableStateOf<String?>(null) }
    var showAppPicker by remember { mutableStateOf(false) }

    // --- CLICK_PANTALLA: coordenadas en porcentaje (0–100) y selector visual ---
    var clickXText by remember(command?.id) {
        mutableStateOf(
            if (initialAction == ActionType.CLICK_PANTALLA) {
                ScreenPoint.parse(initialRawValue)
                    ?.let { percentInputFromFraction(it.xPercent) }
                    .orEmpty()
            } else {
                ""
            }
        )
    }
    var clickYText by remember(command?.id) {
        mutableStateOf(
            if (initialAction == ActionType.CLICK_PANTALLA) {
                ScreenPoint.parse(initialRawValue)
                    ?.let { percentInputFromFraction(it.yPercent) }
                    .orEmpty()
            } else {
                ""
            }
        )
    }
    var clickPointError by remember(command?.id) { mutableStateOf<String?>(null) }
    // Índice de paso de MACRO que espera el punto, o null si es el comando principal.
    var pickTargetStepIndex by remember(command?.id) { mutableStateOf<Int?>(null) }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // Permiso persistente para que MediaPlayer pueda leer el audio tras reiniciar la app.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            value = uri.toString()
            valueError = null
        }
    }

    // Selector nativo de teléfonos: devuelve directamente la fila del número
    // elegido, sin necesidad de pedir READ_CONTACTS para toda la agenda.
    val contactPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                val picked = readPickedContact(context, uri)
                if (picked != null) {
                    value = picked.number
                    pickedContactName = picked.name
                    pickedContactError = null
                    valueError = null
                } else {
                    pickedContactName = null
                    pickedContactError =
                        "No se pudo leer el número del contacto. Escríbelo manualmente."
                }
            }
        }
    }

    val launchContactPicker: () -> Unit = {
        val pickIntent = Intent(
            Intent.ACTION_PICK,
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        )
        runCatching { contactPicker.launch(pickIntent) }
            .onFailure {
                pickedContactError =
                    "No se encontró una app de contactos en este dispositivo."
            }
    }

    // --- Selector visual de punto en pantalla (overlay con SYSTEM_ALERT_WINDOW) ---

    fun launchPickerNow() {
        val stepIndex = pickTargetStepIndex
        val coordinates: Pair<Float, Float> = if (stepIndex != null) {
            val stepPoint = ScreenPoint.parse(macroSteps.getOrNull(stepIndex)?.value.orEmpty())
            (stepPoint?.xPercent ?: 0.5f) to (stepPoint?.yPercent ?: 0.5f)
        } else {
            val x = parsePercentInput(clickXText)
            val y = parsePercentInput(clickYText)
            if (x != null && y != null) x to y else 0.5f to 0.5f
        }
        runCatching { startPointPicker(context, coordinates.first, coordinates.second) }
            .onFailure {
                val message = "No se pudo abrir el selector de punto en pantalla."
                if (stepIndex != null) macroError = message else clickPointError = message
                pickTargetStepIndex = null
            }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            clickPointError = null
            launchPickerNow()
        } else {
            val message = "Concede «Mostrar sobre otras aplicaciones» para elegir el punto."
            if (pickTargetStepIndex != null) macroError = message else clickPointError = message
            pickTargetStepIndex = null
        }
    }

    val requestPointPicker: (Int?) -> Unit = { stepIndex ->
        pickTargetStepIndex = stepIndex
        clickPointError = null
        if (stepIndex != null) {
            macroError = null
        } else {
            valueError = null
        }
        if (Settings.canDrawOverlays(context)) {
            launchPickerNow()
        } else {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            runCatching { overlayPermissionLauncher.launch(permissionIntent) }
                .onFailure {
                    runCatching {
                        overlayPermissionLauncher.launch(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                        )
                    }.onFailure {
                        val message =
                            "Abre los ajustes de la app y concede «Mostrar sobre otras aplicaciones»."
                        if (stepIndex != null) macroError = message else clickPointError = message
                        pickTargetStepIndex = null
                    }
                }
        }
    }

    val pickedPoint by ScreenPointPickerState.pickedValue.collectAsStateWithLifecycle()
    LaunchedEffect(pickedPoint) {
        val raw = pickedPoint ?: return@LaunchedEffect
        val stepIndex = pickTargetStepIndex
        val parsed = ScreenPoint.parse(raw)
        if (parsed != null) {
            if (stepIndex != null) {
                val updated = macroSteps.toMutableList()
                if (stepIndex in updated.indices) {
                    updated[stepIndex] = updated[stepIndex].copy(value = parsed.format())
                    macroSteps = updated
                    macroError = null
                }
            } else if (action == ActionType.CLICK_PANTALLA) {
                clickXText = percentInputFromFraction(parsed.xPercent)
                clickYText = percentInputFromFraction(parsed.yPercent)
                clickPointError = null
                valueError = null
            }
        }
        pickTargetStepIndex = null
        ScreenPointPickerState.consume()
    }

    fun trySave() {
        val normalizedPhrases = TextNormalizer.normalizePhrases(phrasesText)
        if (normalizedPhrases.isEmpty()) {
            phrasesError = "Escribe al menos una frase para activar el comando."
            return
        }

        val finalValue: String = when (action) {
            ActionType.LINTERNA_ON,
            ActionType.LINTERNA_OFF,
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
            ActionType.DESLIZAR_ABAJO -> ""

            ActionType.LLAMAR_CONTACTO,
            ActionType.ABRIR_CHAT_WHATSAPP,
            ActionType.MENSAJE_WHATSAPP -> {
                val phone = value.trim()
                if (phone.none { it.isDigit() }) {
                    valueError = "Escribe un número de teléfono válido."
                    return
                }
                if (action == ActionType.MENSAJE_WHATSAPP && whatsAppMessage.isNotBlank()) {
                    "$phone|${whatsAppMessage.trim()}"
                } else {
                    phone
                }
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
                    valueError = "Escribe una URL válida sin espacios (ej. https://music.youtube.com/)."
                    return
                }
                val normalized = UrlHelper.normalize(rawUrl)
                if (Uri.parse(normalized).host.isNullOrBlank()) {
                    valueError = "Escribe una página web válida (ej. https://music.youtube.com/)."
                    return
                }
                normalized
            }

            ActionType.CLICK_PANTALLA -> {
                val xPercent = parsePercentInput(clickXText)
                val yPercent = parsePercentInput(clickYText)
                if (xPercent == null || yPercent == null) {
                    clickPointError =
                        "Elige un punto en pantalla o escribe X e Y entre 0 y 100."
                    return
                }
                ScreenPoint.format(xPercent, yPercent)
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
                    valueError = "Escribe minutos (5 = 5 min) o duración con unidad (5m, 30s)."
                    return
                }
                normalized
            }

            ActionType.BUSCAR_MUSICA -> {
                val query = value.trim()
                if (query.isEmpty()) {
                    valueError = "Escribe la canción o playlist que quieres buscar."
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
            value = finalValue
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
                                                    if (option == ActionType.MENSAJE_WHATSAPP) {
                                                        value = originalValue.substringBefore('|')
                                                        whatsAppMessage =
                                                            originalValue.substringAfter('|', "")
                                                        macroSteps = emptyList()
                                                    } else if (option == ActionType.MACRO) {
                                                        value = ""
                                                        whatsAppMessage = ""
                                                        macroSteps =
                                                            MacroStep.parseList(originalValue)
                                                    } else if (option == ActionType.CLICK_PANTALLA) {
                                                        value = ""
                                                        whatsAppMessage = ""
                                                        macroSteps = emptyList()
                                                        val point =
                                                            ScreenPoint.parse(originalValue)
                                                        clickXText = point?.let {
                                                            percentInputFromFraction(it.xPercent)
                                                        }.orEmpty()
                                                        clickYText = point?.let {
                                                            percentInputFromFraction(it.yPercent)
                                                        }.orEmpty()
                                                    } else {
                                                        value = originalValue
                                                        whatsAppMessage = ""
                                                        macroSteps = emptyList()
                                                    }
                                                    valueError = null
                                                    macroError = null
                                                    clickPointError = null
                                                    pickTargetStepIndex = null
                                                    pickedContactName = null
                                                    pickedContactError = null
                                                    pickedAppLabel = null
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

                    when (action) {
                        ActionType.LINTERNA_ON, ActionType.LINTERNA_OFF -> {
                            Text(
                                text = "Esta acción no necesita más datos: solo di la frase para " +
                                    if (action == ActionType.LINTERNA_ON) "encender la linterna." else "apagar la linterna.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        ActionType.BLOQUEAR_PANTALLA,
                        ActionType.MENU_APAGADO,
                        ActionType.CAPTURA_PANTALLA,
                        ActionType.DESLIZAR_ABAJO -> {
                            Text(
                                text = "Requiere el servicio de accesibilidad de AsistVoz (acciones globales y gestos). Si aún no está activo, la app te llevará a los ajustes de Accesibilidad.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        ActionType.CLICK_PANTALLA -> {
                            Text(
                                text = "Toca un punto exacto de la pantalla (por ejemplo, el botón de reproducir). Requiere el servicio de accesibilidad de AsistVoz al ejecutar el comando.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = { requestPointPicker(null) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.TouchApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("Elegir punto en pantalla")
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Se minimiza AsistVoz y aparece una mira verde neón sobre otras apps. Arrástrala hasta el botón exacto y pulsa «Guardar punto».",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = clickXText,
                                    onValueChange = {
                                        clickXText = filterPercentInput(it)
                                        clickPointError = null
                                        valueError = null
                                    },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("X (%)") },
                                    placeholder = { Text("50") },
                                    supportingText = { Text("0 a 100") },
                                    isError = clickPointError != null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal
                                    )
                                )
                                OutlinedTextField(
                                    value = clickYText,
                                    onValueChange = {
                                        clickYText = filterPercentInput(it)
                                        clickPointError = null
                                        valueError = null
                                    },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("Y (%)") },
                                    placeholder = { Text("85") },
                                    supportingText = { Text("0 a 100") },
                                    isError = clickPointError != null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Decimal
                                    )
                                )
                            }
                            Text(
                                text = clickPointError ?: valueError
                                    ?: "Centro = X 50, Y 50 · Parte inferior = Y 85. Se guarda como 0.50,0.85 (coordenadas relativas).",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (clickPointError != null || valueError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }

                        ActionType.MODO_SILENCIO -> {
                            Text(
                                text = "Puede pedirte acceso a «No molestar» la primera vez. No necesita más datos.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        ActionType.MODO_VIBRAR,
                        ActionType.MODO_NORMAL,
                        ActionType.SUBIR_VOLUMEN,
                        ActionType.BAJAR_VOLUMEN,
                        ActionType.MUSICA_ANTERIOR,
                        ActionType.MUSICA_PLAY_PAUSA,
                        ActionType.MUSICA_SIGUIENTE -> {
                            Text(
                                text = "Esta acción no necesita más datos: solo di la frase para ejecutarla.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        ActionType.LLAMAR_CONTACTO, ActionType.ABRIR_CHAT_WHATSAPP, ActionType.MENSAJE_WHATSAPP -> {
                            val isWhatsAppChat = action == ActionType.ABRIR_CHAT_WHATSAPP
                            val isWhatsAppMessage = action == ActionType.MENSAJE_WHATSAPP
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    valueError = null
                                    pickedContactName = null
                                    pickedContactError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Número de teléfono") },
                                placeholder = { Text("+34 600 000 000") },
                                leadingIcon = {
                                    Icon(imageVector = Icons.Default.Phone, contentDescription = null)
                                },
                                supportingText = {
                                    Text(
                                        valueError
                                            ?: when {
                                                isWhatsAppMessage ->
                                                    "Abrirá el chat de WhatsApp con este número y el mensaje preescrito (opcional)."
                                                isWhatsAppChat ->
                                                    "Abrirá el chat de WhatsApp del número. Conserva el código de país si lo incluye; si no, usa 507."
                                                else ->
                                                    "Se usará el permiso de llamadas. Si lo deniegas, se abrirá el marcador."
                                            }
                                    )
                                },
                                isError = valueError != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                            )

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = launchContactPicker,
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Elegir contacto")
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Rellena el número automáticamente.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (pickedContactName != null) {
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Person,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Contacto elegido: ${pickedContactName.orEmpty()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (pickedContactError != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = pickedContactError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            if (isWhatsAppMessage) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = whatsAppMessage,
                                    onValueChange = { whatsAppMessage = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Mensaje preescrito (opcional)") },
                                    placeholder = { Text("ya voy llegando") },
                                    supportingText = {
                                        Text("Se abrirá WhatsApp con este texto listo para enviar.")
                                    },
                                    minLines = 1,
                                    maxLines = 3
                                )
                            }
                        }

                        ActionType.TEMPORIZADOR -> {
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    valueError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Duración") },
                                placeholder = { Text("5 = 5 min · 5m · 30s") },
                                supportingText = {
                                    Text(
                                        valueError
                                            ?: "Minutos directos (5 = 5 min) o con unidad (5m, 30s). Números de 60 o más se toman como segundos (300 = 5 min)."
                                    )
                                },
                                isError = valueError != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    keyboardType = KeyboardType.Text
                                )
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Tiempo fijo rápido",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            TimerQuickChips(
                                selectedValue = value,
                                onSelectMinutes = { minutes ->
                                    value = TimerValue.chipValue(minutes)
                                    valueError = null
                                }
                            )
                        }

                        ActionType.BUSCAR_MUSICA -> {
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    valueError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Canción o playlist a buscar") },
                                placeholder = { Text("Scooby Doo") },
                                supportingText = {
                                    Text(
                                        valueError
                                            ?: "Se pedirá al reproductor de música del teléfono que reproduzca esta búsqueda; si no hay app compatible, se abrirá YouTube Music."
                                    )
                                },
                                isError = valueError != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None
                                )
                            )
                        }

                        ActionType.MACRO -> {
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
                                },
                                onPickPoint = { stepIndex ->
                                    requestPointPicker(stepIndex)
                                }
                            )
                        }

                        ActionType.ALARMA -> {
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    valueError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Hora de la alarma") },
                                placeholder = { Text("07:00") },
                                supportingText = {
                                    Text(valueError ?: "Hora HH:mm (ej. 07:00)")
                                },
                                isError = valueError != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                            )
                        }

                        ActionType.ABRIR_APP -> {
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    valueError = null
                                    pickedAppLabel = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Paquete de la app (packageName)") },
                                placeholder = { Text("com.whatsapp") },
                                supportingText = {
                                    Text(
                                        valueError
                                            ?: "Escribe el packageName o elígelo de la lista de apps instaladas."
                                    )
                                },
                                isError = valueError != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    keyboardType = KeyboardType.Uri
                                )
                            )

                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { showAppPicker = true },
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Apps,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Elegir aplicación")
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Rellena el packageName automáticamente.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (pickedAppLabel != null) {
                                Spacer(Modifier.height(8.dp))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Apps,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Aplicación elegida: ${pickedAppLabel.orEmpty()}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        ActionType.ABRIR_URL -> {
                            OutlinedTextField(
                                value = value,
                                onValueChange = {
                                    value = it
                                    valueError = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Página web o enlace") },
                                placeholder = { Text("https://music.youtube.com/") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null
                                    )
                                },
                                supportingText = {
                                    Text(
                                        valueError
                                            ?: "Ejemplo: https://music.youtube.com/ · Si falta http:// o https:// se añade https:// automáticamente."
                                    )
                                },
                                isError = valueError != null,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.None,
                                    keyboardType = KeyboardType.Uri
                                )
                            )
                        }

                        ActionType.REPRODUCIR_AUDIO -> {
                            OutlinedButton(
                                onClick = { audioPicker.launch(arrayOf("audio/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Icon(
                                    imageVector = if (value.isBlank()) Icons.Default.FolderOpen else Icons.Default.MusicNote,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = if (value.isBlank()) {
                                        "Elegir archivo de audio"
                                    } else {
                                        "Cambiar archivo de audio"
                                    }
                                )
                            }
                            if (value.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Archivo seleccionado",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = audioDisplayName(value),
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = valueError
                                    ?: "Se guardará el permiso de lectura del archivo. Formatos recomendados: MP3 o WAV.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (valueError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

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

    if (showAppPicker) {
        AppPickerDialog(
            onDismiss = { showAppPicker = false },
            onSelect = { app ->
                value = app.packageName
                pickedAppLabel = app.label
                valueError = null
                showAppPicker = false
            }
        )
    }
}

private data class PickedContact(
    val number: String,
    val name: String
)

/**
 * Lee el número y el nombre de la fila de teléfono devuelta por
 * ACTION_PICK sobre CommonDataKinds.Phone.CONTENT_URI. El selector concede
 * permiso de lectura temporal sobre esa URI concreta.
 */
private fun readPickedContact(context: Context, uri: Uri): PickedContact? {
    val projection = arrayOf(
        ContactsContract.CommonDataKinds.Phone.NUMBER,
        ContactsContract.Contacts.DISPLAY_NAME
    )
    return try {
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null

            val numberIndex = cursor.getColumnIndex(
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val nameIndex = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)

            val rawNumber = if (numberIndex >= 0) cursor.getString(numberIndex) else null
            val number = cleanPhoneNumber(rawNumber.orEmpty())
            if (number.isEmpty()) return@use null

            val rawName = if (nameIndex >= 0) cursor.getString(nameIndex) else null
            val name = rawName?.trim()?.takeIf { it.isNotEmpty() } ?: number
            PickedContact(number = number, name = name)
        }
    } catch (e: Exception) {
        null
    }
}

private fun cleanPhoneNumber(raw: String): String =
    raw.trim().filter { it.isDigit() || it == '+' }

// ------------------------------------------------------------ CLICK_PANTALLA

private val PERCENT_INPUT_INVALID = Regex("[^0-9.,]")

/** Convierte una fracción 0..1 (0.50) a texto de porcentaje amigable (50). */
private fun percentInputFromFraction(fraction: Float): String {
    val percent = fraction.coerceIn(0f, 1f) * 100f
    val rounded = (percent * 10f).roundToInt() / 10f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString()
}

/** Lee X/Y en porcentaje (0..100) y devuelve la fracción 0..1, o null si no es válido. */
private fun parsePercentInput(raw: String): Float? {
    val normalized = raw.trim().replace(',', '.')
    if (normalized.isEmpty()) return null
    val value = normalized.toFloatOrNull() ?: return null
    if (value.isNaN() || value < 0f || value > 100f) return null
    return value / 100f
}

private fun filterPercentInput(raw: String): String =
    raw.replace(PERCENT_INPUT_INVALID, "").take(6)

/**
 * Lanza el overlay selector y minimiza la tarea para que quede visible la
 * pantalla anterior (por ejemplo YouTube Music) debajo de la mira verde.
 */
private fun startPointPicker(context: Context, xPercent: Float, yPercent: Float) {
    val intent = Intent(context, PointPickerOverlayService::class.java)
        .setAction(PointPickerOverlayService.ACTION_START)
        .putExtra(PointPickerOverlayService.EXTRA_X, xPercent.coerceIn(0f, 1f))
        .putExtra(PointPickerOverlayService.EXTRA_Y, yPercent.coerceIn(0f, 1f))
    context.startService(intent)
    context.findActivity()?.moveTaskToBack(true)
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
