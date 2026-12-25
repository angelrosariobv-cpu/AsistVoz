package com.asistvoz.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.MacroStep
import com.asistvoz.app.data.TimerValue

/**
 * Editor de pasos para la acción MACRO / Secuencia. Permite añadir, eliminar,
 * reordenar y configurar cada paso con su acción, valor y pausa.
 */
@Composable
internal fun MacroStepsEditor(
    steps: List<MacroStep>,
    error: String?,
    onStepsChange: (List<MacroStep>) -> Unit,
    onPickPoint: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (steps.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = "Aún no hay pasos. Pulsa «Agregar paso» para crear tu secuencia.",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        steps.forEachIndexed { index, step ->
            MacroStepCard(
                index = index,
                total = steps.size,
                step = step,
                onUpdate = { updated ->
                    val copy = steps.toMutableList()
                    if (index in copy.indices) {
                        copy[index] = updated
                        onStepsChange(copy)
                    }
                },
                onMoveUp = {
                    if (index > 0) {
                        val copy = steps.toMutableList()
                        val previous = copy[index - 1]
                        copy[index - 1] = copy[index]
                        copy[index] = previous
                        onStepsChange(copy)
                    }
                },
                onMoveDown = {
                    if (index < steps.lastIndex) {
                        val copy = steps.toMutableList()
                        val next = copy[index + 1]
                        copy[index + 1] = copy[index]
                        copy[index] = next
                        onStepsChange(copy)
                    }
                },
                onDelete = {
                    onStepsChange(steps.filterIndexed { i, _ -> i != index })
                },
                onPickPoint = { onPickPoint(index) }
            )
        }

        OutlinedButton(
            onClick = {
                onStepsChange(steps + MacroStep(actionType = ActionType.LINTERNA_ON.name))
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text("Agregar paso")
        }

        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun MacroStepCard(
    index: Int,
    total: Int,
    step: MacroStep,
    onUpdate: (MacroStep) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onPickPoint: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val type = ActionType.entries.firstOrNull { it.name == step.actionType }
        ?: ActionType.LINTERNA_ON
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = colors.primary
                ) {
                    Box(
                        modifier = Modifier.size(26.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.onPrimary
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Paso ${index + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Subir paso",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < total - 1,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Bajar paso",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Eliminar paso",
                        tint = colors.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Box {
                OutlinedButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = actionIcon(type),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = actionTitle(type),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Start,
                        color = colors.onSurface
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    ActionCategory.entries
                        .filter { it != ActionCategory.MACRO }
                        .forEach { category ->
                            val options = ActionType.entries.filter {
                                it != ActionType.MACRO && actionCategory(it) == category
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
                                    color = colors.primary
                                )
                                options.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(actionTitle(option)) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = actionIcon(option),
                                                contentDescription = null,
                                                tint = colors.primary
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            if (option.name != step.actionType) {
                                                onUpdate(
                                                    step.copy(
                                                        actionType = option.name,
                                                        value = ""
                                                    )
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                }
            }

            Spacer(Modifier.height(8.dp))

            MacroStepValueEditor(
                step = step,
                type = type,
                onUpdate = onUpdate,
                onPickPoint = onPickPoint
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Pausa antes del siguiente paso",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            MacroStep.quickDelaysMs.chunked(3).forEach { rowDelays ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    rowDelays.forEach { delayMs ->
                        NeonChip(
                            text = formatDelay(delayMs),
                            selected = step.delayMs == delayMs,
                            onClick = { onUpdate(step.copy(delayMs = delayMs)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(3 - rowDelays.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            if (step.delayMs !in MacroStep.quickDelaysMs) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Pausa actual: ${step.delayMs} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary
                )
            }
        }
    }
}

@Composable
private fun MacroStepValueEditor(
    step: MacroStep,
    type: ActionType,
    onUpdate: (MacroStep) -> Unit,
    onPickPoint: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    when (type) {
        ActionType.BUSCAR_MUSICA -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Canción o playlist") },
            placeholder = { Text("Scooby Doo") },
            singleLine = true
        )

        ActionType.TEMPORIZADOR -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = step.value,
                onValueChange = { onUpdate(step.copy(value = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Duración") },
                placeholder = { Text("5 = 5 min · 5m · 30s") },
                supportingText = { Text("Minutos directos (5) o con unidad (5m, 30s).") },
                singleLine = true
            )
            TimerQuickChips(
                selectedValue = step.value,
                onSelectMinutes = { minutes ->
                    onUpdate(step.copy(value = TimerValue.chipValue(minutes)))
                }
            )
        }

        ActionType.ALARMA -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Hora de la alarma") },
            placeholder = { Text("07:00") },
            singleLine = true
        )

        ActionType.LLAMAR_CONTACTO,
        ActionType.ABRIR_CHAT_WHATSAPP -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Número de teléfono") },
            placeholder = { Text("+507 6000 0000") },
            singleLine = true
        )

        ActionType.MENSAJE_WHATSAPP -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Número|mensaje") },
            placeholder = { Text("50760000000|Hola") },
            singleLine = true
        )

        ActionType.ABRIR_APP -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Paquete de la app (packageName)") },
            placeholder = { Text("com.whatsapp") },
            singleLine = true
        )

        ActionType.ABRIR_URL -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("URL o enlace") },
            placeholder = { Text("https://music.youtube.com/") },
            supportingText = { Text("Si falta http:// o https:// se añade https://.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                keyboardType = KeyboardType.Uri
            )
        )

        ActionType.CLICK_PANTALLA -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = step.value,
                onValueChange = { onUpdate(step.copy(value = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Coordenadas x%,y%") },
                placeholder = { Text("0.50,0.85") },
                supportingText = { Text("0.50,0.85 = centro horizontal, parte inferior.") },
                singleLine = true
            )
            OutlinedButton(
                onClick = onPickPoint,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.TouchApp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Elegir punto en pantalla")
            }
        }

        ActionType.REPRODUCIR_AUDIO -> OutlinedTextField(
            value = step.value,
            onValueChange = { onUpdate(step.copy(value = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("URI del audio") },
            placeholder = { Text("content://…") },
            singleLine = true
        )

        ActionType.MACRO -> Text(
            text = "Una secuencia no puede contener otra secuencia.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.error
        )

        ActionType.LINTERNA_ON,
        ActionType.LINTERNA_OFF,
        ActionType.MODO_SILENCIO,
        ActionType.MODO_VIBRAR,
        ActionType.MODO_NORMAL,
        ActionType.SUBIR_VOLUMEN,
        ActionType.BAJAR_VOLUMEN,
        ActionType.MUSICA_ANTERIOR,
        ActionType.MUSICA_PLAY_PAUSA,
        ActionType.MUSICA_SIGUIENTE,
        ActionType.BLOQUEAR_PANTALLA,
        ActionType.MENU_APAGADO,
        ActionType.CAPTURA_PANTALLA,
        ActionType.DESLIZAR_ABAJO -> Text(
            text = "Esta acción no necesita datos adicionales.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
    }
}

private fun formatDelay(delayMs: Long): String = "$delayMs ms"
