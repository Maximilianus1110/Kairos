package de.kairos.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val streams = localStreamService()
        val sync = AndroidSyncRepository.get(applicationContext)
        val metadata = TvMetadata(applicationContext)
        val settings = TvSettings(applicationContext)
        setContent { TvExperience(streams, sync, metadata, settings) }
    }
}

private data class TvPlayback(
    val session: Int,
    val entry: TvEntry,
    val sources: List<PlaybackSource>,
    val resume: LibraryProgress?,
    val parent: TvEntry?,
    val next: TvEntry?,
    val following: List<TvEntry>
)

private fun TvEntry.isMovie() = item.mediaType == "movie"
private fun TvEntry.isSeries() = item.mediaType == "series"
private fun TvEntry.isEpisode() = item.mediaType == "episode"

@Composable
private fun MainActivity.TvExperience(
    streams: StreamService,
    sync: AndroidSyncRepository,
    metadata: TvMetadata,
    settings: TvSettings
) {
    val scope = rememberCoroutineScope()
    val library by sync.library.collectAsState()
    val connected by sync.traktConnected.collectAsState()
    var section by rememberSaveable { mutableStateOf(TvSection.HOME) }
    var selected by remember { mutableStateOf<TvEntry?>(null) }
    var episodeList by remember { mutableStateOf(emptyList<TvEntry>()) }
    var playing by remember { mutableStateOf<TvPlayback?>(null) }
    var preloaded by remember { mutableStateOf<Pair<String, List<PlaybackSource>>?>(null) }
    var request by remember { mutableStateOf<Job?>(null) }
    var counter by remember { mutableIntStateOf(0) }
    var nightMode by remember { mutableStateOf(settings.nightMode) }
    var autoplay by remember { mutableStateOf(settings.autoPlay) }
    var filmShelves by remember { mutableStateOf(emptyList<TvShelf>()) }
    var seriesShelf by remember { mutableStateOf<TvShelf?>(null) }
    var sourceProblems by remember { mutableStateOf(emptyList<String>()) }
    var searchResult by remember { mutableStateOf(CatalogResult(emptyList(), emptyList())) }
    var search by rememberSaveable { mutableStateOf("") }
    var initialLoading by remember { mutableStateOf(true) }
    var searchLoading by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var detailNotice by remember { mutableStateOf("") }
    var segments by remember { mutableStateOf(emptyList<PlaybackSegment>()) }
    var nextEntries by remember { mutableStateOf(emptyList<TvEntry>()) }
    val finishedEpisodes = library.progress.filter {
        it.seen && it.item.mediaType == "episode" && it.item.seriesTitle != null
    }.sortedByDescending { it.updatedAtMs }.distinctBy { it.item.seriesId ?: it.item.seriesTitle }
        .take(8).map { it.item }

    fun closePlayer() {
        request?.cancel()
        playing = null
        notice = ""
        detailNotice = ""
    }

    fun prepare(
        entry: TvEntry,
        fromStart: Boolean = false,
        playlist: List<TvEntry> = emptyList(),
        parent: TvEntry? = selected?.takeIf { it.isSeries() }
    ) {
        request?.cancel()
        request = scope.launch {
            if (selected == null) notice = "Stream wird geladen …" else detailNotice = "Stream wird geladen …"
            try {
                val resolved = streams.restoreLibraryEntry(entry, metadata)
                if (resolved == null) {
                    if (selected == null) notice = "Kein eindeutiger Treffer bei den Quellen."
                    else detailNotice = "Kein eindeutiger Treffer bei den Quellen."
                    return@launch
                }
                val matchingParent = parent?.takeIf { it.item.id == resolved.item.seriesId && it.item.provider == resolved.item.provider }
                    ?: resolved.item.seriesId?.takeIf { resolved.isEpisode() }?.let { seriesId ->
                        TvEntry(LibraryItem(resolved.item.provider, seriesId, resolved.item.seriesTitle.orEmpty(),
                            resolved.item.year, mediaType = "series", canonical = resolved.item.canonical?.let {
                                TraktMediaId(TraktMediaKind.SHOW, tmdb = it.showTmdb, imdb = it.showImdb)
                            }), imdb = resolved.seriesImdb)
                    }
                val selectedLinks = preloaded?.takeIf { it.first == resolved.key }?.second
                    ?: streams.playbackSources(resolved.id)
                val links = if (selectedLinks.isEmpty() && resolved.isMovie()) {
                    streams.alternatives(resolved)
                } else selectedLinks
                if (links.isEmpty()) {
                    if (selected == null) notice = "Bei den verfügbaren Quellen wurde kein Stream gefunden."
                    else detailNotice = "Bei den verfügbaren Quellen wurde kein Stream gefunden."
                    return@launch
                }
                val list = playlist.takeIf { resolved.isEpisode() }.orEmpty()
                val next = list.nextAfter(resolved.id)
                val seeded = resolved.withProviderIdentity()
                val resume = if (fromStart) null else
                    sync.library.value.progressFor(seeded.item)?.takeIf { !it.seen }
                        ?: sync.library.value.progressFor(entry.item)?.takeIf { !it.seen }
                counter++
                preloaded = null
                segments = emptyList()
                playing = TvPlayback(counter, seeded, links, resume, matchingParent, next, list)
                notice = ""
                detailNotice = ""
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (selected == null) notice = "Der Stream konnte nicht geladen werden."
                else detailNotice = "Der Stream konnte nicht geladen werden."
            }
        }
    }

    fun showEntry(entry: TvEntry) {
        request?.cancel()
        notice = ""
        detailNotice = ""
        if (entry.isEpisode()) prepare(entry)
        else {
            selected = entry
            episodeList = emptyList()
        }
    }

    LaunchedEffect(streams) {
        supervisorScope {
            val series = async { streams.seriesCatalog() }
            val films = Category.entries.map { category -> async { category to streams.catalog(category, "") } }.awaitAll()
            filmShelves = films.map { (category, data) -> TvShelf(category.title, data.movies.map(Movie::tvEntry)) }
            val list = series.await()
            seriesShelf = TvShelf("Serien", list.series.map(Series::tvEntry))
            sourceProblems = (films.flatMap { it.second.unavailable } + list.unavailable).distinct()
            initialLoading = false
        }
    }

    LaunchedEffect(search) {
        if (search.isBlank()) return@LaunchedEffect
        searchLoading = true
        searchResult = try {
            streams.catalog(null, search)
        } finally {
            searchLoading = false
        }
    }

    LaunchedEffect(selected?.key) {
        val item = selected ?: return@LaunchedEffect
        supervisorScope {
            // Metadata only enriches existing results, so an unavailable service never prevents browsing.
            val metadataWork = async { metadata.enrich(item) }
            try {
                val available = streams.restoreLibraryEntry(item, metadata)
                if (available == null) detailNotice = "Kein eindeutiger Treffer bei den Quellen."
                else {
                    if (available.isSeries()) {
                        episodeList = streams.episodes(available.id).map { it.tvEntry(available) }
                        if (episodeList.isEmpty()) detailNotice = "Für diese Serie sind keine Episoden verfügbar."
                    }
                    val details = if (available.key == item.key) metadataWork.await() else metadata.enrich(available)
                    // Retain original navigation identity when showing a restored Trakt item.
                    selected = details.copy(item = details.item.copy(
                        provider = item.item.provider, id = item.item.id,
                        canonical = details.item.canonical ?: item.item.canonical
                    ))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                detailNotice = "Details oder Episoden konnten nicht geladen werden."
            }
        }
    }

    LaunchedEffect(connected) {
        if (connected) try {
            sync.refreshTrakt()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Local history and Watchlist are already displayed.
        }
    }

    LaunchedEffect(finishedEpisodes) {
        nextEntries = supervisorScope {
            finishedEpisodes.map { item ->
                async {
                    try {
                        val parent = TvEntry(LibraryItem(
                            item.provider, item.seriesId ?: "show:${item.canonical?.showTmdb ?: item.seriesTitle}",
                            item.seriesTitle.orEmpty(), item.year, mediaType = "series", artwork = item.artwork,
                            canonical = item.canonical?.let {
                                TraktMediaId(TraktMediaKind.SHOW, tmdb = it.showTmdb, imdb = it.showImdb)
                            }
                        ))
                        val series = streams.restoreLibraryEntry(parent, metadata) ?: return@async null
                        val list = streams.episodes(series.id)
                        val current = list.indexOfFirst { episode ->
                            episode.id.value == item.id ||
                                (episode.season == item.season && episode.number == item.episode)
                        }
                        if (current < 0) null else list.getOrNull(current + 1)?.tvEntry(series)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    LaunchedEffect(playing?.session) {
        val active = playing ?: return@LaunchedEffect
        supervisorScope {
            launch {
                var enriched = metadata.enrich(active.entry, active.parent)
                if (enriched.item.canonical == null && active.entry.isEpisode()) {
                    try {
                        val show = active.parent?.let { metadata.enrich(it).item.canonical }
                        val season = active.entry.item.season
                        val episode = active.entry.item.episode
                        if (show != null && season != null && episode != null) {
                            sync.identifyEpisode(show, season, episode, active.entry.item.title)?.let {
                                enriched = enriched.copy(item = enriched.item.copy(canonical = it))
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Playback and local history are independent of remote account state.
                    }
                }
                playing?.takeIf { it.session == active.session }?.let {
                    playing = it.copy(entry = enriched)
                }
                val intro = metadata.segments(enriched.item)
                if (playing?.session == active.session) segments = intro
            }
            if (active.entry.isEpisode() && active.following.isEmpty() && active.parent != null) launch {
                val following = try {
                    streams.episodes(active.parent.id).map { it.tvEntry(active.parent) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                playing?.takeIf { it.session == active.session }?.let {
                    playing = it.copy(following = following, next = following.nextAfter(it.entry.id))
                }
            }
            if (active.entry.isMovie()) launch {
                val otherLinks = streams.alternatives(active.entry)
                playing?.takeIf { it.session == active.session }?.let {
                    playing = it.copy(sources = (it.sources + otherLinks).distinctBy(PlaybackSource::url))
                }
            }
        }
    }

    LaunchedEffect(playing?.session, playing?.next?.key) {
        val active = playing ?: return@LaunchedEffect
        val next = active.next ?: return@LaunchedEffect
        val sources = streams.playbackSources(next.id)
        if (sources.isNotEmpty() && playing?.session == active.session) preloaded = next.key to sources
    }

    val progressShelf = TvShelf("Weiterschauen", library.progress.filter { !it.seen && it.progressPercent > 0 }
        .sortedByDescending { it.updatedAtMs }.take(30).map { row ->
            TvEntry(row.item, detail = row.item.seriesTitle, progress = (row.progressPercent / 100).toFloat())
        }, wide = true)
    val nextShelf = TvShelf("Nächste Episoden", nextEntries, wide = true)
    val watchlist = TvShelf("Watchlist", library.watchlist.map { TvEntry(it) })
    val shelves = when (section) {
        TvSection.HOME -> listOf(progressShelf, nextShelf, watchlist) + filmShelves + listOfNotNull(seriesShelf)
        TvSection.MOVIES -> filmShelves
        TvSection.SERIES -> listOf(nextShelf) + listOfNotNull(seriesShelf)
        TvSection.SEARCH -> listOf(TvShelf("Filme", searchResult.movies.map(Movie::tvEntry)),
            TvShelf("Serien", searchResult.series.map(Series::tvEntry)))
        TvSection.WATCHLIST -> listOf(watchlist)
        TvSection.SETTINGS -> emptyList()
    }
    val status = when {
        notice.isNotBlank() -> notice
        section == TvSection.SEARCH && searchLoading -> "Suche läuft …"
        section == TvSection.SEARCH && searchResult.unavailable.isNotEmpty() ->
            "Nicht erreichbar: ${searchResult.unavailable.joinToString()}"
        section == TvSection.SEARCH && search.isNotBlank() && shelves.all { it.entries.isEmpty() } -> "Keine Treffer"
        section == TvSection.WATCHLIST && watchlist.entries.isEmpty() -> "Deine Watchlist ist leer."
        section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && initialLoading -> "Katalog wird geladen …"
        section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && sourceProblems.isNotEmpty() ->
            "Nicht erreichbar: ${sourceProblems.joinToString()}"
        else -> ""
    }
    BackHandler(enabled = selected != null || playing != null || section != TvSection.HOME) {
        request?.cancel()
        if (playing != null) closePlayer()
        else if (selected != null) {
            selected = null
            detailNotice = ""
        } else {
            section = TvSection.HOME
            notice = ""
        }
    }

    Box(Modifier.fillMaxSize()) {
        TvBrowse(section, shelves, status, selected == null && playing == null, { destination ->
            request?.cancel()
            notice = ""
            section = destination
        }, { query -> search = query }, ::showEntry) { modifier ->
            TvPreferences(modifier, sync, metadata, settings, autoplay) {
                autoplay = settings.autoPlay
                nightMode = settings.nightMode
            }
        }
        selected?.let { detail ->
            TvDetails(detail, episodeList, library.contains(detail.item), library.progressFor(detail.item)?.let {
                !it.seen && it.progressPercent > 0
            } == true, detailNotice, playing == null,
                onPlay = { entry, fromStart -> prepare(entry, fromStart, episodeList) },
                onWatchlist = { sync.toggleWatchlist(detail.item) })
        }
        playing?.let { active ->
            key(active.session) {
                KairosPlayer(
                    title = active.entry.item.title,
                    sources = active.sources,
                    initialPositionMs = active.resume?.positionMs ?: 0,
                    initialProgressFraction = active.resume?.takeIf { it.durationMs <= 0 }
                        ?.let { (it.progressPercent / 100).toFloat() },
                    segments = segments,
                    episodes = active.following.map { episode ->
                        PlaybackEpisode(episode.key, "${episode.detail.orEmpty()}   ${episode.item.title}",
                            episode.key == active.entry.key)
                    },
                    hasNext = active.next != null,
                    autoPlayNext = autoplay,
                    nightModeEnabled = nightMode,
                    notice = (detailNotice.ifBlank { notice }).takeIf { it.isNotBlank() },
                    onNightModeChanged = {
                        settings.nightMode = it
                        nightMode = it
                    },
                    onProgress = { event, progress ->
                        sync.saveProgress(active.entry.item, progress.positionMs, progress.durationMs, event = when (event) {
                            PlaybackEvent.START -> SyncPlaybackEvent.START
                            PlaybackEvent.PAUSE -> SyncPlaybackEvent.PAUSE
                            PlaybackEvent.STOP -> SyncPlaybackEvent.STOP
                            PlaybackEvent.PROGRESS -> SyncPlaybackEvent.LOCAL
                        })
                    },
                    onNext = { active.next?.let { prepare(it, playlist = active.following, parent = active.parent) } },
                    onEpisode = { id ->
                        active.following.firstOrNull { it.key == id && it.key != active.entry.key }
                            ?.let { prepare(it, playlist = active.following, parent = active.parent) }
                    },
                    onClose = ::closePlayer
                )
            }
        }
    }
}

private suspend fun StreamService.restoreLibraryEntry(entry: TvEntry, metadata: TvMetadata): TvEntry? {
    if (entry.item.provider != "trakt") return entry
    val episode = entry.isEpisode()
    val title = if (episode) entry.item.seriesTitle.orEmpty() else entry.item.title
    if (title.isBlank()) return null
    val identity = entry.item.canonical
    val imdb = if (episode) identity?.showImdb else identity?.imdb
    val localized = metadata.localizedTitle(identity, episode)
    val terms = listOfNotNull(title, localized).map(String::trim).filter(String::isNotEmpty).distinct()
    val candidates = terms.flatMap { term ->
        val matches = catalog(null, term)
        if (entry.isMovie()) matches.movies.map(Movie::tvEntry) else matches.series.map(Series::tvEntry)
    }.distinctBy(TvEntry::id)
    val known = imdb?.let { id -> candidates.firstOrNull { it.imdb == id } }
    val normalizedTerms = terms.map(::tvNormalizedTitle)
    val candidate = known ?: candidates.filter { candidate ->
        tvNormalizedTitle(candidate.item.title) in normalizedTerms &&
            (imdb == null || candidate.imdb == null) &&
            (episode || entry.item.year.isBlank() || candidate.item.year == entry.item.year)
    }.singleOrNull() ?: return null
    val resolved = if (episode) episodes(candidate.id).singleOrNull {
        it.season == entry.item.season && it.number == entry.item.episode
    }?.tvEntry(candidate) ?: return null else candidate
    val enriched = metadata.enrich(resolved, candidate.takeIf { episode })
    val enrichedCanonical = enriched.item.canonical
    val entryCanonical = entry.item.canonical
    if (enrichedCanonical != null && entryCanonical != null &&
        !enrichedCanonical.matches(entryCanonical)) return null
    if (episode && enrichedCanonical == null && !episodeTitlesMatch(enriched.item.title, entry.item.title)) return null
    return enriched.copy(item = enriched.item.copy(canonical = enrichedCanonical ?: entryCanonical))
}

private suspend fun StreamService.playbackSources(id: MediaId): List<PlaybackSource> = try {
    val provider = sourceName(id)
    streams(id).mapIndexed { index, stream ->
        val label = listOf(provider, stream.label).filter(String::isNotBlank).distinct().joinToString(" · ")
        PlaybackSource("${id.provider}:${id.value}:$index", label, stream.url,
            mimeType = stream.mimeType, headers = stream.headers)
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}

private suspend fun StreamService.alternatives(entry: TvEntry): List<PlaybackSource> = supervisorScope {
    movieSources(Movie(entry.id, entry.item.title, entry.item.year, imdb = entry.imdb))
        .filter { it.id != entry.id }.take(4).map { candidate -> async { playbackSources(candidate.id) } }
        .awaitAll().flatten().distinctBy(PlaybackSource::url)
}

private fun List<TvEntry>.nextAfter(id: MediaId): TvEntry? {
    val index = indexOfFirst { it.id == id }
    return if (index >= 0) getOrNull(index + 1) else null
}
