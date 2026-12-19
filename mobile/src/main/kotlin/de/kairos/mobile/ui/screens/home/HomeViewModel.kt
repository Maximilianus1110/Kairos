package de.kairos.mobile.ui.screens.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.R
import de.kairos.shared.catalog.ContinueWatchingEntry
import de.kairos.shared.catalog.ContinueWatchingPlanner
import de.kairos.shared.catalog.TmdbUnauthorizedException
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbGenres
import de.kairos.shared.model.TmdbItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val sectionId: HomeSectionId? = null,
    val page: Int = 1,
    val hasMore: Boolean = true,
    val isLoadingMore: Boolean = false
)

data class HomeUiState(
    val activeFilter: HomeFilter = HomeFilter.FOR_YOU,
    val heroItems: List<TmdbItem> = emptyList(),
    val heroLogos: Map<String, String?> = emptyMap(),
    val rails: List<HomeRail> = emptyList(),
    val sectionOrder: List<HomeSectionId> = HomeSectionId.DefaultOrder,
    val hiddenSections: Set<HomeSectionId> = HomeSectionId.DefaultHidden,
    val continueWatching: List<ContinueWatchingEntry> = emptyList(),
    val watchlistKeys: Set<String> = emptySet(),
    val progressByKey: Map<String, Float> = emptyMap(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val unauthorized: Boolean = false
) {
    fun filteredContinueWatching(): List<ContinueWatchingEntry> = when (activeFilter) {
        HomeFilter.FOR_YOU -> continueWatching
        HomeFilter.MOVIES -> continueWatching.filter { it.matchesFilter(filterKind = MediaKind.MOVIE) }
        HomeFilter.SERIES -> continueWatching.filter { it.matchesFilter(filterKind = MediaKind.SERIES) }
        HomeFilter.ANIME -> continueWatching.filter { it.matchesFilter(filterGenreId = 16) }
        HomeFilter.DOCS -> continueWatching.filter { it.matchesFilter(filterGenreId = 99) }
    }
}

/**
 * ViewModel für den Start-Tab: lädt TMDB-Reihen je Filterchip inkl. personalisierter „Vorschläge“,
 * respektiert benutzerdefinierte Kategorie-Reihenfolge & Sichtbarkeit und unterstützt Endlos-Nachladen je Reihe.
 */
class HomeViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val sectionRailCache = mutableMapOf<HomeSectionId, HomeRail>()
    private val loadingMoreRailIds = mutableSetOf<String>()
    private var heroLogosJob: Job? = null

    init {
        observeLibrary()
        observeSectionPrefs()
        loadFilter(HomeFilter.FOR_YOU)
    }

    private fun recommendationSeeds(): List<Pair<MediaKind, Int>> {
        val lib = container.sync.library.value
        val fromProgress = lib.progress
            .sortedByDescending { it.updatedAtMs }
            .mapNotNull { entry ->
                val isSeries = entry.item.mediaType == "series" || entry.item.mediaType == "episode"
                val tmdbId = if (isSeries) {
                    entry.item.canonical?.showTmdb ?: entry.item.canonical?.tmdb
                } else {
                    entry.item.canonical?.tmdb
                }
                tmdbId?.takeIf { it > 0 }?.let { (if (isSeries) MediaKind.SERIES else MediaKind.MOVIE) to it }
            }
        val fromWatchlist = lib.watchlist.mapNotNull { item ->
            val isSeries = item.mediaType == "series" || item.mediaType == "episode"
            val tmdbId = if (isSeries) item.canonical?.showTmdb ?: item.canonical?.tmdb else item.canonical?.tmdb
            tmdbId?.takeIf { it > 0 }?.let { (if (isSeries) MediaKind.SERIES else MediaKind.MOVIE) to it }
        }
        return (fromProgress + fromWatchlist).distinct().take(3)
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            container.sync.library.collectLatest { library ->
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
                        watchlistKeys = watchlistKeys,
                        progressByKey = progressMap
                    )
                }
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val resolvedContinue = ContinueWatchingPlanner.resolve(
                    allProgress = library.progress,
                    fetchDetails = { kind, id -> runCatching { container.tmdb.details(kind, id) }.getOrNull() },
                    fetchSeasonEpisodes = { tvId, season ->
                        runCatching { container.tmdb.seasonEpisodes(tvId, season) }.getOrDefault(emptyList())
                    },
                    todayIsoDate = today
                )
                _uiState.update { it.copy(continueWatching = resolvedContinue) }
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
        heroLogosJob?.cancel()
        container.tmdb.clearCache()
        sectionRailCache.clear()
        loadingMoreRailIds.clear()
        _uiState.update { it.copy(heroLogos = emptyMap()) }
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

    fun loadMoreForRail(railId: String) {
        val target = _uiState.value.rails.firstOrNull { it.id == railId } ?: return
        if (!target.hasMore || target.isLoadingMore || railId in loadingMoreRailIds) return
        val nextPage = target.page + 1
        if (nextPage > MAX_PAGES) return

        loadingMoreRailIds.add(railId)
        updateRailState(railId) { it.copy(isLoadingMore = true) }

        viewModelScope.launch {
            try {
                val moreItems = fetchRailPage(target, nextPage)
                val existingKeys = target.items.mapTo(HashSet()) { it.stableKey }
                val fresh = moreItems.filter { it.stableKey !in existingKeys }
                updateRailState(railId) { rail ->
                    val merged = (rail.items + fresh).distinctBy { it.stableKey }
                    val updated = rail.copy(
                        items = merged,
                        page = nextPage,
                        hasMore = fresh.isNotEmpty() && nextPage < MAX_PAGES,
                        isLoadingMore = false
                    )
                    rail.sectionId?.let { sectionRailCache[it] = updated }
                    updated
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateRailState(railId) { it.copy(isLoadingMore = false) }
            } finally {
                loadingMoreRailIds.remove(railId)
            }
        }
    }

    fun formatHeroMetadata(item: TmdbItem): String = buildList {
        if (item.year.isNotBlank()) add(item.year)
        val genres = TmdbGenres.namesFor(item.genreIds).take(2)
        addAll(genres)
        if (item.voteAverage > 0.0) {
            add(String.format(java.util.Locale.GERMAN, "★ %.1f", item.voteAverage))
        }
    }.joinToString(" · ")

    private fun updateRailState(railId: String, transform: (HomeRail) -> HomeRail) {
        _uiState.update { state ->
            state.copy(
                rails = state.rails.map { rail ->
                    if (rail.id == railId) transform(rail) else rail
                }
            )
        }
    }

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

    private suspend fun fetchSectionPage(section: HomeSectionId, page: Int): List<TmdbItem> = when (section) {
        HomeSectionId.CONTINUE_WATCHING -> emptyList()
        HomeSectionId.RECOMMENDATIONS -> container.tmdb.personalizedRecommendations(recommendationSeeds(), page)
        HomeSectionId.POPULAR_MOVIES -> container.tmdb.popularMovies(page)
        HomeSectionId.NEW_MOVIES -> container.tmdb.nowPlayingMovies(page)
        HomeSectionId.POPULAR_SERIES -> container.tmdb.popularSeries(page)
        HomeSectionId.TOP_RATED_MOVIES -> container.tmdb.topRatedMovies(page)
        HomeSectionId.TOP_RATED_SERIES -> container.tmdb.topRatedSeries(page)
        HomeSectionId.ANIME -> container.tmdb.animeCatalog(page)
        HomeSectionId.DOCS -> container.tmdb.documentariesCatalog(page)
        HomeSectionId.ACTION -> container.tmdb.moviesByGenre(28, page)
        HomeSectionId.SCIFI -> container.tmdb.moviesByGenre(878, page)
        HomeSectionId.COMEDY -> container.tmdb.moviesByGenre(35, page)
        HomeSectionId.THRILLER -> container.tmdb.moviesByGenre(53, page)
        HomeSectionId.HORROR -> container.tmdb.moviesByGenre(27, page)
        HomeSectionId.DRAMA -> container.tmdb.moviesByGenre(18, page)
        HomeSectionId.FAMILY -> container.tmdb.moviesByGenre(10751, page)
    }

    private suspend fun fetchRailPage(rail: HomeRail, page: Int): List<TmdbItem> {
        rail.sectionId?.let { return fetchSectionPage(it, page) }
        return when (rail.id) {
            "m_pop" -> container.tmdb.popularMovies(page)
            "m_new" -> container.tmdb.nowPlayingMovies(page)
            "m_top" -> container.tmdb.topRatedMovies(page)
            "m_act" -> container.tmdb.moviesByGenre(28, page)
            "m_sci" -> container.tmdb.moviesByGenre(878, page)
            "s_pop" -> container.tmdb.popularSeries(page)
            "s_new" -> container.tmdb.onTheAirSeries(page)
            "s_top" -> container.tmdb.topRatedSeries(page)
            "a_pop" -> container.tmdb.animeCatalog(page)
            "d_pop" -> container.tmdb.documentariesCatalog(page)
            else -> emptyList()
        }
    }

    private suspend fun loadSectionRail(section: HomeSectionId): HomeRail {
        val items = fetchSectionPage(section, page = 1)
        return when (section) {
            HomeSectionId.CONTINUE_WATCHING -> HomeRail("continue", section.labelRes(), emptyList(), sectionId = section, hasMore = false)
            HomeSectionId.RECOMMENDATIONS -> HomeRail("recommendations", section.labelRes(), items, sectionId = section)
            HomeSectionId.POPULAR_MOVIES -> HomeRail("popular", section.labelRes(), items, MediaKind.MOVIE, sectionId = section)
            HomeSectionId.NEW_MOVIES -> HomeRail("new", section.labelRes(), items, MediaKind.MOVIE, sectionId = section)
            HomeSectionId.POPULAR_SERIES -> HomeRail("series", section.labelRes(), items, MediaKind.SERIES, sectionId = section)
            HomeSectionId.TOP_RATED_MOVIES -> HomeRail("top_movies", section.labelRes(), items, MediaKind.MOVIE, sectionId = section)
            HomeSectionId.TOP_RATED_SERIES -> HomeRail("top_series", section.labelRes(), items, MediaKind.SERIES, sectionId = section)
            HomeSectionId.ANIME -> HomeRail("anime", section.labelRes(), items, MediaKind.SERIES, genreId = 16, sectionId = section)
            HomeSectionId.DOCS -> HomeRail("docs", section.labelRes(), items, genreId = 99, sectionId = section)
            HomeSectionId.ACTION -> HomeRail("action", section.labelRes(), items, MediaKind.MOVIE, genreId = 28, sectionId = section)
            HomeSectionId.SCIFI -> HomeRail("scifi", section.labelRes(), items, MediaKind.MOVIE, genreId = 878, sectionId = section)
            HomeSectionId.COMEDY -> HomeRail("comedy", section.labelRes(), items, MediaKind.MOVIE, genreId = 35, sectionId = section)
            HomeSectionId.THRILLER -> HomeRail("thriller", section.labelRes(), items, MediaKind.MOVIE, genreId = 53, sectionId = section)
            HomeSectionId.HORROR -> HomeRail("horror", section.labelRes(), items, MediaKind.MOVIE, genreId = 27, sectionId = section)
            HomeSectionId.DRAMA -> HomeRail("drama", section.labelRes(), items, MediaKind.MOVIE, genreId = 18, sectionId = section)
            HomeSectionId.FAMILY -> HomeRail("family", section.labelRes(), items, MediaKind.MOVIE, genreId = 10751, sectionId = section)
        }
    }

    private fun loadFilter(filter: HomeFilter) {
        heroLogosJob?.cancel()
        loadingMoreRailIds.clear()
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
                            val all1 = page1.await()
                            all1.take(6) to listOf(
                                HomeRail("a_pop", R.string.home_section_anime, all1, MediaKind.SERIES, genreId = 16)
                            ).filter { it.items.isNotEmpty() }
                        }

                        HomeFilter.DOCS -> {
                            val page1 = async { container.tmdb.documentariesCatalog(1) }
                            val all1 = page1.await()
                            all1.take(6) to listOf(
                                HomeRail("d_pop", R.string.home_section_docs, all1, genreId = 99)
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
                loadHeroLogos(hero)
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

    /**
     * Lädt transparente TMDB-ClearLogos für die sichtbaren Hero-Einträge asynchron und parallel,
     * damit die Startseite sofort rendert und Logos weich einblenden.
     */
    private fun loadHeroLogos(items: List<TmdbItem>) {
        heroLogosJob?.cancel()
        val knownKeys = _uiState.value.heroLogos.keys
        val missing = items
            .distinctBy { it.stableKey }
            .filter { it.stableKey !in knownKeys }
        if (missing.isEmpty()) return

        heroLogosJob = viewModelScope.launch {
            supervisorScope {
                missing.forEach { item ->
                    launch {
                        val resolved = try {
                            container.tmdb.logoUrl(item.kind, item.id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        ensureActive()
                        _uiState.update { state ->
                            if (item.stableKey in state.heroLogos) state
                            else state.copy(heroLogos = state.heroLogos + (item.stableKey to resolved))
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val MAX_PAGES = 25
    }
}
