package com.asistvoz.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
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
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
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
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.TextNormalizer
import com.asistvoz.app.data.VoiceCommand
import java.util.UUID

private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

@Composable
fun CommandEditorDialog(
    command: VoiceCommand?,
    onDismiss: () -> Unit,
    onSave: (VoiceCommand) -> Unit,
    onRequestCallPermission: () -> Unit
) {
    val context = LocalContext.current
    var phrasesText by remember(command?.id) {
        mutableStateOf(command?.phrases?.joinToString(", ").orEmpty())
    }
    var action by remember(command?.id) {
        mutableStateOf(command?.action ?: ActionType.LINTERNA_ON)
    }
    var value by remember(command?.id) {
        mutableStateOf(command?.value.orEmpty())
    }
    var phrasesError by remember(command?.id) { mutableStateOf<String?>(null) }
    var valueError by remember(command?.id) { mutableStateOf<String?>(null) }
    var actionMenuExpanded by remember { mutableStateOf(false) }
    var pickedContactName by remember(command?.id) { mutableStateOf<String?>(null) }
    var pickedContactError by remember(command?.id) { mutableStateOf<String?>(null) }
    var pickedAppLabel by remember(command?.id) { mutableStateOf<String?>(null) }
    var showAppPicker by remember { mutableStateOf(false) }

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
                pickedContactError = "No se encontró una app de contactos en este dispositivo."
            }
    }

    fun trySave() {
        val normalizedPhrases = TextNormalizer.normalizePhrases(phrasesText)
        if (normalizedPhrases.isEmpty()) {
            phrasesError = "Escribe al menos una frase para activar el comando."
            return
        }

        val finalValue: String
        when (action) {
            ActionType.LINTERNA_ON, ActionType.LINTERNA_OFF -> finalValue = ""
            ActionType.LLAMAR_CONTACTO, ActionType.ABRIR_CHAT_WHATSAPP -> {
                finalValue = value.trim()
                if (finalValue.none { it.isDigit() }) {
                    valueError = "Escribe un número de teléfono válido."
                    return
                }
            }

            ActionType.ABRIR_APP -> {
                finalValue = value.trim()
                if (!PACKAGE_NAME_REGEX.matches(finalValue)) {
                    valueError = "Escribe un packageName válido (por ejemplo, com.whatsapp)."
                    return
                }
            }

            ActionType.REPRODUCIR_AUDIO -> {
                finalValue = value.trim()
                if (finalValue.isEmpty()) {
                    valueError = "Elige un archivo de audio de tu teléfono."
                    return
                }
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
                            ActionType.entries.forEach { option ->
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
                                            value = if (command != null && command.action == option) {
                                                command.value
                                            } else {
                                                ""
                                            }
                                            valueError = null
                                            pickedContactName = null
                                            pickedContactError = null
                                            pickedAppLabel = null
                                            when (option) {
                                                ActionType.LLAMAR_CONTACTO -> onRequestCallPermission()
                                                else -> Unit
                                            }
                                        }
                                        actionMenuExpanded = false
                                    }
                                )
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

                        ActionType.LLAMAR_CONTACTO, ActionType.ABRIR_CHAT_WHATSAPP -> {
                            val isWhatsAppChat = action == ActionType.ABRIR_CHAT_WHATSAPP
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
                                            ?: if (isWhatsAppChat) {
                                                "Abrirá el chat de WhatsApp del número. Conserva el código de país si lo incluye; si no, usa 507."
                                            } else {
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
