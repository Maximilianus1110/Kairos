package de.kairos.mobile.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.tv.LibraryItem
import de.kairos.tv.LibraryProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryTab {
    WATCHLIST,
    HISTORY
}

data class LibraryUiState(
    val activeTab: LibraryTab = LibraryTab.WATCHLIST,
    val compactGrid: Boolean = false,
    val watchlist: List<LibraryItem> = emptyList(),
    val history: List<LibraryProgress> = emptyList()
)

/**
 * ViewModel für den Bibliothek-Tab (Meine Liste & Verlauf, inkl. 2-/3-Spalten-Umschalter).
 */
class LibraryViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(container.sync.library, container.preferences.state) { library, prefs ->
                library to prefs.compactLibraryGrid
            }.collect { (library, compact) ->
                _uiState.update {
                    it.copy(
                        watchlist = library.watchlist,
                        history = library.progress.sortedByDescending { row -> row.updatedAtMs },
                        compactGrid = compact
                    )
                }
            }
        }
    }

    fun selectTab(tab: LibraryTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun toggleCompactGrid() {
        container.preferences.setCompactLibraryGrid(!_uiState.value.compactGrid)
    }

    fun removeFromHistory(item: LibraryItem) {
        container.sync.removeProgress(item)
    }
}
