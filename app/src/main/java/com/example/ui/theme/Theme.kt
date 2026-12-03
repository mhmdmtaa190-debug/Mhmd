package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val MidadDarkColorScheme = darkColorScheme(
    primary = CyanGlow,
    onPrimary = ObsidianBg,
    primaryContainer = GlassUserBubbleStart,
    onPrimaryContainer = TextPrimary,
    secondary = IndigoGlow,
    onSecondary = ObsidianBg,
    secondaryContainer = GlassSurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = VioletAccent,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = DeepSlate,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    error = RoseError,
    onError = ObsidianBg
)

val MidadShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun MidadTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MidadDarkColorScheme,
        typography = MidadTypography,
        shapes = MidadShapes,
        content = content
    )
}
