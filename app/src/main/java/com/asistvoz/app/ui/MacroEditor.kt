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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asistvoz.app.data.ActionType
import com.asistvoz.app.data.MacroStep

/**
 * Editor de pasos para la acción MACRO / Secuencia. Permite añadir, eliminar,
 * reordenar y configurar cada paso con su acción, valor y pausa.
 *
 * Cada paso reutiliza [ActionValueInput], así que tiene exactamente los mismos
 * selectores de contactos, apps, audio, punto en pantalla, enlaces y chips de
 * tiempo que el diálogo de un comando normal.
 */
@Composable
internal fun MacroStepsEditor(
    steps: List<MacroStep>,
    error: String?,
    onStepsChange: (List<MacroStep>) -> Unit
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
                }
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
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val type = ActionType.entries.firstOrNull { it.name == step.actionType }
        ?: ActionType.LINTERNA_ON
    val summary = remember(type, step.value) {
        actionStepSummary(type, step.value) { packageName ->
            resolveAppLabel(context, packageName)
        }
    }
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

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = colors.primary.copy(alpha = 0.10f)
            ) {
                Text(
                    text = summary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(8.dp))

            ActionValueInput(
                action = type,
                value = step.value,
                onValueChange = { updated ->
                    onUpdate(step.copy(value = updated))
                }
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

private fun formatDelay(delayMs: Long): String = "$delayMs ms"
