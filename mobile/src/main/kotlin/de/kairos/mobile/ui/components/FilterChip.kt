package de.kairos.mobile.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * Abgerundeter Filter-Chip gemäß DESIGN.md: dunkle Surface, ausgewählt blauer Rand + dezente blaue Füllung.
 */
@Composable
fun KairosFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background by animateColorAsState(
        targetValue = if (selected) KairosColors.Primary.copy(alpha = 0.16f) else KairosColors.Surface,
        animationSpec = tween(durationMillis = 130),
        label = "chipBackground"
    )
    val border by animateColorAsState(
        targetValue = if (selected) KairosColors.Primary else KairosColors.Border,
        animationSpec = tween(durationMillis = 130),
        label = "chipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) KairosColors.TextPrimary else KairosColors.TextSecondary,
        animationSpec = tween(durationMillis = 130),
        label = "chipText"
    )

    Box(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(KairosShapes.Chip)
            .background(background)
            .border(1.dp, border, KairosShapes.Chip)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = KairosTextStyles.Body.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = textColor,
            maxLines = 1
        )
    }
}
