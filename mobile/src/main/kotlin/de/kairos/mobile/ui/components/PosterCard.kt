package de.kairos.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * 2:3-Posterkarte ohne dicken Rahmen, sanftes Fade-in beim Laden und optionaler Fortschritts-/Gesehen-Anzeige.
 */
@Composable
fun PosterCard(
    title: String,
    posterUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    progress: Float? = null,
    seen: Boolean = false,
    showTitle: Boolean = true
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
                .aspectRatio(2f / 3f)
                .clip(KairosShapes.Poster)
                .background(KairosColors.Surface)
        ) {
            if (!posterUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(posterUrl)
                        .crossfade(250)
                        .build(),
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(Modifier.fillMaxSize().background(KairosColors.Surface))
                    },
                    error = {
                        PosterPlaceholder(title = title)
                    }
                )
            } else {
                PosterPlaceholder(title = title)
            }

            if (seen) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(KairosSpacing.Xs)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(KairosColors.Background.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = KairosColors.Success,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            if (progress != null && progress > 0f && !seen) {
                KairosProgressBar(
                    progress = progress,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }
        }

        if (showTitle) {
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
                    color = KairosColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PosterPlaceholder(title: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(KairosColors.SurfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs),
            modifier = Modifier.padding(KairosSpacing.Sm)
        ) {
            Icon(
                imageVector = Icons.Outlined.Movie,
                contentDescription = null,
                tint = KairosColors.TextMuted,
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = title,
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 3-dp-Fortschrittsbalken in Kairos Primary (#329BFF) auf dunkler Spur.
 */
@Composable
fun KairosProgressBar(
    progress: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(3.5.dp)
            .background(KairosColors.Background.copy(alpha = 0.78f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .background(KairosColors.Primary)
        )
    }
}
