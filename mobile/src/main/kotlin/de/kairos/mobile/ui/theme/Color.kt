package de.kairos.mobile.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Zentrale Design-Tokens für Kairos Android Mobile gemäß DESIGN.md Abschnitt 2.
 * Keine Standard-Material-Farben oder dynamische Systemfarben über das Branding legen.
 */
object KairosColors {
    val Background = Color(0xFF070B12)
    val Surface = Color(0xFF101722)
    val SurfaceElevated = Color(0xFF1A2330)
    val Border = Color(0xFF293544)

    val Primary = Color(0xFF329BFF)
    val PrimaryLight = Color(0xFF72D9FF)
    val PrimaryDeep = Color(0xFF2454DB)

    val TextPrimary = Color(0xFFF5F7FC)
    val TextSecondary = Color(0xFFB4BDCB)
    val TextMuted = Color(0xFF8793A5)

    val PlayButton = Color(0xFFF0F3FA)
    val OnPlayButton = Color(0xFF080C13)

    val Success = Color(0xFF43D19E)
    val Warning = Color(0xFFF4BD60)
    val Error = Color(0xFFFF6B78)

    val BrandGradient: Brush = Brush.linearGradient(
        colors = listOf(PrimaryLight, Primary, PrimaryDeep)
    )

    val BackdropScrim: Brush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Background.copy(alpha = 0.20f),
            0.38f to Background.copy(alpha = 0.42f),
            0.76f to Background.copy(alpha = 0.90f),
            1.00f to Background
        )
    )

    /**
     * Verlauf für das höhere Detail-Banner: dezenter oberer Schutz für Statusleiste & Zurück-Button,
     * klarer Artwork-Bereich in der Mitte (~18 %–50 %) und weicher Übergang in den Hintergrund (#070B12)
     * hinter ClearLogo und Metadaten.
     */
    val DetailsBackdropScrim: Brush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Background.copy(alpha = 0.42f),
            0.18f to Color.Transparent,
            0.50f to Color.Transparent,
            0.70f to Background.copy(alpha = 0.68f),
            0.88f to Background.copy(alpha = 0.94f),
            1.00f to Background
        )
    )

    val HeroScrim: Brush = Brush.verticalGradient(
        colorStops = arrayOf(
            0.00f to Background.copy(alpha = 0.35f),
            0.30f to Color.Transparent,
            0.62f to Background.copy(alpha = 0.72f),
            0.88f to Background.copy(alpha = 0.96f),
            1.00f to Background
        )
    )
}
