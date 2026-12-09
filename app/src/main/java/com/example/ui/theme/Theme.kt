package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AurelDarkColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = ObsidianBlack,
    primaryContainer = SurfaceElevated,
    onPrimaryContainer = ChampagneBright,
    secondary = ImperialGold,
    onSecondary = ObsidianBlack,
    secondaryContainer = SurfaceGlass,
    onSecondaryContainer = PureWhite,
    tertiary = WarmAmberGold,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = PureWhite,
    surface = DeepAnthracite,
    onSurface = PureWhite,
    surfaceVariant = SurfaceGlass,
    onSurfaceVariant = BrushedSilver,
    outline = GlassBorderLight,
    outlineVariant = GlassBorderIce,
    error = CoralAlert,
    onError = ObsidianBlack
)

val AurelShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

@Composable
fun AurelTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AurelDarkColorScheme,
        typography = AurelTypography,
        shapes = AurelShapes,
        content = content
    )
}
