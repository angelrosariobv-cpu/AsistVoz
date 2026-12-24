package com.asistvoz.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.asistvoz.app.data.TimerValue
import com.asistvoz.app.ui.theme.neonGlow

/** Chip rápido con estética negro + verde neón y glow cuando está activo. */
@Composable
internal fun NeonChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(50)
    val colors = MaterialTheme.colorScheme
    val baseModifier = if (selected) {
        modifier.neonGlow(
            cornerRadius = 50.dp,
            glowRadius = 10.dp,
            alpha = 0.45f
        )
    } else {
        modifier
    }
    Surface(
        modifier = baseModifier
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) colors.primary else colors.surfaceVariant,
        contentColor = if (selected) colors.onPrimary else colors.primary,
        border = BorderStroke(
            1.dp,
            colors.primary.copy(alpha = if (selected) 1f else 0.55f)
        )
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Botones rápidos de duración fija para el temporizador. */
@Composable
internal fun TimerQuickChips(
    selectedValue: String,
    onSelectMinutes: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedSeconds = TimerValue.parseSeconds(selectedValue)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val rows = listOf(TimerValue.quickMinutes.take(3), TimerValue.quickMinutes.drop(3))
        rows.forEach { rowMinutes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowMinutes.forEach { minutes ->
                    NeonChip(
                        text = "$minutes min",
                        selected = selectedSeconds == minutes * 60,
                        onClick = { onSelectMinutes(minutes) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
