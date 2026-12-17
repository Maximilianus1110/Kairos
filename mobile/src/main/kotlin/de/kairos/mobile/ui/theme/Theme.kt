package de.kairos.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val KairosDarkColorScheme = darkColorScheme(
    primary = KairosColors.Primary,
    onPrimary = KairosColors.TextPrimary,
    primaryContainer = KairosColors.PrimaryDeep,
    onPrimaryContainer = KairosColors.TextPrimary,
    secondary = KairosColors.PrimaryLight,
    onSecondary = KairosColors.OnPlayButton,
    background = KairosColors.Background,
    onBackground = KairosColors.TextPrimary,
    surface = KairosColors.Surface,
    onSurface = KairosColors.TextPrimary,
    surfaceVariant = KairosColors.SurfaceElevated,
    onSurfaceVariant = KairosColors.TextSecondary,
    outline = KairosColors.Border,
    outlineVariant = KairosColors.Border.copy(alpha = 0.6f),
    error = KairosColors.Error,
    onError = KairosColors.OnPlayButton
)

/**
 * Verbindliches Dark-first Kairos-Theme ohne Material-Dynamic-Colors.
 */
@Composable
fun KairosTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KairosDarkColorScheme,
        typography = KairosTypography,
        shapes = KairosMaterialShapes,
        content = content
    )
}
