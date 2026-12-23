package com.asistvoz.app.ui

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.asistvoz.app.data.SlangEntry
import com.asistvoz.app.data.TextNormalizer
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun SlangEditorDialog(
    entry: SlangEntry?,
    captureState: AliasCaptureState,
    onDismiss: () -> Unit,
    onSave: (SlangEntry) -> Unit,
    onRecordAlias: () -> Unit,
    onStopCapture: () -> Unit,
    onConsumeCapture: () -> Unit
) {
    var word by remember(entry?.id) { mutableStateOf(entry?.word.orEmpty()) }
    var aliases by remember(entry?.id) { mutableStateOf(entry?.aliases ?: emptyList()) }
    var newAlias by remember(entry?.id) { mutableStateOf("") }
    var captureHint by remember(entry?.id) { mutableStateOf<String?>(null) }
    var wordError by remember(entry?.id) { mutableStateOf<String?>(null) }
    var aliasError by remember(entry?.id) { mutableStateOf<String?>(null) }

    fun addAlias(raw: String, fromCapture: Boolean = false): Boolean {
        val normalized = TextNormalizer.normalizePhrase(raw)
        if (normalized.isEmpty()) {
            aliasError = if (fromCapture) {
                "Vosk no reconoció ninguna palabra. Inténtalo de nuevo."
            } else {
                "Escribe un alias válido (letras o números)."
            }
            return false
        }
        if (aliases.contains(normalized)) {
            aliasError = if (fromCapture) {
                "Vosk transcribió «$normalized», que ya está en la lista de alias."
            } else {
                "El alias «$normalized» ya está en la lista."
            }
            return false
        }
        aliases = aliases + normalized
        aliasError = null
        return true
    }

    val capturedAlias = (captureState as? AliasCaptureState.Success)?.alias
    LaunchedEffect(capturedAlias) {
        if (capturedAlias != null) {
            // No se guarda sola: se coloca en el campo editable para que el
            // usuario la revise o corrija antes de añadirla.
            newAlias = capturedAlias
            aliasError = null
            captureHint = "Vosk capturó «$capturedAlias». Revísalo o edítalo y pulsa Añadir."
            onConsumeCapture()
        }
    }

    fun trySave() {
        val normalizedWord = TextNormalizer.normalizePhrase(word)
        when {
            normalizedWord.isEmpty() -> {
                wordError = "Escribe la palabra de jerga."
                return
            }

            normalizedWord.contains(' ') -> {
                wordError = "Escribe una sola palabra, sin espacios."
                return
            }
        }

        val normalizedAliases = aliases
            .map { TextNormalizer.normalizePhrase(it) }
            .filter { it.isNotEmpty() }
            .distinct()
        if (normalizedAliases.isEmpty()) {
            aliasError = "Añade al menos un alias o graba una pronunciación con Vosk."
            return
        }

        onSave(
            SlangEntry(
                id = entry?.id ?: UUID.randomUUID().toString(),
                word = normalizedWord,
                aliases = normalizedAliases
            )
        )
    }

    val isBusy = captureState is AliasCaptureState.Preparing ||
        captureState is AliasCaptureState.Recording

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
                                text = if (entry == null) "Nueva entrada de jerga" else "Editar entrada de jerga",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Asocia una palabra de tus frases con cómo la entiende Vosk.",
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
                        value = word,
                        onValueChange = {
                            word = it
                            wordError = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Palabra de jerga") },
                        placeholder = { Text("xuxa") },
                        supportingText = {
                            Text(
                                wordError
                                    ?: "Una sola palabra, en minúsculas y sin tildes. Ejemplo: xuxa."
                            )
                        },
                        isError = wordError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None
                        )
                    )

                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = "Cómo lo escucha Vosk",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))

                    Button(
                        onClick = onRecordAlias,
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isBusy) {
                                "Grabando con Vosk…"
                            } else {
                                "🎙️ Grabar cómo lo escucha Vosk"
                            }
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    when (captureState) {
                        AliasCaptureState.Idle -> {
                            Text(
                                text = "Se pausa la escucha si está activa y Vosk escucha en modo libre durante 2 s (o pulsa Detener). Lo que transcriba se coloca en el campo editable de abajo.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AliasCaptureState.Preparing -> {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Pausando la escucha y preparando el modelo…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        is AliasCaptureState.Recording -> {
                            LinearProgressIndicator(
                                progress = captureState.progress.coerceIn(0f, 1f),
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Escuchando 2 s… di la palabra ahora (${(captureState.progress.coerceIn(0f, 1f) * 100f).roundToInt()} %)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onStopCapture,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Detener")
                            }
                        }

                        is AliasCaptureState.Success -> {
                            Text(
                                text = "Vosk transcribió: «${captureState.alias}»",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        is AliasCaptureState.Error -> {
                            Text(
                                text = captureState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    Spacer(Modifier.height(18.dp))

                    Text(
                        text = "Alias fonéticos (${aliases.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = newAlias,
                            onValueChange = {
                                newAlias = it
                                aliasError = null
                            },
                            modifier = Modifier.weight(1f),
                            label = { Text("Alias (editable)") },
                            placeholder = { Text("chucha") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None
                            )
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (addAlias(newAlias)) {
                                    newAlias = ""
                                    captureHint = null
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Añadir")
                        }
                    }

                    if (captureHint != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = captureHint.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (aliasError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = aliasError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    if (aliases.isEmpty()) {
                        Text(
                            text = "Aún no hay alias. Añádelos a mano o graba cómo lo pronuncia Vosk.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            aliases.forEach { alias ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Row(
                                        modifier = Modifier.padding(
                                            start = 12.dp,
                                            end = 4.dp,
                                            top = 2.dp,
                                            bottom = 2.dp
                                        ),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Mic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "«$alias»",
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                        IconButton(
                                            onClick = {
                                                aliases = aliases - alias
                                                aliasError = null
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Eliminar alias $alias",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Se guardan todos los alias. En la gramática se usarán hasta 12 por palabra y hasta 24 variantes por frase, sin tope global de frases.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = onDismiss) {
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
                            Text(if (entry == null) "Guardar entrada" else "Guardar cambios")
                        }
                    }
                }
            }
        }
    }
}
