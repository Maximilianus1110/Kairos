package de.kairos.mobile.ui.screens.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.EmptyStateView
import de.kairos.mobile.ui.components.ErrorStateView
import de.kairos.mobile.ui.components.KairosFilterChip
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.OfflineBanner
import de.kairos.mobile.ui.components.PosterCard
import de.kairos.mobile.ui.components.SkeletonBox
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.DiscoverSort
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbGenres

private val DiscoverYears = listOf(2026, 2025, 2024, 2023, 2022, 2021, 2020, 2019, 2018, 2015, 2010)

/**
 * Entdecken & Suche gemäß DESIGN.md Abschnitt 7.4:
 * Suchfeld mit Löschen-Icon, letzte Suchanfragen, Typ/Genre/Jahr/Sortier-Filter & responsives 2–3-Spalten-Grid.
 */
@Composable
fun DiscoverScreen(
    viewModel: DiscoverViewModel,
    gridState: LazyGridState,
    isOnline: Boolean,
    onOpenDetails: (MediaKind, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    var genreMenuExpanded by remember { mutableStateOf(false) }
    var yearMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
            .statusBarsPadding()
            .imePadding()
    ) {
        if (!isOnline) {
            OfflineBanner()
        }

        Text(
            text = stringResource(R.string.discover_title),
            style = KairosTextStyles.ScreenTitle,
            color = KairosColors.TextPrimary,
            modifier = Modifier.padding(
                start = KairosSpacing.ScreenHorizontal,
                end = KairosSpacing.ScreenHorizontal,
                top = KairosSpacing.Md,
                bottom = KairosSpacing.Sm
            )
        )

        // Suchfeld
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.ScreenHorizontal),
            singleLine = true,
            placeholder = {
                Text(
                    text = stringResource(R.string.discover_search_hint),
                    style = KairosTextStyles.Body,
                    color = KairosColors.TextMuted
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = KairosColors.TextMuted
                )
            },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    KairosIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_clear),
                        onClick = viewModel::clearQuery
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    focusManager.clearFocus()
                    viewModel.submitSearch()
                }
            ),
            shape = KairosShapes.Button,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = KairosColors.Primary,
                unfocusedBorderColor = KairosColors.Border,
                focusedContainerColor = KairosColors.Surface,
                unfocusedContainerColor = KairosColors.Surface,
                focusedTextColor = KairosColors.TextPrimary,
                unfocusedTextColor = KairosColors.TextPrimary,
                cursorColor = KairosColors.Primary
            )
        )

        // Letzte Suchanfragen (wenn Suchfeld leer)
        if (state.query.isBlank() && state.recentSearches.isNotEmpty()) {
            Spacer(Modifier.height(KairosSpacing.Sm))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = KairosSpacing.ScreenHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.discover_recent_searches),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextMuted
                )
                Text(
                    text = stringResource(R.string.discover_clear_recent),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.Primary,
                    modifier = Modifier.clickable(onClick = viewModel::clearRecentSearches)
                )
            }
            LazyRow(
                contentPadding = PaddingValues(
                    horizontal = KairosSpacing.ScreenHorizontal,
                    vertical = KairosSpacing.Xs
                ),
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
            ) {
                items(state.recentSearches, key = { "recent_$it" }) { term ->
                    Row(
                        modifier = Modifier
                            .clip(KairosShapes.Chip)
                            .background(KairosColors.Surface)
                            .border(1.dp, KairosColors.Border, KairosShapes.Chip)
                            .clickable { viewModel.submitSearch(term) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = KairosColors.TextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = term,
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextPrimary
                        )
                    }
                }
            }
        }

        // Filterleiste: Typ, Genre, Jahr, Sortierung
        LazyRow(
            contentPadding = PaddingValues(
                horizontal = KairosSpacing.ScreenHorizontal,
                vertical = KairosSpacing.Sm
            ),
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
        ) {
            item(key = "type_all") {
                KairosFilterChip(
                    label = stringResource(R.string.discover_filter_all),
                    selected = state.filter.kind == null,
                    onClick = { viewModel.setKind(null) }
                )
            }
            item(key = "type_movie") {
                KairosFilterChip(
                    label = stringResource(R.string.discover_filter_movies),
                    selected = state.filter.kind == MediaKind.MOVIE,
                    onClick = { viewModel.setKind(MediaKind.MOVIE) }
                )
            }
            item(key = "type_series") {
                KairosFilterChip(
                    label = stringResource(R.string.discover_filter_series),
                    selected = state.filter.kind == MediaKind.SERIES,
                    onClick = { viewModel.setKind(MediaKind.SERIES) }
                )
            }
            item(key = "filter_genre") {
                Box {
                    val activeGenreName = state.filter.genreId?.let { id ->
                        TmdbGenres.All.firstOrNull { it.id == id }?.name
                    } ?: stringResource(R.string.discover_filter_genre_all)
                    KairosFilterChip(
                        label = activeGenreName,
                        selected = state.filter.genreId != null,
                        onClick = { genreMenuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = genreMenuExpanded,
                        onDismissRequest = { genreMenuExpanded = false },
                        containerColor = KairosColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.discover_filter_genre_all), color = KairosColors.TextPrimary) },
                            onClick = {
                                genreMenuExpanded = false
                                viewModel.setGenre(null)
                            }
                        )
                        TmdbGenres.All.forEach { genre ->
                            DropdownMenuItem(
                                text = { Text(genre.name, color = KairosColors.TextPrimary) },
                                onClick = {
                                    genreMenuExpanded = false
                                    viewModel.setGenre(genre.id)
                                }
                            )
                        }
                    }
                }
            }
            item(key = "filter_year") {
                Box {
                    KairosFilterChip(
                        label = state.filter.year?.toString() ?: stringResource(R.string.discover_filter_year_all),
                        selected = state.filter.year != null,
                        onClick = { yearMenuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = yearMenuExpanded,
                        onDismissRequest = { yearMenuExpanded = false },
                        containerColor = KairosColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.discover_filter_year_all), color = KairosColors.TextPrimary) },
                            onClick = {
                                yearMenuExpanded = false
                                viewModel.setYear(null)
                            }
                        )
                        DiscoverYears.forEach { year ->
                            DropdownMenuItem(
                                text = { Text(year.toString(), color = KairosColors.TextPrimary) },
                                onClick = {
                                    yearMenuExpanded = false
                                    viewModel.setYear(year)
                                }
                            )
                        }
                    }
                }
            }
            item(key = "filter_sort") {
                Box {
                    val sortLabel = when (state.filter.sort) {
                        DiscoverSort.POPULARITY -> stringResource(R.string.discover_sort_popular)
                        DiscoverSort.RATING -> stringResource(R.string.discover_sort_rating)
                        DiscoverSort.NEWEST -> stringResource(R.string.discover_sort_newest)
                    }
                    KairosFilterChip(
                        label = sortLabel,
                        selected = state.filter.sort != DiscoverSort.POPULARITY,
                        onClick = { sortMenuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false },
                        containerColor = KairosColors.SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.discover_sort_popular), color = KairosColors.TextPrimary) },
                            onClick = { sortMenuExpanded = false; viewModel.setSort(DiscoverSort.POPULARITY) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.discover_sort_rating), color = KairosColors.TextPrimary) },
                            onClick = { sortMenuExpanded = false; viewModel.setSort(DiscoverSort.RATING) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.discover_sort_newest), color = KairosColors.TextPrimary) },
                            onClick = { sortMenuExpanded = false; viewModel.setSort(DiscoverSort.NEWEST) }
                        )
                    }
                }
            }
        }

        // Ergebnisse im responsiven 2–3-Spalten-Postergrid
        when {
            state.isLoading -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    contentPadding = PaddingValues(
                        horizontal = KairosSpacing.ScreenHorizontal,
                        vertical = KairosSpacing.Xs
                    ),
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.CardGap),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
                ) {
                    items(12) {
                        SkeletonBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                        )
                    }
                }
            }

            state.errorMessage != null -> {
                ErrorStateView(
                    message = state.errorMessage ?: stringResource(R.string.state_error_generic),
                    onRetry = viewModel::retry
                )
            }

            state.results.isEmpty() -> {
                EmptyStateView(
                    title = stringResource(R.string.discover_no_results),
                    subtitle = stringResource(R.string.discover_no_results_hint),
                    icon = Icons.Outlined.SearchOff
                )
            }

            else -> {
                androidx.compose.runtime.LaunchedEffect(gridState, state.query, state.filter) {
                    androidx.compose.runtime.snapshotFlow {
                        val info = gridState.layoutInfo
                        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                        lastVisible to info.totalItemsCount
                    }
                        .collect { (lastVisible, total) ->
                            if (total > 0 && lastVisible >= total - 6) {
                                viewModel.loadNextPage()
                            }
                        }
                }

                val filteredContinue = state.filteredContinueWatching()
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = KairosSpacing.ScreenHorizontal,
                        end = KairosSpacing.ScreenHorizontal,
                        top = KairosSpacing.Xs,
                        bottom = KairosSpacing.Xl
                    ),
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.CardGap),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
                ) {
                    if (filteredContinue.isNotEmpty()) {
                        item(
                            key = "discover_continue_watching",
                            span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                        ) {
                            de.kairos.mobile.ui.screens.home.ContinueWatchingRail(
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
                    items(state.results, key = { it.stableKey }) { item ->
                        PosterCard(
                            title = item.title,
                            posterUrl = item.posterUrl,
                            subtitle = item.year.takeIf(String::isNotBlank),
                            onClick = { onOpenDetails(item.kind, item.id) }
                        )
                    }
                    if (state.isLoadingMore) {
                        item(
                            key = "discover_loading_more",
                            span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = KairosSpacing.Md),
                                contentAlignment = Alignment.Center
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    color = KairosColors.Primary,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
