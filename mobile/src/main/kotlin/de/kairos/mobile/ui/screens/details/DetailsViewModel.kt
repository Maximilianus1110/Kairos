package de.kairos.mobile.ui.screens.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.MobilePlaybackRequest
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.SourceResolutionUpdate
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.LibraryProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailsUiState(
    val details: TmdbDetails? = null,
    val selectedSeason: Int = 1,
    val episodes: List<TmdbEpisode> = emptyList(),
    val isEpisodesLoading: Boolean = false,
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val inWatchlist: Boolean = false,
    val resumeProgress: LibraryProgress? = null,
    val episodeProgress: Map<String, LibraryProgress> = emptyMap(),
    val isQuickResolving: Boolean = false,
    val resolutionNotice: String? = null,
    val sourceSheetTargetTitle: String? = null,
    val sourceSheetEpisode: TmdbEpisode? = null,
    val sourceUpdate: SourceResolutionUpdate? = null
)

/**
 * ViewModel für Film- und Seriendetails inkl. Staffelladen, Merkliste und paralleler xStream-Quellenauflösung.
 */
class DetailsViewModel(
    private val container: KairosAppContainer,
    private val mediaKind: MediaKind,
    private val tmdbId: Int
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailsUiState())
    val uiState: StateFlow<DetailsUiState> = _uiState.asStateFlow()

    private var seasonJob: Job? = null
    private var resolveJob: Job? = null
    private var backgroundEnrichJob: Job? = null

    init {
        loadDetails()
        observeLibrary()
    }

    private fun observeLibrary() {
        viewModelScope.launch {
            container.sync.library.collect { library ->
                val details = _uiState.value.details
                val inWatchlist = details?.let { library.contains(it.toLibraryItem()) } ?: false
                val movieResume = if (details != null && details.kind == MediaKind.MOVIE) {
                    library.progressFor(details.toLibraryItem())?.takeIf { !it.seen && it.progressPercent > 0.5 }
                } else {
                    null
                }
                val epMap = buildMap<String, LibraryProgress> {
                    if (details != null && details.kind == MediaKind.SERIES) {
                        library.progress.filter {
                            it.item.mediaType == "episode" && it.item.canonical?.showTmdb == details.id
                        }.forEach { row ->
                            val s = row.item.season ?: return@forEach
                            val e = row.item.episode ?: return@forEach
                            put("$s:$e", row)
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        inWatchlist = inWatchlist,
                        resumeProgress = movieResume,
                        episodeProgress = epMap
                    )
                }
            }
        }
    }

    fun loadDetails() {
        _uiState.update { it.copy(isLoading = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val loaded = container.tmdb.details(mediaKind, tmdbId)
                val lib = container.sync.library.value
                val inWatchlist = lib.contains(loaded.toLibraryItem())
                val movieResume = if (loaded.kind == MediaKind.MOVIE) {
                    lib.progressFor(loaded.toLibraryItem())?.takeIf { !it.seen && it.progressPercent > 0.5 }
                } else {
                    null
                }
                val epMap = buildMap<String, LibraryProgress> {
                    if (loaded.kind == MediaKind.SERIES) {
                        lib.progress.filter {
                            it.item.mediaType == "episode" && it.item.canonical?.showTmdb == loaded.id
                        }.forEach { row ->
                            val s = row.item.season ?: return@forEach
                            val e = row.item.episode ?: return@forEach
                            put("$s:$e", row)
                        }
                    }
                }
                val initialSeason = loaded.seasons.firstOrNull()?.seasonNumber ?: 1
                _uiState.update {
                    it.copy(
                        details = loaded,
                        selectedSeason = initialSeason,
                        inWatchlist = inWatchlist,
                        resumeProgress = movieResume,
                        episodeProgress = epMap,
                        isLoading = false,
                        errorMessage = null
                    )
                }
                if (loaded.kind == MediaKind.SERIES && loaded.seasons.isNotEmpty()) {
                    selectSeason(initialSeason)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = e.message ?: "Details konnten nicht geladen werden."
                    )
                }
            }
        }
    }

    fun selectSeason(seasonNumber: Int) {
        val details = _uiState.value.details ?: return
        seasonJob?.cancel()
        _uiState.update { it.copy(selectedSeason = seasonNumber, isEpisodesLoading = true) }
        seasonJob = viewModelScope.launch {
            try {
                val episodes = container.tmdb.seasonEpisodes(details.id, seasonNumber)
                _uiState.update { it.copy(episodes = episodes, isEpisodesLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(episodes = emptyList(), isEpisodesLoading = false) }
            }
        }
    }

    fun toggleWatchlist() {
        val details = _uiState.value.details ?: return
        container.sync.toggleWatchlist(details.toLibraryItem())
    }

    fun clearNotice() {
        _uiState.update { it.copy(resolutionNotice = null) }
    }

    /**
     * Hauptaktion „Abspielen / Fortsetzen“ auf der Detailseite.
     * Bei Serien wird automatisch die nächste passende Episode gewählt.
     */
    fun onPrimaryPlay(fromStart: Boolean = false, onOpenPlayer: () -> Unit) {
        val details = _uiState.value.details ?: return
        if (details.kind == MediaKind.SERIES) {
            val targetEpisode = findContinueEpisode() ?: _uiState.value.episodes.firstOrNull() ?: return
            onPlayEpisode(targetEpisode, fromStart = fromStart, onOpenPlayer = onOpenPlayer)
        } else {
            val mode = container.preferences.state.value.sourceSelectionMode
            if (mode == SourceSelectionMode.ALWAYS_ASK) {
                openSourcePicker(episode = null)
            } else {
                quickPlayMovie(details, fromStart, onOpenPlayer)
            }
        }
    }

    fun onPlayEpisode(episode: TmdbEpisode, fromStart: Boolean = false, onOpenPlayer: () -> Unit) {
        val details = _uiState.value.details ?: return
        val mode = container.preferences.state.value.sourceSelectionMode
        if (mode == SourceSelectionMode.ALWAYS_ASK) {
            openSourcePicker(episode = episode)
        } else {
            quickPlayEpisode(details, episode, fromStart, onOpenPlayer)
        }
    }

    /**
     * Öffnet das Quellenwahl-Bottom-Sheet und streamt live alle aufgelösten xStream-Hoster.
     */
    fun openSourcePicker(episode: TmdbEpisode? = null) {
        val details = _uiState.value.details ?: return
        resolveJob?.cancel()
        val enabledIds = container.preferences.enabledProviderIds(
            container.resolver.availableProviders().map { it.id }
        )
        val label = if (episode != null) {
            "${details.title} · S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')}"
        } else {
            details.title
        }
        _uiState.update {
            it.copy(
                sourceSheetTargetTitle = label,
                sourceSheetEpisode = episode,
                sourceUpdate = SourceResolutionUpdate(emptyList(), isLoading = true, checkedProviders = 0, totalProviders = enabledIds.size),
                resolutionNotice = null
            )
        }
        resolveJob = viewModelScope.launch {
            val flow = if (episode != null) {
                container.resolver.resolveEpisode(
                    seriesTitle = details.title,
                    originalSeriesTitle = details.originalTitle,
                    seriesYear = details.year,
                    seriesImdbId = details.imdbId,
                    seasonNumber = episode.seasonNumber,
                    episodeNumber = episode.episodeNumber,
                    enabledProviderIds = enabledIds
                )
            } else {
                container.resolver.resolveMovie(
                    title = details.title,
                    originalTitle = details.originalTitle,
                    year = details.year,
                    imdbId = details.imdbId,
                    enabledProviderIds = enabledIds
                )
            }
            flow.collect { update ->
                _uiState.update { it.copy(sourceUpdate = update) }
            }
        }
    }

    fun retrySourcePicker() {
        openSourcePicker(episode = _uiState.value.sourceSheetEpisode)
    }

    fun dismissSourcePicker() {
        resolveJob?.cancel()
        _uiState.update {
            it.copy(
                sourceSheetTargetTitle = null,
                sourceSheetEpisode = null,
                sourceUpdate = null
            )
        }
    }

    /**
     * Startet die Wiedergabe direkt mit einer im Quellen-Sheet ausgewählten Quelle.
     */
    fun playSelectedSource(source: ResolvedMediaSource, onOpenPlayer: () -> Unit) {
        val details = _uiState.value.details ?: return
        val episode = _uiState.value.sourceSheetEpisode
        val allSources = _uiState.value.sourceUpdate?.sources.orEmpty()
        val ordered = listOf(source) + allSources.filter { it.url != source.url }
        dismissSourcePicker()
        launchPlayback(details, episode, ordered, fromStart = false, onOpenPlayer = onOpenPlayer)
    }

    private fun quickPlayMovie(details: TmdbDetails, fromStart: Boolean, onOpenPlayer: () -> Unit) {
        resolveJob?.cancel()
        backgroundEnrichJob?.cancel()
        val enabledIds = container.preferences.enabledProviderIds(
            container.resolver.availableProviders().map { it.id }
        )
        _uiState.update { it.copy(isQuickResolving = true, resolutionNotice = null) }

        resolveJob = viewModelScope.launch {
            var startedSessionId: Long? = null
            container.resolver.resolveMovie(
                title = details.title,
                originalTitle = details.originalTitle,
                year = details.year,
                imdbId = details.imdbId,
                enabledProviderIds = enabledIds
            ).collect { update ->
                if (startedSessionId == null && update.sources.isNotEmpty()) {
                    _uiState.update { it.copy(isQuickResolving = false, resolutionNotice = null) }
                    startedSessionId = launchPlayback(details, null, update.sources, fromStart, onOpenPlayer)
                } else if (startedSessionId != null && update.sources.isNotEmpty()) {
                    container.updatePlaybackSources(startedSessionId!!, update.sources)
                } else if (!update.isLoading && startedSessionId == null) {
                    _uiState.update {
                        it.copy(
                            isQuickResolving = false,
                            resolutionNotice = update.fallbackGate?.userMessage()
                                ?: "Keine abspielbare Quelle bei den aktiven Anbietern gefunden.",
                            sourceSheetTargetTitle = details.title,
                            sourceSheetEpisode = null,
                            sourceUpdate = update
                        )
                    }
                }
            }
        }
    }

    private fun quickPlayEpisode(
        details: TmdbDetails,
        episode: TmdbEpisode,
        fromStart: Boolean,
        onOpenPlayer: () -> Unit
    ) {
        resolveJob?.cancel()
        backgroundEnrichJob?.cancel()
        val enabledIds = container.preferences.enabledProviderIds(
            container.resolver.availableProviders().map { it.id }
        )
        _uiState.update { it.copy(isQuickResolving = true, resolutionNotice = null) }

        resolveJob = viewModelScope.launch {
            var startedSessionId: Long? = null
            container.resolver.resolveEpisode(
                seriesTitle = details.title,
                originalSeriesTitle = details.originalTitle,
                seriesYear = details.year,
                seriesImdbId = details.imdbId,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                enabledProviderIds = enabledIds
            ).collect { update ->
                if (startedSessionId == null && update.sources.isNotEmpty()) {
                    _uiState.update { it.copy(isQuickResolving = false, resolutionNotice = null) }
                    startedSessionId = launchPlayback(details, episode, update.sources, fromStart, onOpenPlayer)
                } else if (startedSessionId != null && update.sources.isNotEmpty()) {
                    container.updatePlaybackSources(startedSessionId!!, update.sources)
                } else if (!update.isLoading && startedSessionId == null) {
                    val label = "${details.title} · S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')}"
                    _uiState.update {
                        it.copy(
                            isQuickResolving = false,
                            resolutionNotice = update.fallbackGate?.userMessage()
                                ?: "Keine abspielbare Quelle für diese Episode gefunden.",
                            sourceSheetTargetTitle = label,
                            sourceSheetEpisode = episode,
                            sourceUpdate = update
                        )
                    }
                }
            }
        }
    }

    private fun launchPlayback(
        details: TmdbDetails,
        episode: TmdbEpisode?,
        sources: List<ResolvedMediaSource>,
        fromStart: Boolean,
        onOpenPlayer: () -> Unit
    ): Long {
        val libraryItem = episode?.toLibraryItem(details) ?: details.toLibraryItem()
        val resume = if (fromStart) {
            null
        } else {
            container.sync.library.value.progressFor(libraryItem)?.takeIf { !it.seen }
        }
        val subtitle = episode?.let {
            "S${it.seasonNumber.toString().padStart(2, '0')}E${it.episodeNumber.toString().padStart(2, '0')} · ${it.name}"
        }
        val request = MobilePlaybackRequest(
            title = details.title,
            subtitle = subtitle,
            libraryItem = libraryItem,
            sources = sources.map(ResolvedMediaSource::toPlaybackSource),
            initialPositionMs = resume?.positionMs ?: 0L,
            initialProgressFraction = resume?.takeIf { it.durationMs <= 0L }
                ?.let { (it.progressPercent / 100.0).toFloat() },
            seriesDetails = details.takeIf { episode != null },
            seasonEpisodes = if (episode != null) _uiState.value.episodes else emptyList(),
            activeEpisode = episode
        )
        container.startPlayback(request)
        onOpenPlayer()
        return request.sessionId
    }

    fun findContinueEpisode(): TmdbEpisode? {
        val episodes = _uiState.value.episodes
        if (episodes.isEmpty()) return null
        val progress = _uiState.value.episodeProgress
        // Zuerst eine angefangene, noch nicht gesehene Episode in dieser Staffel suchen
        val inProgress = episodes.firstOrNull { ep ->
            val p = progress["${ep.seasonNumber}:${ep.episodeNumber}"]
            p != null && !p.seen && p.progressPercent > 0.5
        }
        if (inProgress != null) return inProgress
        // Sonst die erste noch ungesehene Episode
        return episodes.firstOrNull { ep ->
            progress["${ep.seasonNumber}:${ep.episodeNumber}"]?.seen != true
        } ?: episodes.first()
    }
}
