package de.kairos.mobile.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.ContentRail
import de.kairos.mobile.ui.components.ErrorStateView
import de.kairos.mobile.ui.components.HeroCarousel
import de.kairos.mobile.ui.components.HeroSlide
import de.kairos.mobile.ui.components.HomeSkeleton
import de.kairos.mobile.ui.components.KairosFilterChip
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosLogo
import de.kairos.mobile.ui.components.LandscapeCard
import de.kairos.mobile.ui.components.OfflineBanner
import de.kairos.mobile.ui.components.PosterCard
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbItem
import de.kairos.shared.player.PlayerFormatters
import de.kairos.tv.LibraryProgress

/**
 * Startseite gemäß DESIGN.md Abschnitt 7.1:
 * Header mit Kairos-Logo & Suche, Filterchips, 4:5 Hero-Karussell, Weiterschauen (16:9) & Posterreihen.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    listState: LazyListState,
    isOnline: Boolean,
    onOpenSearch: () -> Unit,
    onOpenDetails: (MediaKind, Int) -> Unit,
    onOpenDiscoverFilter: (MediaKind?, Int?) -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
            .statusBarsPadding()
    ) {
        if (!isOnline) {
            OfflineBanner()
        }

        // Header mit Kairos-Logo und Suche
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = KairosSpacing.ScreenHorizontal,
                    end = KairosSpacing.Xs,
                    top = KairosSpacing.Xs,
                    bottom = KairosSpacing.Xs
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            KairosLogo(iconSize = 28.dp)
            KairosIconButton(
                icon = Icons.Outlined.Search,
                contentDescription = stringResource(R.string.action_search),
                onClick = onOpenSearch
            )
        }

        // Filterchips: Für dich, Filme, Serien, Anime, Dokus
        LazyRow(
            contentPadding = PaddingValues(
                horizontal = KairosSpacing.ScreenHorizontal,
                vertical = KairosSpacing.Xs
            ),
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
        ) {
            items(HomeFilter.entries, key = { it.name }) { filter ->
                KairosFilterChip(
                    label = stringResource(filter.labelRes),
                    selected = filter == state.activeFilter,
                    onClick = { viewModel.selectFilter(filter) }
                )
            }
        }

        when {
            state.isLoading -> {
                HomeSkeleton(modifier = Modifier.padding(top = KairosSpacing.Xs))
            }

            state.unauthorized -> {
                ErrorStateView(
                    message = state.errorMessage ?: stringResource(R.string.setup_error_invalid),
                    onRetry = onOpenSetup
                )
            }

            state.errorMessage != null && state.rails.isEmpty() -> {
                ErrorStateView(
                    message = state.errorMessage ?: stringResource(R.string.state_error_generic),
                    onRetry = viewModel::refresh
                )
            }

            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = KairosSpacing.Xs, bottom = KairosSpacing.Xl),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Lg)
                ) {
                    if (state.heroItems.isNotEmpty()) {
                        item(key = "hero_${state.activeFilter.name}") {
                            val slides = state.heroItems.map { item ->
                                HeroSlide(
                                    key = item.stableKey,
                                    title = item.title,
                                    artworkUrl = item.posterUrl ?: item.backdropUrl,
                                    metadataLine = viewModel.formatHeroMetadata(item),
                                    inWatchlist = item.stableKey in state.watchlistKeys,
                                    hasResume = (state.progressByKey[item.stableKey] ?: 0f) > 0.01f
                                )
                            }
                            HeroCarousel(
                                slides = slides,
                                onPlay = { slide ->
                                    state.heroItems.firstOrNull { it.stableKey == slide.key }?.let { item ->
                                        onOpenDetails(item.kind, item.id)
                                    }
                                },
                                onToggleWatchlist = { slide ->
                                    state.heroItems.firstOrNull { it.stableKey == slide.key }?.let { item ->
                                        viewModel.toggleWatchlist(item)
                                    }
                                },
                                onDetails = { slide ->
                                    state.heroItems.firstOrNull { it.stableKey == slide.key }?.let { item ->
                                        onOpenDetails(item.kind, item.id)
                                    }
                                }
                            )
                        }
                    }

                    if (state.activeFilter == HomeFilter.FOR_YOU && state.continueWatching.isNotEmpty()) {
                        item(key = "continue_watching") {
                            ContinueWatchingRail(
                                entries = state.continueWatching,
                                onClickEntry = { entry ->
                                    val tmdbId = entry.item.canonical?.showTmdb ?: entry.item.canonical?.tmdb
                                    if (tmdbId != null) {
                                        val kind = if (entry.item.mediaType == "episode" || entry.item.mediaType == "series") {
                                            MediaKind.SERIES
                                        } else {
                                            MediaKind.MOVIE
                                        }
                                        onOpenDetails(kind, tmdbId)
                                    }
                                }
                            )
                        }
                    }

                    items(state.rails, key = { it.id }) { rail ->
                        ContentRail(
                            title = stringResource(rail.titleRes),
                            onMoreClick = { onOpenDiscoverFilter(rail.filterKind, rail.genreId) }
                        ) {
                            items(rail.items, key = { "${rail.id}_${it.stableKey}" }) { item ->
                                PosterCard(
                                    title = item.title,
                                    posterUrl = item.posterUrl,
                                    subtitle = item.year.takeIf(String::isNotBlank),
                                    progress = state.progressByKey[item.stableKey],
                                    onClick = { onOpenDetails(item.kind, item.id) },
                                    modifier = Modifier.width(124.dp)
                                )
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(Modifier.height(KairosSpacing.Xs))
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingRail(
    entries: List<LibraryProgress>,
    onClickEntry: (LibraryProgress) -> Unit
) {
    ContentRail(title = stringResource(R.string.home_section_continue)) {
        items(entries, key = { "cw_${it.item.provider}_${it.item.id}" }) { entry ->
            val title = entry.item.seriesTitle?.takeIf(String::isNotBlank) ?: entry.item.title
            val epCode = PlayerFormatters.episodeCode(entry.item.season, entry.item.episode)
            val remaining = PlayerFormatters.remainingMinutes(entry.positionMs, entry.durationMs)
                ?.let { stringResource(R.string.details_remaining_format, it) }
            val subtitle = listOfNotNull(epCode, remaining).joinToString(" · ")
            LandscapeCard(
                title = title,
                subtitle = subtitle.ifBlank { entry.item.title.takeIf { it != title } },
                imageUrl = entry.item.artwork,
                progress = (entry.progressPercent / 100.0).toFloat(),
                onClick = { onClickEntry(entry) },
                modifier = Modifier.width(228.dp)
            )
        }
    }
}
