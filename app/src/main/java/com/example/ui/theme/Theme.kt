package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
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
    customStyle: CustomUiStyle? = null,
    content: @Composable () -> Unit
) {
    val activeStyle = customStyle?.takeIf { it.isCustomActive } ?: CustomUiStyle.DEFAULT

    val primary by animateColorAsState(activeStyle.primaryColor, tween(420), label = "theme_primary")
    val onPrimary by animateColorAsState(activeStyle.onPrimaryColor, tween(420), label = "theme_on_primary")
    val secondary by animateColorAsState(activeStyle.secondaryColor, tween(420), label = "theme_secondary")
    val accent by animateColorAsState(activeStyle.accentColor, tween(420), label = "theme_accent")
    val background by animateColorAsState(activeStyle.backgroundColor, tween(420), label = "theme_bg")
    val surface by animateColorAsState(activeStyle.surfaceColor, tween(420), label = "theme_surface")
    val cardSurface by animateColorAsState(activeStyle.cardSurfaceColor, tween(420), label = "theme_card")
    val cardElevated by animateColorAsState(activeStyle.cardElevatedColor, tween(420), label = "theme_card_hi")
    val border by animateColorAsState(activeStyle.borderColor, tween(420), label = "theme_border")
    val textPrimary by animateColorAsState(activeStyle.textPrimaryColor, tween(420), label = "theme_text1")
    val textSecondary by animateColorAsState(activeStyle.textSecondaryColor, tween(420), label = "theme_text2")

    val colorScheme: ColorScheme = if (!activeStyle.isCustomActive) {
        MarsJarvisColorScheme
    } else if (background.luminance() > 0.5f) {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primary.copy(alpha = 0.16f),
            onPrimaryContainer = textPrimary,
            secondary = secondary,
            onSecondary = onPrimary,
            secondaryContainer = secondary.copy(alpha = 0.16f),
            onSecondaryContainer = textPrimary,
            tertiary = accent,
            onTertiary = onPrimary,
            tertiaryContainer = accent.copy(alpha = 0.16f),
            onTertiaryContainer = textPrimary,
            background = background,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = cardSurface,
            onSurfaceVariant = textSecondary,
            surfaceContainer = cardSurface,
            surfaceContainerHigh = cardElevated,
            outline = border,
            outlineVariant = border.copy(alpha = 0.45f),
            error = Color(0xFFDC2626),
            onError = Color.White
        )
    } else {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primary.copy(alpha = 0.18f),
            onPrimaryContainer = textPrimary,
            secondary = secondary,
            onSecondary = onPrimary,
            secondaryContainer = secondary.copy(alpha = 0.18f),
            onSecondaryContainer = textPrimary,
            tertiary = accent,
            onTertiary = onPrimary,
            tertiaryContainer = accent.copy(alpha = 0.18f),
            onTertiaryContainer = textPrimary,
            background = background,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = cardSurface,
            onSurfaceVariant = textSecondary,
            surfaceContainer = cardSurface,
            surfaceContainerHigh = cardElevated,
            outline = border,
            outlineVariant = border.copy(alpha = 0.45f),
            error = StatusErrorRed,
            onError = Color.Black
        )
    }

    val radius = activeStyle.effectiveCardCornerDp.coerceIn(0, 30)
    val shapes = if (!activeStyle.isCustomActive) {
        MarsJarvisShapes
    } else {
        Shapes(
            extraSmall = RoundedCornerShape((radius * 0.35f).dp),
            small = RoundedCornerShape((radius * 0.6f).dp),
            medium = RoundedCornerShape(radius.dp),
            large = RoundedCornerShape((radius * 1.2f).coerceAtMost(32f).dp),
            extraLarge = RoundedCornerShape((radius * 1.4f).coerceAtMost(36f).dp)
        )
    }

    val typography: Typography = if (!activeStyle.isCustomActive) {
        MarsJarvisTypography
    } else {
        val displayFamily: FontFamily = when (activeStyle.fontStyle) {
            "clean", "rounded" -> SpaceGroteskFontFamily
            "mono" -> JetBrainsMonoFontFamily
            "editorial" -> FontFamily.Serif
            "condensed" -> FontFamily.SansSerif
            else -> OrbitronFontFamily
        }
        val bodyFamily: FontFamily = when (activeStyle.fontStyle) {
            "mono" -> JetBrainsMonoFontFamily
            "editorial", "condensed" -> FontFamily.SansSerif
            else -> SpaceGroteskFontFamily
        }
        MarsJarvisTypography.copy(
            displaySmall = MarsJarvisTypography.displaySmall.copy(fontFamily = displayFamily),
            headlineMedium = MarsJarvisTypography.headlineMedium.copy(fontFamily = displayFamily),
            headlineSmall = MarsJarvisTypography.headlineSmall.copy(fontFamily = displayFamily),
            titleLarge = MarsJarvisTypography.titleLarge.copy(fontFamily = bodyFamily),
            titleMedium = MarsJarvisTypography.titleMedium.copy(fontFamily = bodyFamily),
            titleSmall = MarsJarvisTypography.titleSmall.copy(fontFamily = displayFamily),
            bodyLarge = MarsJarvisTypography.bodyLarge.copy(fontFamily = bodyFamily),
            bodyMedium = MarsJarvisTypography.bodyMedium.copy(fontFamily = bodyFamily),
            labelLarge = MarsJarvisTypography.labelLarge.copy(fontFamily = bodyFamily)
        )
    }

    CompositionLocalProvider(LocalMarsUiStyle provides activeStyle) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content
        )
    }
}
