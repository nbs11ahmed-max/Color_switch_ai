package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorPilotColorScheme = darkColorScheme(
    primary = CyanSwitch,
    onPrimary = ObsidianBg,
    primaryContainer = ObsidianSurfaceHighest,
    onPrimaryContainer = CyanSwitch,
    secondary = MagentaSwitch,
    onSecondary = TextPrimary,
    secondaryContainer = ObsidianSurfaceHigh,
    onSecondaryContainer = MagentaSwitch,
    tertiary = YellowSwitch,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    outline = ObsidianBorder,
    error = DangerCrimson,
    onError = TextPrimary
)

private val ColorPilotShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ColorPilotTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ColorPilotColorScheme,
        typography = Typography,
        shapes = ColorPilotShapes,
        content = content
    )
}
