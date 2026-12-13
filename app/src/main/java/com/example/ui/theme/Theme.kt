package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MarsJarvisColorScheme = darkColorScheme(
    primary = GoldPrimary,
    onPrimary = ObsidianVoid,
    primaryContainer = GoldContainer,
    onPrimaryContainer = ArcCyanSoft,
    secondary = GoldAmber,
    onSecondary = ObsidianVoid,
    secondaryContainer = MarsEmberContainer,
    onSecondaryContainer = MarsEmberSoft,
    tertiary = OrbEmerald,
    onTertiary = ObsidianVoid,
    tertiaryContainer = SignalEmeraldContainer,
    onTertiaryContainer = OrbEmerald,
    background = ObsidianVoid,
    onBackground = TextPrimary,
    surface = DeepSpaceSurface,
    onSurface = TextPrimary,
    surfaceVariant = HudGlassPanel,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = HudGlassPanel,
    surfaceContainerHigh = HudGlassPanelElevated,
    outline = HudBorderCyan,
    outlineVariant = HudBorderMuted,
    error = AlertAmber,
    onError = ObsidianVoid,
    errorContainer = AlertAmberContainer,
    onErrorContainer = AlertAmber
)

val MarsJarvisShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MarsJarvisTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MarsJarvisColorScheme,
        typography = MarsJarvisTypography,
        shapes = MarsJarvisShapes,
        content = content
    )
}
