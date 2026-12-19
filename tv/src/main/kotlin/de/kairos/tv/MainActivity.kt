package de.kairos.tv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import de.kairos.shared.catalog.ContinueWatchingEntry
import de.kairos.shared.catalog.ContinueWatchingPlanner
import de.kairos.shared.catalog.IntroDbClient
import de.kairos.shared.catalog.TmdbClient
import de.kairos.shared.model.*
import de.kairos.shared.player.NextEpisodePreloader
import de.kairos.shared.player.NextEpisodeResolver
import de.kairos.shared.player.NextEpisodeTarget
import de.kairos.shared.player.PlayerFormatters
import de.kairos.shared.storage.KairosPreferences
import de.kairos.shared.stream.KairosStreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = KairosPreferences(applicationContext, BuildConfig.DEV_TMDB_TOKEN)
        val sync = AndroidSyncRepository.get(applicationContext)
        val tmdb = TmdbClient(tokenProvider = prefs::effectiveTmdbToken)
        val resolver = KairosStreamResolver()
        val introDb = IntroDbClient()
        setContent {
            TvExperience(
                prefs = prefs,
                sync = sync,
                tmdb = tmdb,
                resolver = resolver,
                introDb = introDb
            )
        }
    }
}

private data class TvPlaybackSession(
    val sessionId: Int,
    val title: String,
    val libraryItem: LibraryItem,
    val sources: List<PlaybackSource>,
    val resume: LibraryProgress?,
    val details: TmdbDetails,
    val episode: TmdbEpisode?,
    val seasonEpisodes: List<TmdbEpisode>,
    val castPositionMs: Long? = null,
    val isCastSession: Boolean = false
)

private data class TvSourcePickerState(
    val title: String,
    val subtitle: String,
    val libraryItem: LibraryItem,
    val details: TmdbDetails,
    val episode: TmdbEpisode?,
    val seasonEpisodes: List<TmdbEpisode>,
    val fromStart: Boolean,
    val update: SourceResolutionUpdate
)

private data class CatalogBuckets(
    val recommendations: List<TmdbItem> = emptyList(),
    val popularMovies: List<TmdbItem> = emptyList(),
    val nowPlayingMovies: List<TmdbItem> = emptyList(),
    val topRatedMovies: List<TmdbItem> = emptyList(),
    val popularSeries: List<TmdbItem> = emptyList(),
    val onTheAirSeries: List<TmdbItem> = emptyList(),
    val topRatedSeries: List<TmdbItem> = emptyList(),
    val anime: List<TmdbItem> = emptyList(),
    val docs: List<TmdbItem> = emptyList()
)

private fun HomeSectionId.genreId(): Int? = when (this) {
    HomeSectionId.ACTION -> 28
    HomeSectionId.SCIFI -> 878
    HomeSectionId.COMEDY -> 35
    HomeSectionId.THRILLER -> 53
    HomeSectionId.HORROR -> 27
    HomeSectionId.DRAMA -> 18
    HomeSectionId.FAMILY -> 10751
    else -> null
}

