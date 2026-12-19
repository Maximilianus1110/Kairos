package de.kairos.mobile.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.components.LandscapeCard
import de.kairos.mobile.ui.components.OfflineBanner
import de.kairos.mobile.ui.components.PosterCard
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.shared.catalog.ContinueWatchingEntry
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.MediaKind
import de.kairos.shared.player.PlayerFormatters

/**
 * Startseite gemäß DESIGN.md Abschnitt 7.1:
 * Header mit Kairos-Logo, Kategorie-Editor & Suche, Filterchips, 4:5 Hero-Karussell,
 * Weiterschauen (16:9) & individuell anpassbare Posterreihen.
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
    var showCategoriesSheet by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            if (!isOnline) {
                OfflineBanner()
            }

            // Header mit Kairos-Logo, Kategorien-Button und Suche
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KairosIconButton(
                        icon = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.home_edit_categories),
                        onClick = { showCategoriesSheet = true }
                    )
                    KairosIconButton(
                        icon = Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.action_search),
                        onClick = onOpenSearch
                    )
                }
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
                                        hasResume = (state.progressByKey[item.stableKey] ?: 0f) > 0.01f,
                                        logoUrl = state.heroLogos[item.stableKey]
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

                        if (state.activeFilter == HomeFilter.FOR_YOU) {
                            // Reihenfolge aus den Nutzereinstellungen exakt abbilden (inkl. Position von „Weiterschauen“)
                            val railsBySection = state.rails.associateBy { it.sectionId }
                            state.sectionOrder.filter { it !in state.hiddenSections }.forEach { sectionId ->
                                if (sectionId == HomeSectionId.CONTINUE_WATCHING) {
                                    if (state.continueWatching.isNotEmpty()) {
                                        item(key = "continue_watching") {
                                            ContinueWatchingRail(
                                                entries = state.continueWatching,
                                                onClickEntry = { entry ->
                                                    val tmdbId = entry.tmdbId ?: entry.progress.item.canonical?.showTmdb ?: entry.progress.item.canonical?.tmdb
                                                    if (tmdbId != null) {
                                                        onOpenDetails(entry.kind, tmdbId)
                                                    }
                                                }
                                            )
                                        }
                                    }
                                } else {
                                    val rail = railsBySection[sectionId]
                                    if (rail != null && rail.items.isNotEmpty()) {
                                        item(key = "rail_${rail.id}") {
                                            HomePosterRail(
                                                rail = rail,
                                                progressByKey = state.progressByKey,
                                                onOpenDetails = onOpenDetails,
                                                onOpenDiscoverFilter = onOpenDiscoverFilter,
                                                onLoadMore = { viewModel.loadMoreForRail(rail.id) }
                                            )
                                        }
                                    }
                                }
                            }

                            item(key = "edit_categories_cta") {
                                KairosSecondaryButton(
                                    text = stringResource(R.string.home_edit_categories),
                                    icon = Icons.Outlined.Tune,
                                    onClick = { showCategoriesSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = KairosSpacing.ScreenHorizontal)
                                )
                            }
                        } else {
                            val filteredContinue = state.filteredContinueWatching()
                            if (filteredContinue.isNotEmpty()) {
                                item(key = "continue_watching_${state.activeFilter.name}") {
                                    ContinueWatchingRail(
                                        entries = filteredContinue,
                                        onClickEntry = { entry ->
                                            val tmdbId = entry.tmdbId ?: entry.progress.item.canonical?.showTmdb ?: entry.progress.item.canonical?.tmdb
                                            if (tmdbId != null) {
                                                onOpenDetails(entry.kind, tmdbId)
                                            }
                                        }
                                    )
                                }
                            }
                            items(state.rails, key = { it.id }) { rail ->
                                HomePosterRail(
                                    rail = rail,
                                    progressByKey = state.progressByKey,
                                    onOpenDetails = onOpenDetails,
                                    onOpenDiscoverFilter = onOpenDiscoverFilter,
                                    onLoadMore = { viewModel.loadMoreForRail(rail.id) }
                                )
                            }
                        }

                        item(key = "bottom_spacer") {
                            Spacer(Modifier.height(KairosSpacing.Xs))
                        }
                    }
                }
            }
        }

        if (showCategoriesSheet) {
            HomeCategoriesSheet(
                order = state.sectionOrder,
                hidden = state.hiddenSections,
                onToggleVisible = viewModel::setSectionVisible,
                onMove = viewModel::moveSection,
                onReset = viewModel::resetSections,
                onDismiss = { showCategoriesSheet = false }
            )
        }
    }
}

@Composable
private fun HomePosterRail(
    rail: HomeRail,
    progressByKey: Map<String, Float>,
    onOpenDetails: (MediaKind, Int) -> Unit,
    onOpenDiscoverFilter: (MediaKind?, Int?) -> Unit,
    onLoadMore: () -> Unit
) {
    ContentRail(
        title = stringResource(rail.titleRes),
        onMoreClick = { onOpenDiscoverFilter(rail.filterKind, rail.genreId) },
        isLoadingMore = rail.isLoadingMore,
        onLoadMore = if (rail.hasMore) onLoadMore else null
    ) {
        items(rail.items, key = { "${rail.id}_${it.stableKey}" }) { item ->
            PosterCard(
                title = item.title,
                posterUrl = item.posterUrl,
                subtitle = item.year.takeIf(String::isNotBlank),
                progress = progressByKey[item.stableKey],
                onClick = { onOpenDetails(item.kind, item.id) },
                modifier = Modifier.width(124.dp)
            )
        }
    }
}

@Composable
internal fun ContinueWatchingRail(
    entries: List<ContinueWatchingEntry>,
    onClickEntry: (ContinueWatchingEntry) -> Unit
) {
    ContentRail(title = stringResource(R.string.home_section_continue)) {
        items(entries, key = { "cw_${it.progress.item.provider}_${it.progress.item.id}" }) { entry ->
            val rec = entry.progress
            val title = rec.item.seriesTitle?.takeIf(String::isNotBlank) ?: rec.item.title
            val epCode = PlayerFormatters.episodeCode(rec.item.season, rec.item.episode)
            val statusText = if (entry.isNextEpisode) {
                "Nächste Folge"
            } else {
                PlayerFormatters.remainingMinutes(rec.positionMs, rec.durationMs)
                    ?.let { stringResource(R.string.details_remaining_format, it) }
            }
            val subtitle = listOfNotNull(epCode, statusText).joinToString(" · ")
            LandscapeCard(
                title = title,
                subtitle = subtitle.ifBlank { rec.item.title.takeIf { it != title } },
                imageUrl = rec.item.artwork,
                progress = if (entry.isNextEpisode) null else (rec.progressPercent / 100.0).toFloat().takeIf { it > 0.005f },
                onClick = { onClickEntry(entry) },
                modifier = Modifier.width(228.dp)
            )
        }
    }
}
