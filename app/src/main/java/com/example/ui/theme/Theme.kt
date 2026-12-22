package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val JarvisColorScheme = darkColorScheme(
    primary = ArcCyan,
    onPrimary = VoidNavy,
    primaryContainer = ArcCyanContainer,
    onPrimaryContainer = ArcCyanBright,
    secondary = StarkCobalt,
    onSecondary = HudTextPrimary,
    secondaryContainer = StarkCobaltContainer,
    onSecondaryContainer = HudTextPrimary,
    tertiary = ReactorAmber,
    onTertiary = VoidNavy,
    tertiaryContainer = ReactorAmberContainer,
    onTertiaryContainer = ReactorAmber,
    error = SignalRed,
    onError = HudTextPrimary,
    errorContainer = SignalRedContainer,
    onErrorContainer = SignalRed,
    background = VoidNavy,
    onBackground = HudTextPrimary,
    surface = ObsidianPanel,
    onSurface = HudTextPrimary,
    surfaceVariant = HudSurface,
    onSurfaceVariant = HudTextSecondary,
    surfaceContainerLowest = VoidNavy,
    surfaceContainerLow = ObsidianPanel,
    surfaceContainer = HudSurface,
    surfaceContainerHigh = HudSurfaceElevated,
    surfaceContainerHighest = HudSurfaceHighest,
    outline = HudBorder,
    outlineVariant = HudBorder.copy(alpha = 0.55f),
)

private val JarvisShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun JarvisTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content,
    )
}
