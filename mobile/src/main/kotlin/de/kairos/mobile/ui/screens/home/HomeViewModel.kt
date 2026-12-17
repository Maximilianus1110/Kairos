package de.kairos.mobile.ui.screens.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.R
import de.kairos.shared.catalog.TmdbUnauthorizedException
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbGenres
import de.kairos.shared.model.TmdbItem
import de.kairos.tv.LibraryProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    val genreId: Int? = null,
    val sectionId: HomeSectionId? = null
)

data class HomeUiState(
    val activeFilter: HomeFilter = HomeFilter.FOR_YOU,
    val heroItems: List<TmdbItem> = emptyList(),
    val rails: List<HomeRail> = emptyList(),
    val sectionOrder: List<HomeSectionId> = HomeSectionId.DefaultOrder,
    val hiddenSections: Set<HomeSectionId> = HomeSectionId.DefaultHidden,
    val continueWatching: List<LibraryProgress> = emptyList(),
    val watchlistKeys: Set<String> = emptySet(),
    val progressByKey: Map<String, Float> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val unauthorized: Boolean = false
)

/**
 * ViewModel für den Start-Tab: lädt TMDB-Reihen je Filterchip, respektiert die benutzerdefinierte
 * Kategorie-Reihenfolge & Sichtbarkeit und kombiniert sie mit Weiterschauen/Merkliste.
 */
class HomeViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val sectionRailCache = mutableMapOf<HomeSectionId, HomeRail>()

    init {
        observeLibrary()
        observeSectionPrefs()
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

    private fun observeSectionPrefs() {
        viewModelScope.launch {
            container.preferences.state
                .map { it.homeSectionOrder to it.hiddenHomeSections }
                .distinctUntilChanged()
                .collect { (order, hidden) ->
                    _uiState.update { it.copy(sectionOrder = order, hiddenSections = hidden) }
                    if (_uiState.value.activeFilter == HomeFilter.FOR_YOU && !_uiState.value.isLoading) {
                        syncForYouSections(order, hidden)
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
        sectionRailCache.clear()
        loadFilter(_uiState.value.activeFilter)
    }

    fun toggleWatchlist(item: TmdbItem) {
        container.sync.toggleWatchlist(item.toLibraryItem())
    }

    fun setSectionVisible(section: HomeSectionId, visible: Boolean) {
        container.preferences.setHomeSectionVisible(section, visible)
    }

    fun moveSection(section: HomeSectionId, delta: Int) {
        container.preferences.moveHomeSection(section, delta)
    }

    fun resetSections() {
        container.preferences.resetHomeSections()
    }

    fun formatHeroMetadata(item: TmdbItem): String = buildList {
        if (item.year.isNotBlank()) add(item.year)
        val genres = TmdbGenres.namesFor(item.genreIds).take(2)
        addAll(genres)
        if (item.voteAverage > 0.0) {
            add(String.format(java.util.Locale.GERMAN, "★ %.1f", item.voteAverage))
        }
    }.joinToString(" · ")

    private fun syncForYouSections(order: List<HomeSectionId>, hidden: Set<HomeSectionId>) {
        viewModelScope.launch {
            val visibleCatalogSections = order.filter { it != HomeSectionId.CONTINUE_WATCHING && it !in hidden }
            val missing = visibleCatalogSections.filter { it !in sectionRailCache }
            if (missing.isNotEmpty()) {
                supervisorScope {
                    missing.map { section ->
                        async {
                            runCatching { loadSectionRail(section) }.getOrNull()?.let { rail ->
                                sectionRailCache[section] = rail
                            }
                        }
                    }.awaitAll()
                }
            }
            val orderedRails = visibleCatalogSections
                .mapNotNull { sectionRailCache[it] }
                .filter { it.items.isNotEmpty() }
            if (_uiState.value.activeFilter == HomeFilter.FOR_YOU) {
                _uiState.update { it.copy(rails = orderedRails) }
            }
        }
    }

    private suspend fun loadSectionRail(section: HomeSectionId): HomeRail = when (section) {
        HomeSectionId.CONTINUE_WATCHING -> HomeRail("continue", section.labelRes(), emptyList(), sectionId = section)
        HomeSectionId.POPULAR_MOVIES -> HomeRail("popular", section.labelRes(), container.tmdb.popularMovies(), MediaKind.MOVIE, sectionId = section)
        HomeSectionId.NEW_MOVIES -> HomeRail("new", section.labelRes(), container.tmdb.nowPlayingMovies(), MediaKind.MOVIE, sectionId = section)
        HomeSectionId.POPULAR_SERIES -> HomeRail("series", section.labelRes(), container.tmdb.popularSeries(), MediaKind.SERIES, sectionId = section)
        HomeSectionId.TOP_RATED_MOVIES -> HomeRail("top_movies", section.labelRes(), container.tmdb.topRatedMovies(), MediaKind.MOVIE, sectionId = section)
        HomeSectionId.TOP_RATED_SERIES -> HomeRail("top_series", section.labelRes(), container.tmdb.topRatedSeries(), MediaKind.SERIES, sectionId = section)
        HomeSectionId.ANIME -> HomeRail("anime", section.labelRes(), container.tmdb.animeCatalog(), MediaKind.SERIES, genreId = 16, sectionId = section)
        HomeSectionId.DOCS -> HomeRail("docs", section.labelRes(), container.tmdb.documentariesCatalog(), genreId = 99, sectionId = section)
        HomeSectionId.ACTION -> HomeRail("action", section.labelRes(), container.tmdb.moviesByGenre(28), MediaKind.MOVIE, genreId = 28, sectionId = section)
        HomeSectionId.SCIFI -> HomeRail("scifi", section.labelRes(), container.tmdb.moviesByGenre(878), MediaKind.MOVIE, genreId = 878, sectionId = section)
        HomeSectionId.COMEDY -> HomeRail("comedy", section.labelRes(), container.tmdb.moviesByGenre(35), MediaKind.MOVIE, genreId = 35, sectionId = section)
        HomeSectionId.THRILLER -> HomeRail("thriller", section.labelRes(), container.tmdb.moviesByGenre(53), MediaKind.MOVIE, genreId = 53, sectionId = section)
        HomeSectionId.HORROR -> HomeRail("horror", section.labelRes(), container.tmdb.moviesByGenre(27), MediaKind.MOVIE, genreId = 27, sectionId = section)
        HomeSectionId.DRAMA -> HomeRail("drama", section.labelRes(), container.tmdb.moviesByGenre(18), MediaKind.MOVIE, genreId = 18, sectionId = section)
        HomeSectionId.FAMILY -> HomeRail("family", section.labelRes(), container.tmdb.moviesByGenre(10751), MediaKind.MOVIE, genreId = 10751, sectionId = section)
    }

    private fun loadFilter(filter: HomeFilter) {
        _uiState.update {
            it.copy(activeFilter = filter, isLoading = true, errorMessage = null, unauthorized = false)
        }
        viewModelScope.launch {
            try {
                val (hero, rails) = supervisorScope {
                    when (filter) {
                        HomeFilter.FOR_YOU -> {
                            val prefs = container.preferences.state.value
                            val visibleSections = prefs.homeSectionOrder.filter {
                                it != HomeSectionId.CONTINUE_WATCHING && it !in prefs.hiddenHomeSections
                            }
                            val trending = async { container.tmdb.trendingAll() }
                            val railJobs = visibleSections.map { section ->
                                async {
                                    section to (sectionRailCache[section] ?: runCatching { loadSectionRail(section) }.getOrNull())
                                }
                            }
                            val heroList = trending.await().filter { it.backdropUrl != null || it.posterUrl != null }.take(6)
                            val railList = railJobs.awaitAll().mapNotNull { (section, rail) ->
                                if (rail != null) {
                                    sectionRailCache[section] = rail
                                    rail.takeIf { it.items.isNotEmpty() }
                                } else {
                                    null
                                }
                            }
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
