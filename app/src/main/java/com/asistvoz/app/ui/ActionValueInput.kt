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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.ScreenPoint
import com.asistvoz.app.data.TimerValue
import com.asistvoz.app.overlay.PointPickerOverlayService
import com.asistvoz.app.overlay.ScreenPointPickerState
import kotlin.math.roundToInt

/**
 * Entrada de valor reutilizable para cualquier [ActionType].
 *
 * Se usa exactamente igual en el diálogo de comando normal y en cada paso de
 * una MACRO, de modo que ambos formularios comparten:
 * - Selector nativo de contactos para llamadas y WhatsApp.
 * - Selector de apps instaladas para ABRIR_APP.
 * - Chips rápidos de tiempo (1, 3, 5, 10, 15 y 30 min) para TEMPORIZADOR.
 * - Botón «Elegir punto en pantalla» (overlay de mira verde neón) para CLICK_PANTALLA.
 * - Pistas de enlace y URL para ABRIR_URL / BUSCAR_MUSICA.
 * - Selector de archivo de audio para REPRODUCIR_AUDIO.
 * - Campo para el nombre exacto del grupo en BUSCAR_GRUPO_WHATSAPP.
 */
@Composable
internal fun ActionValueInput(
    action: ActionType,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null
) {
    val context = LocalContext.current
    val combinesMessage = action == ActionType.MENSAJE_WHATSAPP
    val phoneValue = if (combinesMessage) value.substringBefore('|') else value
    val messageValue = if (combinesMessage) value.substringAfter('|', "") else ""

    fun updatePhone(newPhone: String) {
        if (combinesMessage) {
            onValueChange(
                if (messageValue.isBlank()) newPhone else "$newPhone|$messageValue"
            )
        } else {
            onValueChange(newPhone)
        }
    }

    fun updateMessage(newMessage: String) {
        onValueChange("$phoneValue|$newMessage")
    }

    // ---------- Selector de contactos (LLAMAR / ABRIR_CHAT_WHATSAPP / MENSAJE_WHATSAPP) ----------
    var pickedContactNumber by remember(action) { mutableStateOf<String?>(null) }
    var pickedContactName by remember(action) { mutableStateOf<String?>(null) }
    var pickedContactError by remember(action) { mutableStateOf<String?>(null) }

    val contactPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                val picked = readPickedContact(context, uri)
                if (picked != null) {
                    updatePhone(picked.number)
                    pickedContactNumber = picked.number
                    pickedContactName = picked.name
                    pickedContactError = null
                } else {
                    pickedContactNumber = null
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

    // ---------- Selector de aplicaciones instaladas (ABRIR_APP) ----------
    var showAppPicker by remember(action) { mutableStateOf(false) }
    var pickedAppPackage by remember(action) { mutableStateOf<String?>(null) }
    var pickedAppLabel by remember(action) { mutableStateOf<String?>(null) }

    // ---------- Selector de audio (REPRODUCIR_AUDIO) ----------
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
            onValueChange(uri.toString())
        }
    }

    // ---------- Selector visual de punto (CLICK / DOBLE_CLICK / CLICK_MANTENIDO) ----------
    val isPointAction = action == ActionType.CLICK_PANTALLA ||
        action == ActionType.DOBLE_CLICK_PANTALLA ||
        action == ActionType.CLICK_MANTENIDO
    val isHoldAction = action == ActionType.CLICK_MANTENIDO
    var pointXText by remember(action) {
        mutableStateOf(
            ScreenPoint.parse(value)
                ?.let { percentInputFromFraction(it.xPercent) }
                .orEmpty()
        )
    }
    var pointYText by remember(action) {
        mutableStateOf(
            ScreenPoint.parse(value)
                ?.let { percentInputFromFraction(it.yPercent) }
                .orEmpty()
        )
    }
    var holdDurationText by remember(action) {
        mutableStateOf(
            if (action == ActionType.CLICK_MANTENIDO) {
                ScreenPoint.parseHoldDurationMs(value).toString()
            } else {
                ""
            }
        )
    }
    var pointError by remember(action) { mutableStateOf<String?>(null) }
    var activePointRequestId by remember(action) { mutableStateOf<Long?>(null) }
    var pendingPointRequestId by remember(action) { mutableStateOf<Long?>(null) }

    fun launchPointPicker(requestId: Long) {
        val x = parsePercentInput(pointXText) ?: 0.5f
        val y = parsePercentInput(pointYText) ?: 0.5f
        runCatching { startPointPicker(context, x, y, requestId) }
            .onFailure {
                pointError = "No se pudo abrir el selector de punto en pantalla."
                activePointRequestId = null
                pendingPointRequestId = null
            }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(context)) {
            val requestId = pendingPointRequestId
            pendingPointRequestId = null
            if (requestId != null) {
                activePointRequestId = requestId
                launchPointPicker(requestId)
            }
        } else {
            pointError = "Concede «Mostrar sobre otras aplicaciones» para elegir el punto."
            pendingPointRequestId = null
            activePointRequestId = null
        }
    }

    val requestPointPicker: () -> Unit = {
        pointError = null
        val requestId = ScreenPointPickerState.nextRequestId()
        if (Settings.canDrawOverlays(context)) {
            activePointRequestId = requestId
            launchPointPicker(requestId)
        } else {
            pendingPointRequestId = requestId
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
                        pointError =
                            "Abre los ajustes de la app y concede «Mostrar sobre otras aplicaciones»."
                        pendingPointRequestId = null
                        activePointRequestId = null
                    }
                }
        }
    }

    val pickedPoint by ScreenPointPickerState.picked.collectAsStateWithLifecycle()
    LaunchedEffect(pickedPoint, action) {
        val picked = pickedPoint ?: return@LaunchedEffect
        if (isPointAction && picked.requestId == activePointRequestId) {
            val parsed = ScreenPoint.parse(picked.value)
            if (parsed != null) {
                pointXText = percentInputFromFraction(parsed.xPercent)
                pointYText = percentInputFromFraction(parsed.yPercent)
                pointError = null
                onValueChange(
                    if (isHoldAction) {
                        ScreenPoint.formatWithDuration(
                            parsed.xPercent,
                            parsed.yPercent,
                            parseHoldDurationInput(holdDurationText)
                        )
                    } else {
                        parsed.format()
                    }
                )
            }
            activePointRequestId = null
            ScreenPointPickerState.consume()
        }
    }

    LaunchedEffect(value, action) {
        if (!isPointAction) return@LaunchedEffect
        val parsed = ScreenPoint.parse(value) ?: return@LaunchedEffect
        if (parsePercentInput(pointXText) != parsed.xPercent ||
            parsePercentInput(pointYText) != parsed.yPercent
        ) {
            pointXText = percentInputFromFraction(parsed.xPercent)
            pointYText = percentInputFromFraction(parsed.yPercent)
        }
    }

    fun updatePointFields(newX: String, newY: String) {
        pointXText = filterPercentInput(newX)
        pointYText = filterPercentInput(newY)
        pointError = null
        val x = parsePercentInput(pointXText)
        val y = parsePercentInput(pointYText)
        onValueChange(
            when {
                x == null || y == null -> ""
                isHoldAction -> ScreenPoint.formatWithDuration(
                    x,
                    y,
                    parseHoldDurationInput(holdDurationText)
                )
                else -> ScreenPoint.format(x, y)
            }
        )
    }

    fun updateHoldDuration(newDuration: String) {
        holdDurationText = filterDurationInput(newDuration)
        pointError = null
        val x = parsePercentInput(pointXText)
        val y = parsePercentInput(pointYText)
        if (x != null && y != null) {
            onValueChange(
                ScreenPoint.formatWithDuration(
                    x,
                    y,
                    parseHoldDurationInput(holdDurationText)
                )
            )
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (action) {
            ActionType.LINTERNA_ON, ActionType.LINTERNA_OFF -> {
                Text(
                    text = "Esta acción no necesita más datos: solo di la frase para " +
                        if (action == ActionType.LINTERNA_ON) {
                            "encender la linterna."
                        } else {
                            "apagar la linterna."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ActionType.BLOQUEAR_PANTALLA,
            ActionType.MENU_APAGADO,
            ActionType.CAPTURA_PANTALLA,
            ActionType.DESLIZAR_ABAJO,
            ActionType.DESLIZAR_ARRIBA -> {
                Text(
                    text = "Requiere el servicio de accesibilidad de AsistVoz (acciones globales y gestos). Si aún no está activo, la app te llevará a los ajustes de Accesibilidad.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
            ActionType.MUSICA_SIGUIENTE,
            ActionType.ENCENDER_PANTALLA -> {
                Text(
                    text = "Esta acción no necesita más datos: solo di la frase para ejecutarla.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ActionType.WAKE_AND_OPEN_LOCKSCREEN -> {
                Text(
                    text = "Enciende la pantalla con un wake lock de 3 s y, si está bloqueada, " +
                        "desliza hacia arriba mediante el servicio de accesibilidad para mostrar " +
                        "la pantalla de PIN/patrón/huella. No introduce ni guarda contraseñas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ActionType.KEEP_SCREEN_ON -> {
                Text(
                    text = "Mantiene la pantalla encendida con un WakeLock dedicado (máximo 30 min). " +
                        "Se libera automáticamente al detener la escucha o al decir «apaga normal».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ActionType.ALLOW_SCREEN_OFF -> {
                Text(
                    text = "Libera el bloqueo de pantalla fija y devuelve el tiempo normal de " +
                        "suspensión configurado en Android/HyperOS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            ActionType.MACRO -> {
                Text(
                    text = "Una secuencia no puede contener otra secuencia.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            ActionType.CLICK_PANTALLA,
            ActionType.DOBLE_CLICK_PANTALLA,
            ActionType.CLICK_MANTENIDO -> {
                Text(
                    text = when (action) {
                        ActionType.DOBLE_CLICK_PANTALLA ->
                            "Toca dos veces un punto exacto de la pantalla (por ejemplo, para dar me gusta). Requiere el servicio de accesibilidad de AsistVoz al ejecutar el comando."
                        ActionType.CLICK_MANTENIDO ->
                            "Mantiene pulsado un punto exacto de la pantalla (por ejemplo, para abrir una vista previa o menú). Requiere el servicio de accesibilidad de AsistVoz al ejecutar el comando."
                        else ->
                            "Toca un punto exacto de la pantalla (por ejemplo, el botón de reproducir). Requiere el servicio de accesibilidad de AsistVoz al ejecutar el comando."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = requestPointPicker,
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
                Text(
                    text = "Se minimiza AsistVoz y aparece una mira verde neón sobre otras apps. Arrástrala hasta el botón exacto y pulsa «Guardar punto».",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = pointXText,
                        onValueChange = { updatePointFields(it, pointYText) },
                        modifier = Modifier.weight(1f),
                        label = { Text("X (%)") },
                        placeholder = { Text("50") },
                        supportingText = { Text("0 a 100") },
                        isError = error != null || pointError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal
                        )
                    )
                    OutlinedTextField(
                        value = pointYText,
                        onValueChange = { updatePointFields(pointXText, it) },
                        modifier = Modifier.weight(1f),
                        label = { Text("Y (%)") },
                        placeholder = { Text("85") },
                        supportingText = { Text("0 a 100") },
                        isError = error != null || pointError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal
                        )
                    )
                }
                if (isHoldAction) {
                    OutlinedTextField(
                        value = holdDurationText,
                        onValueChange = { updateHoldDuration(it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Duración del click mantenido (ms)") },
                        placeholder = { Text("800") },
                        supportingText = {
                            Text("Entre 150 y 5000 ms. Por defecto 800 ms.")
                        },
                        isError = error != null || pointError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        )
                    )
                }
                Text(
                    text = pointError ?: error
                        ?: "Centro = X 50, Y 50 · Parte inferior = Y 85. Se guarda como 0.50,0.85 (coordenadas relativas).",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pointError != null || error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            ActionType.LLAMAR_CONTACTO,
            ActionType.ABRIR_CHAT_WHATSAPP,
            ActionType.MENSAJE_WHATSAPP -> {
                val isWhatsAppChat = action == ActionType.ABRIR_CHAT_WHATSAPP
                val isWhatsAppMessage = action == ActionType.MENSAJE_WHATSAPP
                OutlinedTextField(
                    value = phoneValue,
                    onValueChange = {
                        updatePhone(it)
                        pickedContactError = null
                        if (pickedContactNumber != null && pickedContactNumber != it) {
                            pickedContactNumber = null
                            pickedContactName = null
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Número de teléfono") },
                    placeholder = { Text("+34 600 000 000") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Phone, contentDescription = null)
                    },
                    supportingText = {
                        Text(
                            error ?: when {
                                isWhatsAppMessage ->
                                    "Abrirá el chat de WhatsApp con este número y el mensaje preescrito (opcional)."
                                isWhatsAppChat ->
                                    "Abrirá el chat de WhatsApp del número. Conserva el código de país si lo incluye; si no, usa 507."
                                else ->
                                    "Se usará el permiso de llamadas. Si lo deniegas, se abrirá el marcador."
                            }
                        )
                    },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )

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

                if (pickedContactName != null && pickedContactNumber == phoneValue) {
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
                    Text(
                        text = pickedContactError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                if (isWhatsAppMessage) {
                    OutlinedTextField(
                        value = messageValue,
                        onValueChange = { updateMessage(it) },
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

            ActionType.BUSCAR_GRUPO_WHATSAPP -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Nombre exacto del grupo") },
                    placeholder = { Text("La Banda") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Default.Group, contentDescription = null)
                    },
                    supportingText = {
                        Text(
                            error
                                ?: "Abrirá WhatsApp, pulsará Buscar, escribirá el nombre y tocará el primer resultado que coincida. Requiere accesibilidad."
                        )
                    },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None
                    )
                )
            }

            ActionType.TEMPORIZADOR -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Duración") },
                    placeholder = { Text("5 = 5 min · 5m · 30s") },
                    supportingText = {
                        Text(
                            error
                                ?: "Minutos directos (5 = 5 min) o con unidad (5m, 30s). Números de 60 o más se toman como segundos (300 = 5 min)."
                        )
                    },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = KeyboardType.Text
                    )
                )
                Text(
                    text = "Tiempo fijo rápido",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TimerQuickChips(
                    selectedValue = value,
                    onSelectMinutes = { minutes ->
                        onValueChange(TimerValue.chipValue(minutes))
                    }
                )
            }

            ActionType.BUSCAR_MUSICA -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Canción, playlist o enlace") },
                    placeholder = { Text("Scooby Doo o https://music.youtube.com/...") },
                    supportingText = {
                        Text(
                            error
                                ?: "Se pedirá al reproductor de música que reproduzca la búsqueda; también acepta enlaces como https://music.youtube.com/... o https://youtu.be/..."
                        )
                    },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None
                    )
                )
            }

            ActionType.ALARMA -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Hora de la alarma") },
                    placeholder = { Text("07:00") },
                    supportingText = {
                        Text(error ?: "Hora HH:mm (ej. 07:00)")
                    },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text)
                )
            }

            ActionType.ABRIR_APP -> {
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        onValueChange(it)
                        pickedAppPackage = null
                        pickedAppLabel = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Paquete de la app (packageName)") },
                    placeholder = { Text("com.whatsapp") },
                    supportingText = {
                        Text(
                            error
                                ?: "Escribe el packageName o elígelo de la lista de apps instaladas."
                        )
                    },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        keyboardType = KeyboardType.Uri
                    )
                )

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

                if (pickedAppLabel != null && pickedAppPackage == value) {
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
                    onValueChange = onValueChange,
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
                            error
                                ?: "Ejemplos: https://music.youtube.com/ · https://chat.whatsapp.com/... (si falta http:// o https:// se añade https://)."
                        )
                    },
                    isError = error != null,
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
                        imageVector = if (value.isBlank()) {
                            Icons.Default.FolderOpen
                        } else {
                            Icons.Default.MusicNote
                        },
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
                Text(
                    text = error
                        ?: "Se guardará el permiso de lectura del archivo. Formatos recomendados: MP3 o WAV.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }

    if (showAppPicker) {
        AppPickerDialog(
            onDismiss = { showAppPicker = false },
            onSelect = { app ->
                onValueChange(app.packageName)
                pickedAppPackage = app.packageName
                pickedAppLabel = app.label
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

private fun filterDurationInput(raw: String): String =
    raw.filter { it.isDigit() }.take(4)

private fun parseHoldDurationInput(raw: String): Int =
    (raw.trim().toIntOrNull() ?: ScreenPoint.DEFAULT_HOLD_MS)
        .coerceIn(ScreenPoint.MIN_HOLD_MS, ScreenPoint.MAX_HOLD_MS)

/**
 * Lanza el overlay selector y minimiza la tarea para que quede visible la
 * pantalla anterior (por ejemplo YouTube Music) debajo de la mira verde.
 */
private fun startPointPicker(
    context: Context,
    xPercent: Float,
    yPercent: Float,
    requestId: Long
) {
    val intent = Intent(context, PointPickerOverlayService::class.java)
        .setAction(PointPickerOverlayService.ACTION_START)
        .putExtra(PointPickerOverlayService.EXTRA_X, xPercent.coerceIn(0f, 1f))
        .putExtra(PointPickerOverlayService.EXTRA_Y, yPercent.coerceIn(0f, 1f))
        .putExtra(PointPickerOverlayService.EXTRA_REQUEST_ID, requestId)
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
