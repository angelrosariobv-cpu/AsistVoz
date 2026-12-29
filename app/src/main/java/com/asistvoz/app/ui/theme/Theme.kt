package com.asistvoz.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Paleta Negro + color de acento neón dinámico (por defecto Verde Neón).
internal val NeonGreen = Color(0xFF00FF1A)
val LocalAccentColor = staticCompositionLocalOf { NeonGreen }

private fun buildAsistVozColors(accent: Color) = darkColorScheme(
    primary = accent,
    onPrimary = Color(0xFF000000),
    primaryContainer = lerp(Color(0xFF0D110E), accent, 0.22f),
    onPrimaryContainer = lerp(accent, Color.White, 0.72f),
    secondary = lerp(accent, Color.White, 0.28f),
    onSecondary = Color(0xFF000000),
    secondaryContainer = lerp(Color(0xFF0D110E), accent, 0.14f),
    onSecondaryContainer = lerp(accent, Color.White, 0.75f),
    tertiary = lerp(accent, Color.White, 0.45f),
    onTertiary = Color(0xFF000000),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0D110E),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF111613),
    onSurfaceVariant = Color(0xFFA0A8A2),
    outline = accent,
    outlineVariant = lerp(Color(0xFF0D110E), accent, 0.18f),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000),
    errorContainer = Color(0xFF3A0B0B),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainer = lerp(Color(0xFF0D110E), accent, 0.09f),
    surfaceContainerHigh = lerp(Color(0xFF0D110E), accent, 0.13f),
    surfaceContainerLow = lerp(Color(0xFF0D110E), accent, 0.04f)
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
    val accent by ThemeColorRepository.accent.collectAsState()
    val colors = remember(accent) { buildAsistVozColors(accent) }
    CompositionLocalProvider(LocalAccentColor provides accent) {
        MaterialTheme(
            colorScheme = colors,
            typography = AsistVozTypography,
            content = content
        )
    }
}
