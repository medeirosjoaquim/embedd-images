package com.imgsim.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Palette: a warm coral accent over cool near-black / near-white surfaces.
val Coral = Color(0xFFFF6B5E)
val CoralDeep = Color(0xFFE8503F)
val Amber = Color(0xFFFFB347)
val Ink = Color(0xFF0E1013)
val InkElevated = Color(0xFF181B20)
val Paper = Color(0xFFF7F7F9)

private val Dark = darkColorScheme(
    primary = Coral,
    onPrimary = Color.White,
    primaryContainer = CoralDeep.copy(alpha = 0.35f),
    onPrimaryContainer = Color.White,
    secondary = Amber,
    onSecondary = Ink,
    secondaryContainer = Amber.copy(alpha = 0.22f),
    onSecondaryContainer = Amber,
    background = Ink,
    onBackground = Color(0xFFECECEF),
    surface = Ink,
    onSurface = Color(0xFFECECEF),
    surfaceVariant = InkElevated,
    onSurfaceVariant = Color(0xFFA8ACB5),
    surfaceContainer = InkElevated,
    surfaceContainerHigh = Color(0xFF20242A),
    surfaceContainerHighest = Color(0xFF262B32),
    outline = Color(0xFF3A404A),
    outlineVariant = Color(0xFF2A2F37),
    error = Color(0xFFFF5A5F),
)

private val Light = lightColorScheme(
    primary = CoralDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE1DD),
    onPrimaryContainer = Color(0xFF5A140C),
    secondary = Color(0xFFB86A00),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE7C2),
    onSecondaryContainer = Color(0xFF5A3A00),
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEDEEF2),
    onSurfaceVariant = Color(0xFF5C616B),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE9EAEF),
    outline = Color(0xFFD3D6DD),
    outlineVariant = Color(0xFFE2E4EA),
    error = Color(0xFFD8323A),
)

val AppTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 27.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

@Composable
fun ImgSimTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
}
