package de.kairos.mobile.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.EmptyStateView
import de.kairos.mobile.ui.components.KairosFilterChip
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.LandscapeCard
import de.kairos.mobile.ui.components.PosterCard
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.MediaKind
import de.kairos.shared.player.PlayerFormatters
import de.kairos.tv.LibraryItem

/**
 * Bibliothek gemäß DESIGN.md Abschnitt 7.5:
 * Header, Tabs „Meine Liste“ und „Verlauf“, 2- oder 3-spaltiges Postergrid, Verlauf mit Fortsetzen & Entfernen.
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    watchlistGridState: LazyGridState,
    historyListState: LazyListState,
    onOpenDetails: (MediaKind, Int) -> Unit,
    onOpenDiscover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    fun openItem(item: LibraryItem) {
        val tmdbId = item.canonical?.showTmdb ?: item.canonical?.tmdb
        if (tmdbId != null) {
            val kind = if (item.mediaType == "series" || item.mediaType == "episode") {
                MediaKind.SERIES
            } else {
                MediaKind.MOVIE
            }
            onOpenDetails(kind, tmdbId)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = KairosSpacing.ScreenHorizontal,
                    end = KairosSpacing.Xs,
                    top = KairosSpacing.Md,
                    bottom = KairosSpacing.Sm
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.library_title),
                style = KairosTextStyles.ScreenTitle,
                color = KairosColors.TextPrimary
            )
            if (state.activeTab == LibraryTab.WATCHLIST) {
                KairosIconButton(
                    icon = if (state.compactGrid) Icons.Outlined.GridView else Icons.Outlined.ViewModule,
                    contentDescription = stringResource(R.string.library_grid_toggle),
                    onClick = viewModel::toggleCompactGrid
                )
            }
        }

        // Tabs: Meine Liste & Verlauf
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Xs),
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
        ) {
            KairosFilterChip(
                label = stringResource(R.string.library_tab_watchlist),
                selected = state.activeTab == LibraryTab.WATCHLIST,
                onClick = { viewModel.selectTab(LibraryTab.WATCHLIST) }
            )
            KairosFilterChip(
                label = stringResource(R.string.library_tab_history),
                selected = state.activeTab == LibraryTab.HISTORY,
                onClick = { viewModel.selectTab(LibraryTab.HISTORY) }
            )
        }

        when (state.activeTab) {
            LibraryTab.WATCHLIST -> {
                if (state.watchlist.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.library_watchlist_empty_title),
                        subtitle = stringResource(R.string.library_watchlist_empty_hint),
                        icon = Icons.Outlined.BookmarkBorder,
                        actionLabel = stringResource(R.string.library_watchlist_empty_action),
                        onAction = onOpenDiscover
                    )
                } else {
                    LazyVerticalGrid(
                        state = watchlistGridState,
                        columns = GridCells.Fixed(if (state.compactGrid) 3 else 2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = KairosSpacing.ScreenHorizontal,
                            end = KairosSpacing.ScreenHorizontal,
                            top = KairosSpacing.Sm,
                            bottom = KairosSpacing.Xl
                        ),
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.CardGap),
                        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
                    ) {
                        items(state.watchlist, key = { "wl_${it.provider}_${it.id}" }) { item ->
                            PosterCard(
                                title = item.title,
                                posterUrl = item.artwork,
                                subtitle = item.year.takeIf(String::isNotBlank),
                                onClick = { openItem(item) }
                            )
                        }
                    }
                }
            }

            LibraryTab.HISTORY -> {
                if (state.history.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.library_history_empty_title),
                        subtitle = stringResource(R.string.library_history_empty_hint),
                        icon = Icons.Outlined.History,
                        actionLabel = stringResource(R.string.library_watchlist_empty_action),
                        onAction = onOpenDiscover
                    )
                } else {
                    LazyColumn(
                        state = historyListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = KairosSpacing.ScreenHorizontal,
                            end = KairosSpacing.ScreenHorizontal,
                            top = KairosSpacing.Sm,
                            bottom = KairosSpacing.Xl
                        ),
                        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
                    ) {
                        items(state.history, key = { "hist_${it.item.provider}_${it.item.id}" }) { row ->
                            val title = row.item.seriesTitle?.takeIf(String::isNotBlank) ?: row.item.title
                            val epCode = PlayerFormatters.episodeCode(row.item.season, row.item.episode)
                            val statusText = if (row.seen) {
                                stringResource(R.string.details_episode_seen)
                            } else {
                                PlayerFormatters.remainingMinutes(row.positionMs, row.durationMs)
                                    ?.let { stringResource(R.string.details_remaining_format, it) }
                            }
                            val subtitle = listOfNotNull(epCode, statusText).joinToString(" · ")
                            LandscapeCard(
                                title = title,
                                subtitle = subtitle.ifBlank { row.item.year.takeIf(String::isNotBlank) },
                                imageUrl = row.item.artwork,
                                progress = if (row.seen) 1f else (row.progressPercent / 100.0).toFloat(),
                                showPlayOverlay = true,
                                onRemove = { viewModel.removeFromHistory(row.item) },
                                onClick = { openItem(row.item) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}
