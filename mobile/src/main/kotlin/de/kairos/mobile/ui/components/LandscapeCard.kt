package de.kairos.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import de.kairos.mobile.R
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * 16:9-Landscape-Karte für Weiterschauen, Nächste Episoden und Verlauf.
 */
@Composable
fun LandscapeCard(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    progress: Float? = null,
    showPlayOverlay: Boolean = true,
    onRemove: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .clip(KairosShapes.Poster)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(KairosShapes.Poster)
                .background(KairosColors.Surface)
        ) {
            if (!imageUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(imageUrl)
                        .crossfade(250)
                        .build(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = { Box(Modifier.fillMaxSize().background(KairosColors.Surface)) },
                    error = { LandscapePlaceholder() }
                )
            } else {
                LandscapePlaceholder()
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                KairosColors.Background.copy(alpha = 0.55f)
                            )
                        )
                    )
            )

            if (showPlayOverlay) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(KairosColors.Background.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = KairosColors.PlayButton,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            if (onRemove != null) {
                KairosIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.library_history_remove),
                    onClick = onRemove,
                    containerColor = KairosColors.Background.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(KairosSpacing.Xxs)
                )
            }

            if (progress != null && progress > 0f) {
                KairosProgressBar(
                    progress = progress,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }
        }

        Text(
            text = title,
            style = KairosTextStyles.CardTitle,
            color = KairosColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LandscapePlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KairosColors.SurfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Movie,
            contentDescription = null,
            tint = KairosColors.TextMuted,
            modifier = Modifier.size(28.dp)
        )
    }
}
