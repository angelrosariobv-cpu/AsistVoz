package com.asistvoz.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Paleta Negro + Verde Neón.
internal val NeonGreen = Color(0xFF00FF1A)

private val AsistVozColors = darkColorScheme(
    primary = NeonGreen,
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF063B0D),
    onPrimaryContainer = Color(0xFFB6FFB8),
    secondary = Color(0xFF39FF88),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF0A2412),
    onSecondaryContainer = Color(0xFFC8FFD4),
    tertiary = Color(0xFF7CFFCB),
    onTertiary = Color(0xFF000000),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0D110E),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF111A13),
    onSurfaceVariant = Color(0xFFA0A8A2),
    outline = NeonGreen,
    outlineVariant = Color(0xFF1E3322),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000),
    errorContainer = Color(0xFF3A0B0B),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainer = Color(0xFF0B120C),
    surfaceContainerHigh = Color(0xFF0D1710),
    surfaceContainerLow = Color(0xFF070A08)
)

private val AsistVozTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun AsistVozTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AsistVozColors,
        typography = AsistVozTypography,
        content = content
    )
}