@Composable
private fun MainActivity.TvExperience(
    prefs: KairosPreferences,
    sync: AndroidSyncRepository,
    tmdb: TmdbClient,
    resolver: KairosStreamResolver,
    introDb: IntroDbClient
) {
    val scope = rememberCoroutineScope()
    val settings by prefs.state.collectAsState()
    val library by sync.library.collectAsState()
    val traktConnected by sync.traktConnected.collectAsState()
    val allProviders = remember(resolver) { resolver.availableProviders() }
    val allProviderIds = remember(allProviders) { allProviders.map { it.id } }

    var showQrSetup by remember { mutableStateOf(false) }
    var tokenRefreshKey by remember { mutableIntStateOf(0) }

    // Einmalige TMDB-Token-Einrichtung bei Erststart (bequem per QR-Code oder Fernbedienung)
    if (!settings.hasEffectiveTmdbToken) {
        Box(Modifier.fillMaxSize()) {
            TvSetupScreen(
                onOpenQrSetup = { showQrSetup = true },
                onValidateAndSave = { candidate ->
                    val ok = tmdb.validateToken(candidate)
                    if (ok) {
                        prefs.saveTmdbToken(candidate)
                        tmdb.clearCache()
                    }
                    ok
                }
            )
            if (showQrSetup) {
                TvQrSetupDialog(
                    context = applicationContext,
                    prefs = prefs,
                    tmdb = tmdb,
                    sync = sync,
                    onCatalogUpdated = { showQrSetup = false },
                    onTokensChanged = { tokenRefreshKey++ },
                    onDismiss = { showQrSetup = false }
                )
            }
        }
        return
    }

    var section by rememberSaveable { mutableStateOf(TvSection.HOME) }
    var catalogVersion by remember { mutableIntStateOf(0) }
    var catalog by remember { mutableStateOf(CatalogBuckets()) }
    var genreBuckets by remember { mutableStateOf<Map<Int, List<TmdbItem>>>(emptyMap()) }
    var catalogLoading by remember { mutableStateOf(true) }
    var catalogError by remember { mutableStateOf("") }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<TmdbItem>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }

    var detailStack by remember { mutableStateOf<List<TvCardItem>>(emptyList()) }
    val activeCard = detailStack.lastOrNull()
    var activeDetails by remember { mutableStateOf<TmdbDetails?>(null) }
    var activeDetailsLogo by remember { mutableStateOf<String?>(null) }
    var detailsLoading by remember { mutableStateOf(false) }
    var selectedSeason by remember { mutableIntStateOf(1) }
    var seasonEpisodesMap by remember { mutableStateOf<Map<Int, List<TmdbEpisode>>>(emptyMap()) }
    var seasonLoading by remember { mutableStateOf(false) }

    var notice by remember { mutableStateOf("") }
    var detailNotice by remember { mutableStateOf("") }
    var resolveJob by remember { mutableStateOf<Job?>(null) }
    var sourcePicker by remember { mutableStateOf<TvSourcePickerState?>(null) }

    var playbackCounter by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf<TvPlaybackSession?>(null) }
    var segments by remember { mutableStateOf<List<PlaybackSegment>>(emptyList()) }
    var nextEpisodeTarget by remember { mutableStateOf<NextEpisodeTarget?>(null) }
    val nextEpisodePreloader = remember { NextEpisodePreloader() }
    val preloadedState by nextEpisodePreloader.state.collectAsState()

    DisposableEffect(nextEpisodePreloader) {
        onDispose { nextEpisodePreloader.clear() }
    }

    // Lokaler WLAN-Cast-Empfänger für direkte Übergabe von Kairos Mobile -> Kairos TV
    DisposableEffect(Unit) {
        val castServer = TvCastReceiverServer(applicationContext) { incoming ->
            runOnUiThread {
                resolveJob?.cancel()
                nextEpisodePreloader.cancel()
                nextEpisodeTarget = null
                sourcePicker = null
                showQrSetup = false
                detailNotice = ""
                notice = ""
                playbackCounter++
                segments = emptyList()
                val fullTitle = if (incoming.subtitle.isNotBlank()) {
                    "${incoming.title} · ${incoming.subtitle}"
                } else {
                    incoming.title
                }
                val syntheticDetails = TmdbDetails(
                    id = 0,
                    kind = MediaKind.MOVIE,
                    title = incoming.title
                )
                val syntheticItem = LibraryItem(
                    provider = "cast",
                    id = "cast:$playbackCounter",
                    title = incoming.title
                )
                playing = TvPlaybackSession(
                    sessionId = playbackCounter,
                    title = fullTitle,
                    libraryItem = syntheticItem,
                    sources = incoming.sources,
                    resume = null,
                    details = syntheticDetails,
                    episode = null,
                    seasonEpisodes = emptyList(),
                    castPositionMs = incoming.positionMs,
                    isCastSession = true
                )
            }
        }
        castServer.start()
        onDispose {
            castServer.stop()
        }
    }

    fun closePlayer() {
        resolveJob?.cancel()
        nextEpisodePreloader.cancel()
        nextEpisodeTarget = null
        playing = null
        segments = emptyList()
        detailNotice = ""
        notice = ""
    }

    fun launchPlayerWithSources(
        details: TmdbDetails,
        episode: TmdbEpisode?,
        seasonEpisodes: List<TmdbEpisode>,
        libraryItem: LibraryItem,
        sources: List<PlaybackSource>,
        fromStart: Boolean,
        initialSegments: List<PlaybackSegment> = emptyList()
    ) {
        val resume = if (fromStart) null else library.progressFor(libraryItem)?.takeIf { !it.seen }
        val playerTitle = if (episode != null) {
            val code = PlayerFormatters.episodeCode(episode.seasonNumber, episode.episodeNumber).orEmpty()
            "${details.title} · $code ${episode.name}"
        } else {
            details.title
        }
        playbackCounter++
        segments = initialSegments
        nextEpisodeTarget = null
        sourcePicker = null
        detailNotice = ""
        notice = ""
        playing = TvPlaybackSession(
            sessionId = playbackCounter,
            title = playerTitle,
            libraryItem = libraryItem,
            sources = sources,
            resume = resume,
            details = details,
            episode = episode,
            seasonEpisodes = seasonEpisodes
        )
    }

    fun runStreamResolution(
        details: TmdbDetails,
        episode: TmdbEpisode?,
        seasonEpisodes: List<TmdbEpisode>,
        fromStart: Boolean,
        openPickerImmediately: Boolean
    ) {
        resolveJob?.cancel()
        nextEpisodePreloader.cancel()
        val enabledIds = prefs.enabledProviderIds(allProviderIds)
        val libraryItem = episode?.toLibraryItem(details) ?: details.toLibraryItem()
        val subtitle = if (episode != null) {
            val code = PlayerFormatters.episodeCode(episode.seasonNumber, episode.episodeNumber).orEmpty()
            listOf(code, episode.name).filter(String::isNotBlank).joinToString(" · ")
        } else {
            details.year
        }

        val initialUpdate = SourceResolutionUpdate(
            sources = emptyList(),
            isLoading = true,
            checkedProviders = 0,
            totalProviders = enabledIds.size
        )

        if (openPickerImmediately) {
            detailNotice = ""
            sourcePicker = TvSourcePickerState(
                title = details.title,
                subtitle = subtitle,
                libraryItem = libraryItem,
                details = details,
                episode = episode,
                seasonEpisodes = seasonEpisodes,
                fromStart = fromStart,
                update = initialUpdate
            )
        } else {
            detailNotice = "Suche Stream-Quellen …"
        }

        val flow = if (episode != null) {
            resolver.resolveEpisode(
                seriesTitle = details.title,
                originalSeriesTitle = details.originalTitle,
                seriesYear = details.year,
                seriesImdbId = details.imdbId,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                enabledProviderIds = enabledIds
            )
        } else {
            resolver.resolveMovie(
                title = details.title,
                originalTitle = details.originalTitle,
                year = details.year,
                imdbId = details.imdbId,
                enabledProviderIds = enabledIds
            )
        }

        resolveJob = scope.launch {
            var startedSessionId: Int? = null
            var latestUpdate = initialUpdate
            try {
                flow.collect { update ->
                    latestUpdate = update
                    if (openPickerImmediately) {
                        sourcePicker = sourcePicker?.copy(update = update)
                    } else {
                        val playbackSources = update.sources.map(ResolvedMediaSource::toPlaybackSource)
                        if (startedSessionId == null && playbackSources.isNotEmpty()) {
                            launchPlayerWithSources(
                                details = details,
                                episode = episode,
                                seasonEpisodes = seasonEpisodes,
                                libraryItem = libraryItem,
                                sources = playbackSources,
                                fromStart = fromStart
                            )
                            startedSessionId = playbackCounter
                        } else if (startedSessionId != null && playbackSources.isNotEmpty()) {
                            playing?.takeIf { it.sessionId == startedSessionId }?.let { active ->
                                val merged = (active.sources + playbackSources).distinctBy(PlaybackSource::url)
                                playing = active.copy(sources = merged)
                            }
                        } else if (update.isLoading) {
                            detailNotice = "Prüfe Anbieter (${update.checkedProviders}/${update.totalProviders}) …"
                        }
                    }
                }
                // Wenn Direktstart keine Quelle fand: automatisch Quellen-Dialog mit Diagnose öffnen
                if (!openPickerImmediately && startedSessionId == null) {
                    detailNotice = ""
                    sourcePicker = TvSourcePickerState(
                        title = details.title,
                        subtitle = subtitle,
                        libraryItem = libraryItem,
                        details = details,
                        episode = episode,
                        seasonEpisodes = seasonEpisodes,
                        fromStart = fromStart,
                        update = latestUpdate.copy(isLoading = false)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (openPickerImmediately) {
                    sourcePicker = sourcePicker?.copy(update = latestUpdate.copy(isLoading = false))
                } else {
                    detailNotice = "Fehler bei der Quellensuche."
                }
            }
        }
    }

    fun startPlayback(
        details: TmdbDetails,
        episode: TmdbEpisode?,
        seasonEpisodes: List<TmdbEpisode>,
        fromStart: Boolean
    ) {
        val alwaysAsk = settings.sourceSelectionMode == SourceSelectionMode.ALWAYS_ASK
        runStreamResolution(
            details = details,
            episode = episode,
            seasonEpisodes = seasonEpisodes,
            fromStart = fromStart,
            openPickerImmediately = alwaysAsk
        )
    }

    fun syncSeasonSelectionIfDetailsMatch(seriesId: Int, target: NextEpisodeTarget) {
        if (activeDetails?.id == seriesId) {
            val seasonNumber = target.episode.seasonNumber
            if (target.seasonEpisodes.isNotEmpty()) {
                seasonEpisodesMap = seasonEpisodesMap + (seasonNumber to target.seasonEpisodes)
            }
            selectedSeason = seasonNumber
        }
    }

    fun playNextTarget(active: TvPlaybackSession, target: NextEpisodeTarget) {
        resolveJob?.cancel()
        resolveJob = scope.launch {
            val enabledIds = prefs.enabledProviderIds(allProviderIds)
            val nextLibraryItem = target.episode.toLibraryItem(active.details)
            var startedSessionId: Int? = null
            var pendingLateSources: List<PlaybackSource>? = null
            var pendingLateSegments: List<PlaybackSegment>? = null

            val onLateSources: (List<ResolvedMediaSource>) -> Unit = { lateResolved ->
                val latePlayback = lateResolved.map(ResolvedMediaSource::toPlaybackSource)
                if (latePlayback.isNotEmpty()) {
                    runOnUiThread {
                        val sid = startedSessionId
                        if (sid != null) {
                            playing?.takeIf { it.sessionId == sid }?.let { current ->
                                val merged = (current.sources + latePlayback).distinctBy(PlaybackSource::url)
                                playing = current.copy(sources = merged)
                            }
                        } else {
                            pendingLateSources = latePlayback
                        }
                    }
                }
            }
            val onLateSegments: (List<PlaybackSegment>) -> Unit = { lateSegments ->
                if (lateSegments.isNotEmpty()) {
                    runOnUiThread {
                        val sid = startedSessionId
                        if (sid != null) {
                            if (playing?.sessionId == sid) {
                                segments = lateSegments
                            }
                        } else {
                            pendingLateSegments = lateSegments
                        }
                    }
                }
            }

            if (nextEpisodePreloader.statusFor(active.details.id, target, enabledIds) == PreloadStatus.RESOLVING) {
                detailNotice = "Nächste Folge wird vorbereitet …"
            }

            val preloaded = nextEpisodePreloader.awaitReadyOrNull(
                seriesDetailsId = active.details.id,
                target = target,
                onLateSources = onLateSources,
                enabledProviderIds = enabledIds,
                onLateSegments = onLateSegments,
            )

            if (playing?.sessionId != active.sessionId) return@launch

            syncSeasonSelectionIfDetailsMatch(active.details.id, target)

            if (preloaded != null && preloaded.resolvedSources.isNotEmpty()) {
                val baseSources = preloaded.resolvedSources.map(ResolvedMediaSource::toPlaybackSource)
                val initialSources = (baseSources + pendingLateSources.orEmpty()).distinctBy(PlaybackSource::url)
                val initialSegments = pendingLateSegments?.takeIf { it.isNotEmpty() } ?: preloaded.segments
                launchPlayerWithSources(
                    details = active.details,
                    episode = target.episode,
                    seasonEpisodes = target.seasonEpisodes,
                    libraryItem = nextLibraryItem,
                    sources = initialSources,
                    fromStart = false,
                    initialSegments = initialSegments,
                )
                startedSessionId = playbackCounter
            } else {
                startPlayback(
                    details = active.details,
                    episode = target.episode,
                    seasonEpisodes = target.seasonEpisodes,
                    fromStart = false,
                )
            }
        }
    }

    val bucketPages = remember { mutableMapOf<String, Int>() }
    val loadingBuckets = remember { mutableSetOf<String>() }
    val exhaustedBuckets = remember { mutableSetOf<String>() }

    fun recommendationSeeds(): List<Pair<MediaKind, Int>> {
        val lib = sync.library.value
        val fromProgress = lib.progress
            .sortedByDescending { it.updatedAtMs }
            .mapNotNull { entry ->
                val isSeries = entry.item.mediaType == "series" || entry.item.mediaType == "episode"
                val id = if (isSeries) entry.item.canonical?.showTmdb ?: entry.item.canonical?.tmdb else entry.item.canonical?.tmdb
                id?.takeIf { it > 0 }?.let { (if (isSeries) MediaKind.SERIES else MediaKind.MOVIE) to it }
            }
        val fromWatchlist = lib.watchlist.mapNotNull { item ->
            val isSeries = item.mediaType == "series" || item.mediaType == "episode"
            val id = if (isSeries) item.canonical?.showTmdb ?: item.canonical?.tmdb else item.canonical?.tmdb
            id?.takeIf { it > 0 }?.let { (if (isSeries) MediaKind.SERIES else MediaKind.MOVIE) to it }
        }
        return (fromProgress + fromWatchlist).distinct().take(3)
    }

    fun loadMoreForShelf(shelfId: String) {
        val bucketKey = when (shelfId) {
            HomeSectionId.RECOMMENDATIONS.name -> "recommendations"
            HomeSectionId.POPULAR_MOVIES.name, "mov_pop" -> "popularMovies"
            HomeSectionId.NEW_MOVIES.name, "mov_new" -> "nowPlayingMovies"
            HomeSectionId.TOP_RATED_MOVIES.name, "mov_top" -> "topRatedMovies"
            HomeSectionId.POPULAR_SERIES.name, "ser_pop" -> "popularSeries"
            "ser_air" -> "onTheAirSeries"
            HomeSectionId.TOP_RATED_SERIES.name, "ser_top" -> "topRatedSeries"
            HomeSectionId.ANIME.name, "ser_anime" -> "anime"
            HomeSectionId.DOCS.name, "ser_docs" -> "docs"
            "mov_action", HomeSectionId.ACTION.name -> "genre:28"
            "mov_scifi", HomeSectionId.SCIFI.name -> "genre:878"
            HomeSectionId.COMEDY.name -> "genre:35"
            HomeSectionId.THRILLER.name -> "genre:53"
            HomeSectionId.HORROR.name -> "genre:27"
            HomeSectionId.DRAMA.name -> "genre:18"
            HomeSectionId.FAMILY.name -> "genre:10751"
            "search_mov", "search_ser" -> if (searchQuery.isNotBlank()) "search:$searchQuery" else return
            else -> return
        }
        if (bucketKey in loadingBuckets || bucketKey in exhaustedBuckets) return
        val nextPage = (bucketPages[bucketKey] ?: 1) + 1
        if (nextPage > 25) {
            exhaustedBuckets.add(bucketKey)
            return
        }
        loadingBuckets.add(bucketKey)
        scope.launch {
            try {
                val more: List<TmdbItem> = when {
                    bucketKey == "recommendations" -> tmdb.personalizedRecommendations(recommendationSeeds(), nextPage)
                    bucketKey == "popularMovies" -> tmdb.popularMovies(nextPage)
                    bucketKey == "nowPlayingMovies" -> tmdb.nowPlayingMovies(nextPage)
                    bucketKey == "topRatedMovies" -> tmdb.topRatedMovies(nextPage)
                    bucketKey == "popularSeries" -> tmdb.popularSeries(nextPage)
                    bucketKey == "onTheAirSeries" -> tmdb.onTheAirSeries(nextPage)
                    bucketKey == "topRatedSeries" -> tmdb.topRatedSeries(nextPage)
                    bucketKey == "anime" -> tmdb.animeCatalog(nextPage)
                    bucketKey == "docs" -> tmdb.documentariesCatalog(nextPage)
                    bucketKey.startsWith("genre:") -> {
                        val gid = bucketKey.removePrefix("genre:").toIntOrNull() ?: return@launch
                        tmdb.moviesByGenre(gid, nextPage)
                    }
                    bucketKey.startsWith("search:") -> {
                        val q = bucketKey.removePrefix("search:")
                        if (q != searchQuery) return@launch
                        tmdb.search(q, page = nextPage)
                    }
                    else -> emptyList()
                }
                if (more.isEmpty()) {
                    exhaustedBuckets.add(bucketKey)
                } else {
                    bucketPages[bucketKey] = nextPage
                    when {
                        bucketKey == "recommendations" -> catalog = catalog.copy(recommendations = (catalog.recommendations + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "popularMovies" -> catalog = catalog.copy(popularMovies = (catalog.popularMovies + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "nowPlayingMovies" -> catalog = catalog.copy(nowPlayingMovies = (catalog.nowPlayingMovies + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "topRatedMovies" -> catalog = catalog.copy(topRatedMovies = (catalog.topRatedMovies + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "popularSeries" -> catalog = catalog.copy(popularSeries = (catalog.popularSeries + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "onTheAirSeries" -> catalog = catalog.copy(onTheAirSeries = (catalog.onTheAirSeries + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "topRatedSeries" -> catalog = catalog.copy(topRatedSeries = (catalog.topRatedSeries + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "anime" -> catalog = catalog.copy(anime = (catalog.anime + more).distinctBy(TmdbItem::stableKey))
                        bucketKey == "docs" -> catalog = catalog.copy(docs = (catalog.docs + more).distinctBy(TmdbItem::stableKey))
                        bucketKey.startsWith("genre:") -> {
                            val gid = bucketKey.removePrefix("genre:").toIntOrNull()
                            if (gid != null) {
                                val merged = (genreBuckets[gid].orEmpty() + more).distinctBy(TmdbItem::stableKey)
                                genreBuckets = genreBuckets + (gid to merged)
                            }
                        }
                        bucketKey.startsWith("search:") && bucketKey.removePrefix("search:") == searchQuery -> {
                            searchResults = (searchResults + more).distinctBy(TmdbItem::stableKey)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Bei temporärem Fehler bleibt weiterer Scroll-Versuch möglich
            } finally {
                loadingBuckets.remove(bucketKey)
            }
        }
    }

    // 1. Haupt-TMDB-Katalog laden
    LaunchedEffect(catalogVersion) {
        catalogLoading = true
        catalogError = ""
        bucketPages.clear()
        exhaustedBuckets.clear()
        try {
            supervisorScope {
                val recs = async { runCatching { tmdb.personalizedRecommendations(recommendationSeeds()) }.getOrDefault(emptyList()) }
                val popMovies = async { runCatching { tmdb.popularMovies() }.getOrDefault(emptyList()) }
                val newMovies = async { runCatching { tmdb.nowPlayingMovies() }.getOrDefault(emptyList()) }
                val topMovies = async { runCatching { tmdb.topRatedMovies() }.getOrDefault(emptyList()) }
                val popSeries = async { runCatching { tmdb.popularSeries() }.getOrDefault(emptyList()) }
                val airSeries = async { runCatching { tmdb.onTheAirSeries() }.getOrDefault(emptyList()) }
                val topSeries = async { runCatching { tmdb.topRatedSeries() }.getOrDefault(emptyList()) }
                val anime = async { runCatching { tmdb.animeCatalog() }.getOrDefault(emptyList()) }
                val docs = async { runCatching { tmdb.documentariesCatalog() }.getOrDefault(emptyList()) }

                val loaded = CatalogBuckets(
                    recommendations = recs.await(),
                    popularMovies = popMovies.await(),
                    nowPlayingMovies = newMovies.await(),
                    topRatedMovies = topMovies.await(),
                    popularSeries = popSeries.await(),
                    onTheAirSeries = airSeries.await(),
                    topRatedSeries = topSeries.await(),
                    anime = anime.await(),
                    docs = docs.await()
                )
                catalog = loaded
                if (loaded.popularMovies.isEmpty() && loaded.popularSeries.isEmpty()) {
                    catalogError = "TMDB-Katalog konnte nicht geladen werden. Token oder Internetverbindung prüfen."
                }
            }
        } finally {
            catalogLoading = false
        }
    }

    // 2. Aktivierte Genre-Kategorien dynamisch nachladen (inkl. Action & Sci-Fi für Filme-Tab)
    val neededGenreIds = remember(settings.homeSectionOrder, settings.hiddenHomeSections) {
        val homeGenres = settings.homeSectionOrder
            .filter { it !in settings.hiddenHomeSections }
            .mapNotNull(HomeSectionId::genreId)
        (homeGenres + listOf(28, 878)).distinct()
    }
    LaunchedEffect(neededGenreIds, catalogVersion) {
        val missing = neededGenreIds.filter { it !in genreBuckets }
        if (missing.isEmpty()) return@LaunchedEffect
        supervisorScope {
            val fetched = missing.map { gid ->
                async { gid to runCatching { tmdb.moviesByGenre(gid) }.getOrDefault(emptyList()) }
            }.map { it.await() }.toMap()
            genreBuckets = genreBuckets + fetched
        }
    }

    // 3. Trakt beim Start aktualisieren
    LaunchedEffect(traktConnected) {
        if (traktConnected) {
            runCatching { sync.refreshTrakt() }
        }
    }

    // 4. TMDB-Suche
    LaunchedEffect(searchQuery) {
        if (searchQuery.isBlank()) {
            searchResults = emptyList()
            return@LaunchedEffect
        }
        bucketPages.remove("search:$searchQuery")
        exhaustedBuckets.remove("search:$searchQuery")
        searchLoading = true
        try {
            searchResults = runCatching { tmdb.search(searchQuery) }.getOrDefault(emptyList())
        } finally {
            searchLoading = false
        }
    }

    // 5. Details, ClearLogo & Staffeln laden, sobald sich der oberste Detail-Eintrag ändert
    LaunchedEffect(activeCard?.key) {
        val card = activeCard
        if (card == null) {
            activeDetails = null
            activeDetailsLogo = null
            seasonEpisodesMap = emptyMap()
            detailNotice = ""
            return@LaunchedEffect
        }
        activeDetails = null
        activeDetailsLogo = null
        seasonEpisodesMap = emptyMap()
        detailNotice = ""
        detailsLoading = true
        try {
            val resolvedId = card.tmdbId ?: run {
                val found = runCatching { tmdb.search(card.title, card.kind) }.getOrDefault(emptyList())
                found.firstOrNull()?.id
            }
            if (resolvedId == null) {
                detailNotice = "Kein TMDB-Eintrag für „${card.title}“ gefunden."
                return@LaunchedEffect
            }
            val (loaded, logo) = supervisorScope {
                val detailsJob = async { tmdb.details(card.kind, resolvedId) }
                val logoJob = async { runCatching { tmdb.logoUrl(card.kind, resolvedId) }.getOrNull() }
                detailsJob.await() to logoJob.await()
            }
            activeDetails = loaded
            activeDetailsLogo = logo
            if (loaded.kind == MediaKind.SERIES && loaded.seasons.isNotEmpty()) {
                val defaultSeason = card.seasonNumber
                    ?.takeIf { sn -> loaded.seasons.any { it.seasonNumber == sn } }
                    ?: loaded.seasons.firstOrNull { it.seasonNumber > 0 }?.seasonNumber
                    ?: loaded.seasons.first().seasonNumber
                selectedSeason = defaultSeason
                seasonLoading = true
                val eps = runCatching { tmdb.seasonEpisodes(loaded.id, defaultSeason) }.getOrDefault(emptyList())
                seasonEpisodesMap = mapOf(defaultSeason to eps)
                seasonLoading = false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            detailNotice = "Details konnten nicht geladen werden."
        } finally {
            detailsLoading = false
            seasonLoading = false
        }
    }

    // 6. IntroDB-Segmente & nächste Episode (inkl. automatischem Staffelwechsel) für laufende Episoden laden
    LaunchedEffect(playing?.sessionId) {
        val active = playing ?: run {
            nextEpisodeTarget = null
            return@LaunchedEffect
        }
        val ep = active.episode
        if (ep == null || active.isCastSession || active.details.id <= 0) {
            nextEpisodeTarget = null
            return@LaunchedEffect
        }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        supervisorScope {
            if (segments.isEmpty()) {
                launch {
                    val fetched = runCatching {
                        introDb.fetchSegments(active.details.id, ep.seasonNumber, ep.episodeNumber)
                    }.getOrDefault(emptyList())
                    if (playing?.sessionId == active.sessionId && fetched.isNotEmpty()) {
                        segments = fetched
                    }
                }
            }
            launch {
                val resolved = NextEpisodeResolver.resolveNext(
                    seriesDetails = active.details,
                    currentEpisode = ep,
                    currentSeasonEpisodes = active.seasonEpisodes,
                    fetchSeasonEpisodes = { showId, seasonNum ->
                        tmdb.seasonEpisodes(showId, seasonNum)
                    },
                    todayIsoDate = today,
                )
                if (playing?.sessionId == active.sessionId) {
                    nextEpisodeTarget = resolved
                }
            }
        }
    }

    // Hilfsfunktion: LibraryProgress -> TvCardItem
    fun progressToCard(record: LibraryProgress, prefix: String): TvCardItem {
        val item = record.item
        val isEpisode = item.mediaType == "episode"
        val kind = if (isEpisode || item.mediaType == "series") MediaKind.SERIES else MediaKind.MOVIE
        val tmdbId = if (isEpisode) item.canonical?.showTmdb else item.canonical?.tmdb
        val displayTitle = if (isEpisode && !item.seriesTitle.isNullOrBlank()) item.seriesTitle!! else item.title
        val epCode = PlayerFormatters.episodeCode(item.season, item.episode)
        val remaining = if (!record.seen) PlayerFormatters.remainingMinutes(record.positionMs, record.durationMs) else null
        val sub = listOfNotNull(
            epCode,
            if (isEpisode && item.title.isNotBlank()) item.title else null,
            if (remaining != null) "noch $remaining Min." else if (record.seen) "Gesehen" else null
        ).joinToString(" · ")
        return TvCardItem(
            key = "$prefix:${item.provider}:${item.id}",
            tmdbId = tmdbId,
            kind = kind,
            title = displayTitle,
            year = item.year,
            posterUrl = item.artwork,
            backdropUrl = item.artwork,
            subtitle = sub.ifBlank { item.year },
            progress = if (!record.seen && record.progressPercent > 0.5) (record.progressPercent / 100.0).toFloat() else null,
            seen = record.seen,
            libraryItem = item,
            seasonNumber = item.season,
            episodeNumber = item.episode,
            resumeDirect = true
        )
    }

    fun watchlistToCard(item: LibraryItem): TvCardItem {
        val kind = if (item.mediaType == "series" || item.mediaType == "episode") MediaKind.SERIES else MediaKind.MOVIE
        val tmdbId = item.canonical?.tmdb ?: item.canonical?.showTmdb
        return TvCardItem(
            key = "wl:${item.provider}:${item.id}",
            tmdbId = tmdbId,
            kind = kind,
            title = item.title,
            year = item.year,
            posterUrl = item.artwork,
            backdropUrl = item.artwork,
            subtitle = item.year.takeIf(String::isNotBlank),
            libraryItem = item
        )
    }

    fun decorateItems(items: List<TmdbItem>): List<TvCardItem> = items.map { item ->
        val prog = library.progressFor(item.toLibraryItem())
        item.toTvCard(
            progress = prog?.takeIf { !it.seen && it.progressPercent > 0.5 }?.let { (it.progressPercent / 100.0).toFloat() },
            seen = prog?.seen == true
        )
    }

    var continueWatchingEntries by remember { mutableStateOf<List<ContinueWatchingEntry>>(emptyList()) }
    LaunchedEffect(library.progress, catalogVersion) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        continueWatchingEntries = ContinueWatchingPlanner.resolve(
            allProgress = library.progress,
            fetchDetails = { kind, id -> runCatching { tmdb.details(kind, id) }.getOrNull() },
            fetchSeasonEpisodes = { tvId, season ->
                runCatching { tmdb.seasonEpisodes(tvId, season) }.getOrDefault(emptyList())
            },
            todayIsoDate = today
        )
    }

    fun continueEntryToCard(entry: ContinueWatchingEntry, prefix: String): TvCardItem {
        val base = progressToCard(entry.progress, prefix)
        if (!entry.isNextEpisode) return base
        val item = entry.progress.item
        val epCode = PlayerFormatters.episodeCode(item.season, item.episode)
        val sub = listOfNotNull(
            epCode,
            item.title.takeIf(String::isNotBlank),
            "Nächste Folge"
        ).joinToString(" · ")
        return base.copy(
            subtitle = sub.ifBlank { "Nächste Folge" },
            progress = null,
            seen = false
        )
    }

    val continueWatchingCards = remember(continueWatchingEntries) {
        continueWatchingEntries.map { continueEntryToCard(it, "cw") }
    }
    val movieContinueCards = remember(continueWatchingEntries) {
        continueWatchingEntries
            .filter { it.matchesFilter(filterKind = MediaKind.MOVIE) }
            .map { continueEntryToCard(it, "cw_mov") }
    }
    val seriesContinueCards = remember(continueWatchingEntries) {
        continueWatchingEntries
            .filter { it.matchesFilter(filterKind = MediaKind.SERIES) }
            .map { continueEntryToCard(it, "cw_ser") }
    }
    val seenHistoryCards = remember(library.progress) {
        library.progress
            .filter { it.seen }
            .sortedByDescending { it.updatedAtMs }
            .take(24)
            .map { progressToCard(it, "seen") }
    }
    val watchlistCards = remember(library.watchlist) {
        library.watchlist.map(::watchlistToCard)
    }

    fun shelfForHomeSection(id: HomeSectionId): TvShelf? {
        val title = id.tvLabel()
        return when (id) {
            HomeSectionId.CONTINUE_WATCHING ->
                if (continueWatchingCards.isNotEmpty()) TvShelf(id.name, title, continueWatchingCards, wide = true) else null
            HomeSectionId.RECOMMENDATIONS -> TvShelf(id.name, title, decorateItems(catalog.recommendations))
            HomeSectionId.POPULAR_MOVIES -> TvShelf(id.name, title, decorateItems(catalog.popularMovies))
            HomeSectionId.NEW_MOVIES -> TvShelf(id.name, title, decorateItems(catalog.nowPlayingMovies))
            HomeSectionId.POPULAR_SERIES -> TvShelf(id.name, title, decorateItems(catalog.popularSeries))
            HomeSectionId.ANIME -> TvShelf(id.name, title, decorateItems(catalog.anime))
            HomeSectionId.DOCS -> TvShelf(id.name, title, decorateItems(catalog.docs))
            HomeSectionId.TOP_RATED_MOVIES -> TvShelf(id.name, title, decorateItems(catalog.topRatedMovies))
            HomeSectionId.TOP_RATED_SERIES -> TvShelf(id.name, title, decorateItems(catalog.topRatedSeries))
            HomeSectionId.ACTION, HomeSectionId.SCIFI, HomeSectionId.COMEDY,
            HomeSectionId.THRILLER, HomeSectionId.HORROR, HomeSectionId.DRAMA,
            HomeSectionId.FAMILY -> {
                val items = id.genreId()?.let(genreBuckets::get).orEmpty()
                TvShelf(id.name, title, decorateItems(items))
            }
        }
    }

    val shelves = when (section) {
        TvSection.HOME -> settings.homeSectionOrder
            .filter { it !in settings.hiddenHomeSections }
            .mapNotNull(::shelfForHomeSection)
        TvSection.MOVIES -> buildList {
            if (movieContinueCards.isNotEmpty()) {
                add(TvShelf("mov_cw", "Weiterschauen", movieContinueCards, wide = true))
            }
            add(TvShelf("mov_pop", "Beliebte Filme", decorateItems(catalog.popularMovies)))
            add(TvShelf("mov_new", "Neu im Kino", decorateItems(catalog.nowPlayingMovies)))
            add(TvShelf("mov_top", "Bestbewertete Filme", decorateItems(catalog.topRatedMovies)))
            add(TvShelf("mov_action", "Action", decorateItems(genreBuckets[28].orEmpty())))
            add(TvShelf("mov_scifi", "Sci-Fi", decorateItems(genreBuckets[878].orEmpty())))
        }
        TvSection.SERIES -> buildList {
            if (seriesContinueCards.isNotEmpty()) {
                add(TvShelf("ser_cw", "Weiterschauen", seriesContinueCards, wide = true))
            }
            add(TvShelf("ser_pop", "Beliebte Serien", decorateItems(catalog.popularSeries)))
            add(TvShelf("ser_air", "Aktuell laufend", decorateItems(catalog.onTheAirSeries)))
            add(TvShelf("ser_top", "Bestbewertete Serien", decorateItems(catalog.topRatedSeries)))
            add(TvShelf("ser_anime", "Anime", decorateItems(catalog.anime)))
            add(TvShelf("ser_docs", "Dokumentationen", decorateItems(catalog.docs)))
        }
        TvSection.SEARCH -> listOf(
            TvShelf("search_mov", "Filme", decorateItems(searchResults.filter { it.kind == MediaKind.MOVIE })),
            TvShelf("search_ser", "Serien", decorateItems(searchResults.filter { it.kind == MediaKind.SERIES }))
        )
        TvSection.LIBRARY -> buildList {
            if (continueWatchingCards.isNotEmpty()) {
                add(TvShelf("lib_cw", "Weiterschauen", continueWatchingCards, wide = true))
            }
            add(TvShelf("lib_wl", "Meine Merkliste", watchlistCards, wide = false))
            add(TvShelf("lib_seen", "Zuletzt gesehen", seenHistoryCards, wide = true))
        }
        TvSection.SETTINGS -> emptyList()
    }

    val browseStatus = when {
        notice.isNotBlank() -> notice
        section == TvSection.SEARCH && searchLoading -> "Suche auf TMDB läuft …"
        section == TvSection.SEARCH && searchQuery.isNotBlank() && shelves.all { it.entries.isEmpty() } ->
            "Keine Treffer für „$searchQuery“."
        section == TvSection.LIBRARY && shelves.all { it.entries.isEmpty() } ->
            "Deine Bibliothek ist noch leer. Füge Filme oder Serien auf deine Merkliste hinzu oder verbinde Trakt."
        section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && catalogLoading ->
            "TMDB-Katalog wird geladen …"
        section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && catalogError.isNotBlank() ->
            catalogError
        else -> ""
    }

    BackHandler(enabled = showQrSetup || sourcePicker != null || playing != null || detailStack.isNotEmpty() || section != TvSection.HOME) {
        when {
            showQrSetup -> showQrSetup = false
            sourcePicker != null -> {
                resolveJob?.cancel()
                sourcePicker = null
            }
            playing != null -> closePlayer()
            detailStack.isNotEmpty() -> {
                resolveJob?.cancel()
                detailStack = detailStack.dropLast(1)
                detailNotice = ""
            }
            else -> {
                section = TvSection.HOME
                notice = ""
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        TvBrowse(
            uiStyle = settings.tvUiStyle,
            section = section,
            shelves = shelves,
            status = browseStatus,
            visible = !showQrSetup && detailStack.isEmpty() && playing == null && sourcePicker == null,
            recentSearches = settings.recentSearches,
            resolveLogo = { kind, id -> tmdb.logoUrl(kind, id) },
            onSection = { destination ->
                resolveJob?.cancel()
                notice = ""
                section = destination
            },
            onSearch = { term ->
                searchQuery = term
                prefs.addRecentSearch(term)
            },
            onClearRecentSearches = prefs::clearRecentSearches,
            onEntry = { card ->
                resolveJob?.cancel()
                detailStack = listOf(card)
            },
            onQuickPlay = { card ->
                resolveJob?.cancel()
                detailStack = listOf(card)
                val id = card.tmdbId
                if (id != null && card.kind == MediaKind.MOVIE) {
                    scope.launch {
                        val loaded = runCatching { tmdb.details(card.kind, id) }.getOrNull()
                        if (loaded != null) {
                            startPlayback(loaded, episode = null, seasonEpisodes = emptyList(), fromStart = false)
                        }
                    }
                }
            },
            onLoadMoreShelf = ::loadMoreForShelf,
            settings = { modifier, entryFocus, navBackFocus, isTopNav ->
                TvPreferences(
                    modifier = modifier,
                    entryFocus = entryFocus,
                    navBackFocus = navBackFocus,
                    isTopNav = isTopNav,
                    sync = sync,
                    prefs = prefs,
                    settings = settings,
                    tmdb = tmdb,
                    providers = allProviders,
                    tokenRefreshKey = tokenRefreshKey,
                    onOpenQrSetup = { showQrSetup = true },
                    onCatalogInvalidated = {
                        genreBuckets = emptyMap()
                        catalogVersion++
                    }
                )
            }
        )

        activeCard?.let { card ->
            TvDetailsScreen(
                uiStyle = settings.tvUiStyle,
                fallbackCard = card,
                details = activeDetails,
                logoUrl = activeDetailsLogo,
                loadingDetails = detailsLoading,
                episodes = seasonEpisodesMap[selectedSeason].orEmpty(),
                selectedSeason = selectedSeason,
                loadingSeason = seasonLoading,
                library = library,
                notice = detailNotice,
                visible = playing == null && sourcePicker == null,
                onSelectSeason = { seasonNum ->
                    selectedSeason = seasonNum
                    val details = activeDetails ?: return@TvDetailsScreen
                    if (seasonNum !in seasonEpisodesMap) {
                        scope.launch {
                            seasonLoading = true
                            val eps = runCatching { tmdb.seasonEpisodes(details.id, seasonNum) }.getOrDefault(emptyList())
                            seasonEpisodesMap = seasonEpisodesMap + (seasonNum to eps)
                            seasonLoading = false
                        }
                    }
                },
                onPlayMovie = { details, fromStart ->
                    startPlayback(details, episode = null, seasonEpisodes = emptyList(), fromStart = fromStart)
                },
                onPickMovieSources = { details ->
                    runStreamResolution(
                        details = details,
                        episode = null,
                        seasonEpisodes = emptyList(),
                        fromStart = false,
                        openPickerImmediately = true
                    )
                },
                onPlayEpisode = { details, episode, eps, fromStart ->
                    startPlayback(details, episode = episode, seasonEpisodes = eps, fromStart = fromStart)
                },
                onPickEpisodeSources = { details, episode, eps ->
                    runStreamResolution(
                        details = details,
                        episode = episode,
                        seasonEpisodes = eps,
                        fromStart = false,
                        openPickerImmediately = true
                    )
                },
                onWatchTrailer = { trailer ->
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailer.watchUrl)))
                    }.onFailure {
                        detailNotice = "Kein YouTube-Player auf diesem Gerät gefunden."
                    }
                },
                onToggleWatchlist = { item -> sync.toggleWatchlist(item) },
                onRemoveProgress = { item -> sync.removeProgress(item) },
                onOpenSimilar = { similarItem ->
                    resolveJob?.cancel()
                    detailStack = detailStack + similarItem.toTvCard()
                },
                onBack = {
                    resolveJob?.cancel()
                    detailStack = detailStack.dropLast(1)
                    detailNotice = ""
                }
            )
        }

        sourcePicker?.let { picker ->
            TvSourcePickerDialog(
                title = picker.title,
                subtitle = picker.subtitle,
                update = picker.update,
                onSelect = { chosen ->
                    resolveJob?.cancel()
                    val ordered = (listOf(chosen) + picker.update.sources.filter { it.id != chosen.id })
                        .map(ResolvedMediaSource::toPlaybackSource)
                    launchPlayerWithSources(
                        details = picker.details,
                        episode = picker.episode,
                        seasonEpisodes = picker.seasonEpisodes,
                        libraryItem = picker.libraryItem,
                        sources = ordered,
                        fromStart = picker.fromStart
                    )
                },
                onRetry = {
                    runStreamResolution(
                        details = picker.details,
                        episode = picker.episode,
                        seasonEpisodes = picker.seasonEpisodes,
                        fromStart = picker.fromStart,
                        openPickerImmediately = true
                    )
                },
                onDismiss = {
                    resolveJob?.cancel()
                    sourcePicker = null
                }
            )
        }

        playing?.let { active ->
            val enabledProviderIds = remember(allProviderIds, settings.disabledProviderIds) {
                prefs.enabledProviderIds(allProviderIds)
            }
            val currentNextTarget = nextEpisodeTarget?.takeIf {
                !active.isCastSession && active.episode != null
            }
            val preloadStatus = remember(currentNextTarget, preloadedState, active.details.id, enabledProviderIds) {
                if (currentNextTarget == null) {
                    PreloadStatus.IDLE
                } else {
                    nextEpisodePreloader.statusFor(
                        seriesDetailsId = active.details.id,
                        target = currentNextTarget,
                        enabledProviderIds = enabledProviderIds,
                    )
                }
            }
            val upNextInfo = remember(
                currentNextTarget,
                preloadStatus,
                active.details.backdropUrl,
                active.details.posterUrl,
            ) {
                currentNextTarget?.toUpNextInfo(
                    preloadStatus = preloadStatus,
                    fallbackArtworkUrl = active.details.backdropUrl ?: active.details.posterUrl,
                )
            }

            key(active.sessionId) {
                KairosPlayer(
                    title = active.title,
                    sources = active.sources,
                    initialPositionMs = active.castPositionMs ?: active.resume?.positionMs ?: 0L,
                    initialProgressFraction = if (active.castPositionMs != null) null else active.resume
                        ?.takeIf { it.durationMs <= 0L }
                        ?.let { (it.progressPercent / 100.0).toFloat() },
                    segments = segments,
                    episodes = active.seasonEpisodes.map { ep ->
                        val code = PlayerFormatters.episodeCode(ep.seasonNumber, ep.episodeNumber).orEmpty()
                        val isCurrent = active.episode?.seasonNumber == ep.seasonNumber &&
                            active.episode.episodeNumber == ep.episodeNumber
                        PlaybackEpisode(
                            id = "${ep.seasonNumber}:${ep.episodeNumber}",
                            title = "$code  ${ep.name}",
                            active = isCurrent
                        )
                    },
                    hasNext = currentNextTarget != null,
                    upNextInfo = upNextInfo,
                    autoPlayNext = settings.autoPlayNext,
                    nightModeEnabled = settings.nightMode,
                    playbackSpeed = settings.playbackSpeed,
                    notice = detailNotice.takeIf(String::isNotBlank),
                    onNightModeChanged = prefs::setNightMode,
                    onPlaybackSpeedChanged = prefs::setPlaybackSpeed,
                    onPrepareNextEpisode = {
                        val target = currentNextTarget
                        if (target != null && !active.isCastSession) {
                            nextEpisodePreloader.prepare(
                                seriesDetails = active.details,
                                target = target,
                                enabledProviderIds = enabledProviderIds,
                                resolver = resolver,
                                introDb = introDb,
                                scope = scope,
                            )
                        }
                    },
                    onProgress = { event, progress ->
                        if (!active.isCastSession) {
                            sync.saveProgress(
                                item = active.libraryItem,
                                positionMs = progress.positionMs,
                                durationMs = progress.durationMs,
                                event = when (event) {
                                    PlaybackEvent.START -> SyncPlaybackEvent.START
                                    PlaybackEvent.PAUSE -> SyncPlaybackEvent.PAUSE
                                    PlaybackEvent.STOP -> SyncPlaybackEvent.STOP
                                    PlaybackEvent.PROGRESS -> SyncPlaybackEvent.LOCAL
                                }
                            )
                        }
                    },
                    onNext = {
                        currentNextTarget?.let { target ->
                            playNextTarget(active, target)
                        }
                    },
                    onEpisode = { epKey ->
                        val target = active.seasonEpisodes.firstOrNull {
                            "${it.seasonNumber}:${it.episodeNumber}" == epKey
                        }
                        if (target != null && target != active.episode) {
                            nextEpisodePreloader.cancel()
                            startPlayback(active.details, target, active.seasonEpisodes, fromStart = false)
                        }
                    },
                    onClose = ::closePlayer
                )
            }
        }

        if (showQrSetup) {
            TvQrSetupDialog(
                context = applicationContext,
                prefs = prefs,
                tmdb = tmdb,
                sync = sync,
                onCatalogUpdated = {
                    genreBuckets = emptyMap()
                    catalogVersion++
                },
                onTokensChanged = {
                    tokenRefreshKey++
                },
                onDismiss = { showQrSetup = false }
            )
        }
    }
}
