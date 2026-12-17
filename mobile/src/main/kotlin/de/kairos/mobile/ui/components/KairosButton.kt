package de.kairos.mobile.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * Primäre Wiedergabe- und Hauptaktion (weiß #F0F3FA, dunkler Text #080C13, 50 dp Höhe).
 */
@Composable
fun KairosPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 50.dp),
        enabled = enabled && !loading,
        shape = KairosShapes.Button,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = KairosColors.PlayButton,
            contentColor = KairosColors.OnPlayButton,
            disabledContainerColor = KairosColors.PlayButton.copy(alpha = 0.42f),
            disabledContentColor = KairosColors.OnPlayButton.copy(alpha = 0.65f)
        )
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = KairosColors.OnPlayButton
            )
            Spacer(Modifier.width(KairosSpacing.Xs))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(KairosSpacing.Xs))
        }
        Text(
            text = text,
            style = KairosTextStyles.Button,
            color = KairosColors.OnPlayButton,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Sekundäre Aktion (dunkle SurfaceElevated #1A2330, dezente Kontur #293544, helle Schrift).
 */
@Composable
fun KairosSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    enabled: Boolean = true
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) KairosColors.Primary.copy(alpha = 0.18f) else KairosColors.SurfaceElevated,
        animationSpec = tween(durationMillis = 130),
        label = "secondaryContainer"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) KairosColors.Primary else KairosColors.Border,
        animationSpec = tween(durationMillis = 130),
        label = "secondaryBorder"
    )
    val contentColor = if (selected) KairosColors.PrimaryLight else KairosColors.TextPrimary

    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = KairosShapes.Button,
        border = BorderStroke(1.dp, if (enabled) borderColor else KairosColors.Border.copy(alpha = 0.4f)),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = KairosColors.Surface.copy(alpha = 0.5f),
            disabledContentColor = KairosColors.TextMuted
        )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(19.dp)
            )
            Spacer(Modifier.width(KairosSpacing.Xs))
        }
        Text(
            text = text,
            style = KairosTextStyles.Button,
            color = if (enabled) contentColor else KairosColors.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Icon-Button mit garantierter 48×48 dp Touch-Fläche und 22–24 dp Outline-Icon.
 */
@Composable
fun KairosIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = KairosColors.TextPrimary,
    containerColor: Color = Color.Transparent,
    borderColor: Color = Color.Transparent,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val effectiveContainer = when {
        !enabled -> containerColor.copy(alpha = 0.4f)
        pressed && containerColor == Color.Transparent -> KairosColors.SurfaceElevated.copy(alpha = 0.7f)
        pressed -> containerColor.copy(alpha = (containerColor.alpha + 0.16f).coerceAtMost(1f))
        else -> containerColor
    }

    Box(
        modifier = modifier
            .size(KairosSpacing.TouchTargetMin)
            .clip(CircleShape)
            .background(effectiveContainer)
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.dp, borderColor, CircleShape)
                } else {
                    Modifier
                }
            )
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else KairosColors.TextMuted,
            modifier = Modifier.size(23.dp)
        )
    }
}
