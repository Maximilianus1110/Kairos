package de.kairos.mobile.ui.screens.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.R
import de.kairos.shared.catalog.TmdbUnauthorizedException
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbGenres
import de.kairos.shared.model.TmdbItem
import de.kairos.tv.LibraryProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

enum class HomeFilter(@StringRes val labelRes: Int) {
    FOR_YOU(R.string.home_chip_for_you),
    MOVIES(R.string.home_chip_movies),
    SERIES(R.string.home_chip_series),
    ANIME(R.string.home_chip_anime),
    DOCS(R.string.home_chip_docs)
}

data class HomeRail(
    val id: String,
    @StringRes val titleRes: Int,
    val items: List<TmdbItem>,
    val filterKind: MediaKind? = null,
    val genreId: Int? = null
)

data class HomeUiState(
    val activeFilter: HomeFilter = HomeFilter.FOR_YOU,
    val heroItems: List<TmdbItem> = emptyList(),
    val rails: List<HomeRail> = emptyList(),
    val continueWatching: List<LibraryProgress> = emptyList(),
    val watchlistKeys: Set<String> = emptySet(),
    val progressByKey: Map<String, Float> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val unauthorized: Boolean = false
)

/**
 * ViewModel für den Start-Tab: lädt TMDB-Reihen je Filterchip und kombiniert sie mit
 * lokalem/Trakt-Weiterschauen und Merklistenstatus.
 */
class HomeViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        observeLibrary()
        loadFilter(HomeFilter.FOR_YOU)
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            container.sync.library.collect { library ->
                val continueItems = library.progress
                    .filter { !it.seen && it.progressPercent > 0.5 }
                    .sortedByDescending { it.updatedAtMs }
                    .take(20)
                val watchlistKeys = library.watchlist.mapTo(HashSet()) { item ->
                    val tmdb = item.canonical?.tmdb
                    if (tmdb != null) {
                        val kind = if (item.mediaType == "series") MediaKind.SERIES else MediaKind.MOVIE
                        "${kind.routeValue}:$tmdb"
                    } else {
                        item.id
                    }
                }
                val progressMap = buildMap<String, Float> {
                    library.progress.forEach { entry ->
                        val tmdb = entry.item.canonical?.tmdb ?: return@forEach
                        val kind = if (entry.item.mediaType == "series") MediaKind.SERIES else MediaKind.MOVIE
                        put("${kind.routeValue}:$tmdb", (entry.progressPercent / 100.0).toFloat())
                    }
                }
                _uiState.update {
                    it.copy(
                        continueWatching = continueItems,
                        watchlistKeys = watchlistKeys,
                        progressByKey = progressMap
                    )
                }
            }
        }
    }

    fun selectFilter(filter: HomeFilter) {
        if (filter == _uiState.value.activeFilter && _uiState.value.rails.isNotEmpty()) return
        loadFilter(filter)
    }

    fun refresh() {
        container.tmdb.clearCache()
        loadFilter(_uiState.value.activeFilter)
    }

    fun toggleWatchlist(item: TmdbItem) {
        container.sync.toggleWatchlist(item.toLibraryItem())
    }

    fun formatHeroMetadata(item: TmdbItem): String = buildList {
        if (item.year.isNotBlank()) add(item.year)
        val genres = TmdbGenres.namesFor(item.genreIds).take(2)
        addAll(genres)
        if (item.voteAverage > 0.0) {
            add(String.format(java.util.Locale.GERMAN, "★ %.1f", item.voteAverage))
        }
    }.joinToString(" · ")

    private fun loadFilter(filter: HomeFilter) {
        _uiState.update {
            it.copy(activeFilter = filter, isLoading = true, errorMessage = null, unauthorized = false)
        }
        viewModelScope.launch {
            try {
                val (hero, rails) = supervisorScope {
                    when (filter) {
                        HomeFilter.FOR_YOU -> {
                            val trending = async { container.tmdb.trendingAll() }
                            val popularMovies = async { container.tmdb.popularMovies() }
                            val nowPlaying = async { container.tmdb.nowPlayingMovies() }
                            val popularSeries = async { container.tmdb.popularSeries() }
                            val anime = async { container.tmdb.animeCatalog() }
                            val docs = async { container.tmdb.documentariesCatalog() }
                            val action = async { container.tmdb.moviesByGenre(28) }
                            val scifi = async { container.tmdb.moviesByGenre(878) }

                            val heroList = trending.await().filter { it.backdropUrl != null || it.posterUrl != null }.take(6)
                            val railList = listOf(
                                HomeRail("popular", R.string.home_section_popular, popularMovies.await(), MediaKind.MOVIE),
                                HomeRail("new", R.string.home_section_new, nowPlaying.await(), MediaKind.MOVIE),
                                HomeRail("series", R.string.home_section_series_popular, popularSeries.await(), MediaKind.SERIES),
                                HomeRail("anime", R.string.home_section_anime, anime.await(), MediaKind.SERIES, genreId = 16),
                                HomeRail("docs", R.string.home_section_docs, docs.await(), genreId = 99),
                                HomeRail("action", R.string.home_section_action, action.await(), MediaKind.MOVIE, genreId = 28),
                                HomeRail("scifi", R.string.home_section_scifi, scifi.await(), MediaKind.MOVIE, genreId = 878)
                            ).filter { it.items.isNotEmpty() }
                            heroList to railList
                        }

                        HomeFilter.MOVIES -> {
                            val trending = async { container.tmdb.trendingMovies() }
                            val popular = async { container.tmdb.popularMovies() }
                            val nowPlaying = async { container.tmdb.nowPlayingMovies() }
                            val topRated = async { container.tmdb.topRatedMovies() }
                            val action = async { container.tmdb.moviesByGenre(28) }
                            val scifi = async { container.tmdb.moviesByGenre(878) }
                            trending.await().take(6) to listOf(
                                HomeRail("m_pop", R.string.home_section_popular, popular.await(), MediaKind.MOVIE),
                                HomeRail("m_new", R.string.home_section_new, nowPlaying.await(), MediaKind.MOVIE),
                                HomeRail("m_top", R.string.home_section_top_rated, topRated.await(), MediaKind.MOVIE),
                                HomeRail("m_act", R.string.home_section_action, action.await(), MediaKind.MOVIE, genreId = 28),
                                HomeRail("m_sci", R.string.home_section_scifi, scifi.await(), MediaKind.MOVIE, genreId = 878)
                            ).filter { it.items.isNotEmpty() }
                        }

                        HomeFilter.SERIES -> {
                            val trending = async { container.tmdb.trendingSeries() }
                            val popular = async { container.tmdb.popularSeries() }
                            val onAir = async { container.tmdb.onTheAirSeries() }
                            val topRated = async { container.tmdb.topRatedSeries() }
                            trending.await().take(6) to listOf(
                                HomeRail("s_pop", R.string.home_section_series_popular, popular.await(), MediaKind.SERIES),
                                HomeRail("s_new", R.string.home_section_new, onAir.await(), MediaKind.SERIES),
                                HomeRail("s_top", R.string.home_section_top_rated, topRated.await(), MediaKind.SERIES)
                            ).filter { it.items.isNotEmpty() }
                        }

                        HomeFilter.ANIME -> {
                            val page1 = async { container.tmdb.animeCatalog(1) }
                            val page2 = async { container.tmdb.animeCatalog(2) }
                            val all1 = page1.await()
                            all1.take(6) to listOf(
                                HomeRail("a_pop", R.string.home_section_anime, all1, MediaKind.SERIES, genreId = 16),
                                HomeRail("a_more", R.string.home_section_popular, page2.await(), MediaKind.SERIES, genreId = 16)
                            ).filter { it.items.isNotEmpty() }
                        }

                        HomeFilter.DOCS -> {
                            val page1 = async { container.tmdb.documentariesCatalog(1) }
                            val page2 = async { container.tmdb.documentariesCatalog(2) }
                            val all1 = page1.await()
                            all1.take(6) to listOf(
                                HomeRail("d_pop", R.string.home_section_docs, all1, genreId = 99),
                                HomeRail("d_more", R.string.home_section_popular, page2.await(), genreId = 99)
                            ).filter { it.items.isNotEmpty() }
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        heroItems = hero,
                        rails = rails,
                        isLoading = false,
                        errorMessage = null,
                        unauthorized = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: TmdbUnauthorizedException) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        unauthorized = true,
                        errorMessage = "TMDB-Token ungültig oder abgelaufen."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Katalog konnte nicht geladen werden."
                    )
                }
            }
        }
    }
}
