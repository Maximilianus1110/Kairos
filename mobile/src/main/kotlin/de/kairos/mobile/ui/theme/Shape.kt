package de.kairos.mobile.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Form-Tokens gemäß DESIGN.md Abschnitt 4 und 8.
 */
object KairosShapes {
    val Poster = RoundedCornerShape(8.dp)
    val Hero = RoundedCornerShape(14.dp)
    val Button = RoundedCornerShape(10.dp)
    val Card = RoundedCornerShape(12.dp)
    val Chip = CircleShape
    val BottomSheet = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
}

val KairosMaterialShapes = Shapes(
    small = KairosShapes.Poster,
    medium = KairosShapes.Button,
    large = KairosShapes.Hero,
    extraLarge = KairosShapes.BottomSheet
)
