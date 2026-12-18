package de.kairos.mobile.ui.screens.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.shared.catalog.ContinueWatchingEntry
import de.kairos.shared.catalog.ContinueWatchingPlanner
import de.kairos.shared.model.DiscoverFilter
import de.kairos.shared.model.DiscoverSort
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DiscoverUiState(
    val query: String = "",
    val filter: DiscoverFilter = DiscoverFilter(),
    val results: List<TmdbItem> = emptyList(),
    val continueWatching: List<ContinueWatchingEntry> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val currentPage: Int = 1,
    val hasMore: Boolean = true,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null
) {
    fun filteredContinueWatching(): List<ContinueWatchingEntry> {
        if (query.isNotBlank()) return emptyList()
        if (filter.kind == null && filter.genreId == null) return emptyList()
        return continueWatching.filter { entry ->
            entry.matchesFilter(filterKind = filter.kind, filterGenreId = filter.genreId)
        }
    }
}

/**
 * ViewModel für Entdecken & Suche mit Debounce, letzten Suchanfragen, TMDB-Filtern
 * und automatischem Endlos-Nachladen (Pagination) für Suche & Filter-Grid.
 */
class DiscoverViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var loadMoreJob: Job? = null

    init {
        viewModelScope.launch {
            container.preferences.state.collect { prefs ->
                _uiState.update { it.copy(recentSearches = prefs.recentSearches) }
            }
        }
        viewModelScope.launch {
            container.sync.library.collectLatest { library ->
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val resolved = ContinueWatchingPlanner.resolve(
                    allProgress = library.progress,
                    fetchDetails = { kind, id -> runCatching { container.tmdb.details(kind, id) }.getOrNull() },
                    fetchSeasonEpisodes = { tvId, season ->
                        runCatching { container.tmdb.seasonEpisodes(tvId, season) }.getOrDefault(emptyList())
                    },
                    todayIsoDate = today
                )
                _uiState.update { it.copy(continueWatching = resolved) }
            }
        }
        reload(debounced = false)
    }

    fun onQueryChange(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
        reload(debounced = true)
    }

    fun submitSearch(query: String = _uiState.value.query) {
        val cleaned = query.trim()
        _uiState.update { it.copy(query = cleaned) }
        if (cleaned.isNotBlank()) {
            container.preferences.addRecentSearch(cleaned)
        }
        reload(debounced = false)
    }

    fun clearQuery() {
        _uiState.update { it.copy(query = "") }
        reload(debounced = false)
    }

    fun clearRecentSearches() {
        container.preferences.clearRecentSearches()
    }

    fun applyExternalFilter(kind: MediaKind?, genreId: Int?) {
        _uiState.update {
            it.copy(
                query = "",
                filter = DiscoverFilter(kind = kind, genreId = genreId)
            )
        }
        reload(debounced = false)
    }

    fun setKind(kind: MediaKind?) {
        _uiState.update { it.copy(filter = it.filter.copy(kind = kind)) }
        reload(debounced = false)
    }

    fun setGenre(genreId: Int?) {
        _uiState.update { it.copy(filter = it.filter.copy(genreId = genreId)) }
        reload(debounced = false)
    }

    fun setYear(year: Int?) {
        _uiState.update { it.copy(filter = it.filter.copy(year = year)) }
        reload(debounced = false)
    }

    fun setSort(sort: DiscoverSort) {
        _uiState.update { it.copy(filter = it.filter.copy(sort = sort)) }
        reload(debounced = false)
    }

    fun retry() = reload(debounced = false)

    fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore) return
        val nextPage = state.currentPage + 1
        if (nextPage > MAX_PAGES) {
            _uiState.update { it.copy(hasMore = false) }
            return
        }
        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            try {
                val batch = fetchPage(state.query, state.filter, nextPage)
                _uiState.update { current ->
                    // Prüfen, ob sich Suche/Filter inzwischen geändert haben
                    if (current.query != state.query || current.filter != state.filter) {
                        current
                    } else {
                        val existing = current.results.mapTo(HashSet()) { it.stableKey }
                        val fresh = batch.filter { it.stableKey !in existing }
                        current.copy(
                            results = (current.results + fresh).distinctBy { it.stableKey },
                            currentPage = nextPage,
                            hasMore = batch.isNotEmpty() && nextPage < MAX_PAGES,
                            isLoadingMore = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isLoadingMore = false) }
            }
        }
    }

    private suspend fun fetchPage(query: String, filter: DiscoverFilter, page: Int): List<TmdbItem> {
        return if (query.isNotBlank()) {
            container.tmdb.search(query, filter.kind, page = page)
                .let { list ->
                    val byGenre = filter.genreId?.let { g ->
                        list.filter { g in it.genreIds }
                    } ?: list
                    val byYear = filter.year?.let { y ->
                        byGenre.filter { it.year == y.toString() }
                    } ?: byGenre
                    byYear
                }
        } else {
            container.tmdb.discover(filter, page = page)
        }
    }

    private fun reload(debounced: Boolean) {
        loadJob?.cancel()
        loadMoreJob?.cancel()
        loadJob = viewModelScope.launch {
            if (debounced) delay(320)
            val snapshot = _uiState.value
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isLoadingMore = false,
                    currentPage = 1,
                    hasMore = true,
                    errorMessage = null
                )
            }
            try {
                val items = fetchPage(snapshot.query, snapshot.filter, page = 1)
                _uiState.update {
                    it.copy(
                        results = items.distinctBy { item -> item.stableKey },
                        currentPage = 1,
                        hasMore = items.isNotEmpty(),
                        isLoading = false,
                        isLoadingMore = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        errorMessage = e.message ?: "Suche fehlgeschlagen."
                    )
                }
            }
        }
    }

    private companion object {
        const val MAX_PAGES = 30
    }
}
