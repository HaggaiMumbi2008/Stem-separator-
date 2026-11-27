package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val StemxDarkColorScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = ObsidianBg,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanPrimary,
    secondary = MelodyViolet,
    onSecondary = ObsidianBg,
    secondaryContainer = ColorTokens.VioletContainer,
    onSecondaryContainer = MelodyViolet,
    tertiary = DrumsAmber,
    onTertiary = ObsidianBg,
    tertiaryContainer = ColorTokens.AmberContainer,
    onTertiaryContainer = DrumsAmber,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ConsoleSurface,
    onSurface = TextPrimary,
    surfaceVariant = ConsoleSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ConsoleSurface,
    surfaceContainer = ConsoleSurfaceHigh,
    surfaceContainerHigh = ConsoleSurfaceHighest,
    outline = ConsoleBorder,
    outlineVariant = ColorTokens.SubtleBorder,
    error = CoralError,
    onError = ObsidianBg
)

private object ColorTokens {
    val VioletContainer = androidx.compose.ui.graphics.Color(0xFF281B4A)
    val AmberContainer = androidx.compose.ui.graphics.Color(0xFF3A2800)
    val SubtleBorder = androidx.compose.ui.graphics.Color(0xFF1E2636)
}

val StemxShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun StemxAiTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = StemxDarkColorScheme,
        typography = StemxTypography,
        shapes = StemxShapes,
        content = content
    )
}
