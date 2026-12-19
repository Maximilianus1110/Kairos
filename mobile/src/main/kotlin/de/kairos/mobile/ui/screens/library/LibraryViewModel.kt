package de.kairos.mobile.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.downloads.DownloadEntry
import de.kairos.mobile.downloads.DownloadStorageSummary
import de.kairos.mobile.downloads.KairosDownloadStatus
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
    DOWNLOADS,
    HISTORY
}

data class LibraryUiState(
    val activeTab: LibraryTab = LibraryTab.WATCHLIST,
    val compactGrid: Boolean = false,
    val watchlist: List<LibraryItem> = emptyList(),
    val downloads: List<DownloadEntry> = emptyList(),
    val storageSummary: DownloadStorageSummary = DownloadStorageSummary(),
    val history: List<LibraryProgress> = emptyList()
)

/**
 * ViewModel für den Bibliothek-Tab (Meine Liste, Downloads & Verlauf, inkl. 2-/3-Spalten-Umschalter).
 */
class LibraryViewModel(
    private val container: KairosAppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                container.sync.library,
                container.preferences.state,
                container.downloads.entries,
                container.downloads.storageSummary
            ) { library, prefs, downloads, summary ->
                val sortedDownloads = downloads.sortedWith(
                    compareBy<DownloadEntry>({ it.sortPriority() }, { -it.metadata.addedAtMs })
                )
                Quadruple(library, prefs.compactLibraryGrid, sortedDownloads, summary)
            }.collect { (library, compact, sortedDownloads, summary) ->
                _uiState.update {
                    it.copy(
                        watchlist = library.watchlist,
                        downloads = sortedDownloads,
                        storageSummary = summary,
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

    fun pauseDownload(downloadId: String) {
        container.downloads.pause(downloadId)
    }

    fun resumeDownload(downloadId: String) {
        container.downloads.resume(downloadId)
    }

    fun retryDownload(downloadId: String) {
        container.downloads.retry(downloadId)
    }

    fun removeDownload(downloadId: String) {
        container.downloads.remove(downloadId)
    }

    fun removeAllDownloads() {
        container.downloads.removeAll()
    }

    fun playOfflineDownload(entry: DownloadEntry) {
        if (!entry.isOfflinePlayable) return
        container.startOfflinePlayback(entry)
    }
}

private fun DownloadEntry.sortPriority(): Int = when (status) {
    KairosDownloadStatus.DOWNLOADING -> 0
    KairosDownloadStatus.QUEUED -> 1
    KairosDownloadStatus.PAUSED -> 2
    KairosDownloadStatus.FAILED -> 3
    KairosDownloadStatus.COMPLETED -> 4
    KairosDownloadStatus.REMOVING -> 5
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
