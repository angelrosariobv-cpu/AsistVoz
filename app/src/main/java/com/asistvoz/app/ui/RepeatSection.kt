package com.asistvoz.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * Sección desplegable/opcional «Repetir acción (bucle)» para el diálogo de
 * crear/editar comando. Duración total e intervalo en segundos con chips
 * rápidos (15/30/60/120 s y 1/2/5/10 s).
 */
@Composable
internal fun RepeatActionSection(
    enabled: Boolean,
    durationText: String,
    intervalText: String,
    error: String?,
    onEnabledChange: (Boolean) -> Unit,
    onDurationChange: (String) -> Unit,
    onIntervalChange: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (enabled) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Repetir acción (bucle)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Ejecuta esta acción cada cierto intervalo durante la duración total.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange
                )
            }

            if (enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = onDurationChange,
                        modifier = Modifier.weight(1f),
                        label = { Text("Duración total (s)") },
                        placeholder = { Text("60") },
                        isError = error != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = intervalText,
                        onValueChange = onIntervalChange,
                        modifier = Modifier.weight(1f),
                        label = { Text("Intervalo (s)") },
                        placeholder = { Text("5") },
                        isError = error != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                Text(
                    text = "Duración total rápida",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(15, 30, 60, 120).forEach { seconds ->
                        NeonChip(
                            text = "${seconds}s",
                            selected = durationText.trim().toIntOrNull() == seconds,
                            onClick = { onDurationChange(seconds.toString()) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(
                    text = "Intervalo rápido",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(1, 2, 5, 10).forEach { seconds ->
                        NeonChip(
                            text = "${seconds}s",
                            selected = intervalText.trim().toIntOrNull() == seconds,
                            onClick = { onIntervalChange(seconds.toString()) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error
                    )
                } else {
                    Text(
                        text = "Mientras el bucle esté activo verás un banner «Detener bucle»; también puedes tocar la burbuja flotante para pararlo al instante.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

internal fun filterRepeatSecondsInput(raw: String): String =
    raw.filter { it.isDigit() }.take(6)
