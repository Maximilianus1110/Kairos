package de.kairos.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import de.kairos.mobile.R

/**
 * Typografie-System für Kairos gemäß DESIGN.md Abschnitt 3.
 * Nutzt die lizenzfreie Figtree-Schriftfamilie (OFL) mit Roboto-Fallback.
 */
val KairosFontFamily = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_regular, FontWeight.Medium),
    Font(R.font.figtree_bold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold)
)

object KairosTextStyles {
    val Hero = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        color = KairosColors.TextPrimary
    )
    val ScreenTitle = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        color = KairosColors.TextPrimary
    )
    val SectionTitle = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = KairosColors.TextPrimary
    )
    val CardTitle = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = KairosColors.TextPrimary
    )
    val Body = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = KairosColors.TextSecondary
    )
    val Metadata = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = KairosColors.TextSecondary
    )
    val Navigation = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        color = KairosColors.TextMuted
    )
    val Button = TextStyle(
        fontFamily = KairosFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = KairosColors.TextPrimary
    )
}

val KairosTypography = Typography(
    displaySmall = KairosTextStyles.Hero,
    headlineMedium = KairosTextStyles.ScreenTitle,
    titleLarge = KairosTextStyles.SectionTitle,
    titleMedium = KairosTextStyles.CardTitle,
    bodyMedium = KairosTextStyles.Body,
    bodySmall = KairosTextStyles.Metadata,
    labelLarge = KairosTextStyles.Button,
    labelSmall = KairosTextStyles.Navigation
)
