package de.kairos.mobile.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.kairos.mobile.R
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * Neutraler dunkler Platzhalter in finaler Inhaltsgröße ohne Layoutsprung.
 */
@Composable
fun SkeletonBox(
    modifier: Modifier = Modifier,
    shape: Shape = KairosShapes.Poster
) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(KairosColors.SurfaceElevated.copy(alpha = alpha))
    )
}

@Composable
fun HomeSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Lg)
    ) {
        SkeletonBox(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.ScreenHorizontal)
                .aspectRatio(4f / 5f),
            shape = KairosShapes.Hero
        )
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)) {
                SkeletonBox(
                    modifier = Modifier
                        .padding(horizontal = KairosSpacing.ScreenHorizontal)
                        .width(160.dp)
                        .height(22.dp),
                    shape = KairosShapes.Poster
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = KairosSpacing.ScreenHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.CardGap),
                    userScrollEnabled = false
                ) {
                    items(4) {
                        SkeletonBox(
                            modifier = Modifier
                                .width(124.dp)
                                .aspectRatio(2f / 3f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(KairosColors.Warning.copy(alpha = 0.14f))
            .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
    ) {
        Icon(
            imageVector = Icons.Outlined.CloudOff,
            contentDescription = null,
            tint = KairosColors.Warning,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.state_offline),
            style = KairosTextStyles.Metadata,
            color = KairosColors.Warning
        )
    }
}

@Composable
fun ErrorStateView(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    StateMessageView(
        icon = Icons.Outlined.ErrorOutline,
        title = message,
        subtitle = null,
        actionLabel = stringResource(R.string.action_retry),
        actionIcon = Icons.Outlined.Refresh,
        onAction = onRetry,
        modifier = modifier
    )
}

@Composable
fun EmptyStateView(
    title: String,
    subtitle: String? = null,
    icon: ImageVector = Icons.Outlined.Inbox,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    StateMessageView(
        icon = icon,
        title = title,
        subtitle = subtitle,
        actionLabel = actionLabel,
        actionIcon = null,
        onAction = onAction,
        modifier = modifier
    )
}

@Composable
private fun StateMessageView(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    actionLabel: String?,
    actionIcon: ImageVector?,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = KairosSpacing.Xl, vertical = KairosSpacing.Xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = KairosColors.TextMuted,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(KairosSpacing.Md))
        Text(
            text = title,
            style = KairosTextStyles.SectionTitle,
            color = KairosColors.TextPrimary,
            textAlign = TextAlign.Center
        )
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(KairosSpacing.Xs))
            Text(
                text = subtitle,
                style = KairosTextStyles.Body,
                color = KairosColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(KairosSpacing.Lg))
            KairosSecondaryButton(
                text = actionLabel,
                icon = actionIcon,
                onClick = onAction
            )
        }
    }
}
