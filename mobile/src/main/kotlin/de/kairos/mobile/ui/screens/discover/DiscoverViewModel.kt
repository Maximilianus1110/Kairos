package de.kairos.mobile.ui.screens.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val query: String = "",
    val filter: DiscoverFilter = DiscoverFilter(),
    val results: List<TmdbItem> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null
)

/**
 * ViewModel für Entdecken & Suche mit Debounce, letzten Suchanfragen und TMDB-Filtern.
 */
class DiscoverViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            container.preferences.state.collect { prefs ->
                _uiState.update { it.copy(recentSearches = prefs.recentSearches) }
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

    private fun reload(debounced: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (debounced) delay(320)
            val snapshot = _uiState.value
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val items = if (snapshot.query.isNotBlank()) {
                    container.tmdb.search(snapshot.query, snapshot.filter.kind)
                        .let { list ->
                            val byGenre = snapshot.filter.genreId?.let { g ->
                                list.filter { g in it.genreIds }
                            } ?: list
                            val byYear = snapshot.filter.year?.let { y ->
                                byGenre.filter { it.year == y.toString() }
                            } ?: byGenre
                            byYear
                        }
                } else {
                    container.tmdb.discover(snapshot.filter)
                }
                _uiState.update {
                    it.copy(results = items, isLoading = false, errorMessage = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Suche fehlgeschlagen."
                    )
                }
            }
        }
    }
}
