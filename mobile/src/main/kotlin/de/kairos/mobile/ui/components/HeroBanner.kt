package de.kairos.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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

data class HeroSlide(
    val key: String,
    val title: String,
    val artworkUrl: String?,
    val metadataLine: String,
    val inWatchlist: Boolean,
    val hasResume: Boolean = false,
    val logoUrl: String? = null
)

/**
 * 4:5 Hero-Karussell ohne erzwungenes Auto-Scrolling, mit Crossfade-Artwork,
 * dezenter Punkte-Anzeige, weißem Abspielen-Button, Merkliste und Info.
 */
@Composable
fun HeroCarousel(
    slides: List<HeroSlide>,
    onPlay: (HeroSlide) -> Unit,
    onToggleWatchlist: (HeroSlide) -> Unit,
    onDetails: (HeroSlide) -> Unit,
    modifier: Modifier = Modifier
) {
    if (slides.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { slides.size })

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.ScreenHorizontal),
            pageSpacing = KairosSpacing.Sm
        ) { page ->
            val slide = slides[page]
            HeroCard(
                slide = slide,
                onPlay = { onPlay(slide) },
                onToggleWatchlist = { onToggleWatchlist(slide) },
                onDetails = { onDetails(slide) }
            )
        }

        if (slides.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(slides.size) { index ->
                    val active = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(5.dp)
                            .width(if (active) 18.dp else 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) KairosColors.Primary
                                else KairosColors.Border
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCard(
    slide: HeroSlide,
    onPlay: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onDetails: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .clip(KairosShapes.Hero)
            .background(KairosColors.Surface)
            .border(1.dp, KairosColors.Border.copy(alpha = 0.5f), KairosShapes.Hero)
            .clickable(onClick = onDetails)
    ) {
        if (!slide.artworkUrl.isNullOrBlank()) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(slide.artworkUrl)
                    .crossfade(300)
                    .build(),
                contentDescription = slide.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                loading = { Box(Modifier.fillMaxSize().background(KairosColors.Surface)) },
                error = { Box(Modifier.fillMaxSize().background(KairosColors.SurfaceElevated)) }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(KairosColors.HeroScrim)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(KairosSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            MobileTitleOrLogo(
                title = slide.title,
                logoUrl = slide.logoUrl,
                modifier = Modifier.fillMaxWidth(),
                maxLogoWidth = 260.dp,
                maxLogoHeight = 68.dp,
                textStyle = KairosTextStyles.Hero,
                maxLines = 2
            )

            if (slide.metadataLine.isNotBlank()) {
                Text(
                    text = slide.metadataLine,
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                KairosPrimaryButton(
                    text = stringResource(
                        if (slide.hasResume) R.string.home_hero_resume else R.string.home_hero_play
                    ),
                    icon = Icons.Filled.PlayArrow,
                    onClick = onPlay,
                    modifier = Modifier.weight(1f)
                )

                KairosIconButton(
                    icon = if (slide.inWatchlist) Icons.Outlined.Check else Icons.Outlined.Add,
                    contentDescription = stringResource(
                        if (slide.inWatchlist) R.string.home_hero_watchlist_saved else R.string.home_hero_watchlist
                    ),
                    onClick = onToggleWatchlist,
                    tint = if (slide.inWatchlist) KairosColors.PrimaryLight else KairosColors.TextPrimary,
                    containerColor = KairosColors.SurfaceElevated.copy(alpha = 0.88f),
                    borderColor = if (slide.inWatchlist) KairosColors.Primary else KairosColors.Border
                )

                KairosIconButton(
                    icon = Icons.Outlined.Info,
                    contentDescription = stringResource(R.string.home_hero_info),
                    onClick = onDetails,
                    containerColor = KairosColors.SurfaceElevated.copy(alpha = 0.88f),
                    borderColor = KairosColors.Border
                )
            }
        }
    }
}
