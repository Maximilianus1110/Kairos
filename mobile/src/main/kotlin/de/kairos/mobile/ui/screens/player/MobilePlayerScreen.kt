@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package de.kairos.mobile.ui.screens.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.MobilePlaybackRequest
import de.kairos.mobile.R
import de.kairos.mobile.cast.CastMediaPayload
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.player.NextEpisodePreloader
import de.kairos.shared.player.NextEpisodeResolver
import de.kairos.shared.player.NextEpisodeTarget
import de.kairos.tv.KairosNetworkConfig
import de.kairos.tv.PlaybackEvent
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PlaybackSource
import de.kairos.tv.PreloadStatus
import de.kairos.tv.SyncPlaybackEvent
import de.kairos.tv.TraktMediaKind
import de.kairos.tv.findActiveSegment
import de.kairos.tv.nextPlaybackSource
import de.kairos.tv.resolveUpNextTriggerMs
import de.kairos.tv.shouldStartNextEpisodePreload
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlayerGestureZone { NONE, BRIGHTNESS, VOLUME }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatEpisodeCode(episode: TmdbEpisode): String =
    "S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')}"

private fun todayIsoDate(): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

private val PlaybackSpeedOptions: List<Pair<Float, String>> = listOf(
    0.5f to "0,5×",
    0.75f to "0,75×",
    0.95f to "0,95× (Kino-Tempo)",
    1.0f to "1,0× (Normal)",
    1.25f to "1,25×",
    1.5f to "1,5×",
    1.75f to "1,75×",
    2.0f to "2,0×"
)

/**
 * Vollbild-Media3-Videoplayer für Android Mobile mit Auto-Failover, Offline-Download-Wiedergabe,
 * Touch-Gesten (Doppeltipp ±10s, vertikal Helligkeit/Lautstärke), Landscape/Portrait-Toggle,
 * Intro/Recap-Skip & Abspannerkennung (TheIntroDB), DSP-Nachtmodus, UpNext inkl. automatischem
 * Staffelwechsel sowie Hintergrundvorbereitung und Picture-in-Picture (PiP).
 */
@Composable
fun MobilePlayerScreen(
    container: KairosAppContainer,
    request: MobilePlaybackRequest,
    inPipMode: Boolean,
    onEnterPip: () -> Unit,
    onPlayingChanged: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val settings by container.preferences.state.collectAsStateWithLifecycle()
    val castState by container.castManager.state.collectAsStateWithLifecycle()
    val downloadEntries by container.downloads.entries.collectAsStateWithLifecycle()
    val liveRequest by container.playback.collectAsStateWithLifecycle()
    val activeRequest = liveRequest?.takeIf { it.sessionId == request.sessionId } ?: request
    val currentSources by rememberUpdatedState(activeRequest.sources)

    var landscapePreferred by remember { mutableStateOf(true) }

    // Immersive System-Bars + Landscape-Start
    DisposableEffect(activity, landscapePreferred) {
        val window = activity?.window
        if (activity != null) {
            activity.requestedOrientation = if (landscapePreferred) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
        }
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (activity != null) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    val nightModeProcessor = remember {
        NightModeAudioProcessor(initialEnabled = container.preferences.state.value.nightMode)
    }

    val player = remember(context, nightModeProcessor) {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(nightModeProcessor))
                .build()
        }
        ExoPlayer.Builder(context, renderersFactory).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage("de")
                .build()
        }
    }

    val preloader = remember { NextEpisodePreloader() }
    val preloadState by preloader.state.collectAsStateWithLifecycle()
    var episodeResolveJob by remember { mutableStateOf<Job?>(null) }

    var selectedSource by remember(activeRequest.sessionId) { mutableStateOf<PlaybackSource?>(null) }
    var failedIds by remember(activeRequest.sessionId) { mutableStateOf(emptySet<String>()) }
    var isOfflinePlayback by remember(activeRequest.sessionId) {
        mutableStateOf(activeRequest.offlineDownloadId != null)
    }
    var requestedPositionMs by remember(activeRequest.sessionId) {
        mutableLongStateOf(activeRequest.initialPositionMs.coerceAtLeast(0L))
    }
    var resumeFraction by remember(activeRequest.sessionId) {
        mutableStateOf(
            activeRequest.initialProgressFraction?.takeIf { activeRequest.initialPositionMs <= 0L && it > 0f && it < 1f }
        )
    }
    var positionMs by remember(activeRequest.sessionId) {
        mutableLongStateOf(activeRequest.initialPositionMs.coerceAtLeast(0L))
    }
    var durationMs by remember(activeRequest.sessionId) { mutableLongStateOf(0L) }
    var isPlaying by remember(activeRequest.sessionId) { mutableStateOf(false) }
    var ready by remember(activeRequest.sessionId) { mutableStateOf(false) }
    var buffering by remember(activeRequest.sessionId) { mutableStateOf(true) }
    var ended by remember(activeRequest.sessionId) { mutableStateOf(false) }
    var errorMessage by remember(activeRequest.sessionId) { mutableStateOf<String?>(null) }
    var tracks by remember(activeRequest.sessionId) { mutableStateOf(Tracks.EMPTY) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf<MobilePlayerSheet?>(null) }
    var segments by remember(activeRequest.sessionId) { mutableStateOf(activeRequest.initialSegments) }
    var nextTarget by remember(activeRequest.sessionId) { mutableStateOf<NextEpisodeTarget?>(null) }
    var preloadTriggered by remember(activeRequest.sessionId) { mutableStateOf(false) }
    var upNextDismissed by remember(activeRequest.sessionId) { mutableStateOf(false) }
    var upNextCountdownSec by remember(activeRequest.sessionId) { mutableIntStateOf(0) }
    var upNextCountdownTotalSec by remember(activeRequest.sessionId) { mutableIntStateOf(15) }
    var loadingEpisode by remember { mutableStateOf(false) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var nightModeFeedback by remember { mutableStateOf<String?>(null) }
    var gestureHud by remember { mutableStateOf<GestureHudFeedback?>(null) }

    val nextOfflineEntry = remember(nextTarget, activeRequest.seriesDetails?.id, downloadEntries) {
        val seriesId = activeRequest.seriesDetails?.id ?: return@remember null
        val ep = nextTarget?.episode ?: return@remember null
        container.downloads.findCompletedDownload(
            mediaKind = MediaKind.SERIES,
            tmdbId = seriesId,
            seasonNumber = ep.seasonNumber,
            episodeNumber = ep.episodeNumber
        )
    }

    val nextPreloadStatus = remember(nextTarget, activeRequest.seriesDetails?.id, nextOfflineEntry, preloadState) {
        val target = nextTarget ?: return@remember PreloadStatus.IDLE
        if (nextOfflineEntry != null) return@remember PreloadStatus.READY
        val seriesId = activeRequest.seriesDetails?.id ?: return@remember PreloadStatus.IDLE
        preloader.statusFor(seriesId, target)
    }

    val upNextInfo = remember(nextTarget, nextPreloadStatus, activeRequest.seriesDetails) {
        nextTarget?.toUpNextInfo(
            preloadStatus = nextPreloadStatus,
            fallbackArtworkUrl = activeRequest.seriesDetails?.backdropUrl
                ?: activeRequest.seriesDetails?.posterUrl
        )
    }

    val upNextTriggerMs = remember(segments, durationMs) {
        resolveUpNextTriggerMs(segments, durationMs)
    }

    val inUpNextWindow = upNextInfo != null &&
        errorMessage == null &&
        !inPipMode &&
        (ended || (ready && upNextTriggerMs != null && positionMs >= upNextTriggerMs))
    val showUpNext = inUpNextWindow && !upNextDismissed

    fun showControls() {
        controlsVisible = true
        interactionTick++
    }

    fun resolveCompletedOfflineDownload(): Download? {
        activeRequest.offlineDownloadId?.let { id ->
            container.downloads.getCompletedDownload(id)?.let { return it }
        }
        val seriesTmdbId = activeRequest.seriesDetails?.id
            ?: activeRequest.libraryItem.canonical?.showTmdb
        val seasonNum = activeRequest.activeEpisode?.seasonNumber
            ?: activeRequest.libraryItem.canonical?.season
            ?: activeRequest.libraryItem.season
        val episodeNum = activeRequest.activeEpisode?.episodeNumber
            ?: activeRequest.libraryItem.canonical?.episode
            ?: activeRequest.libraryItem.episode
        if (seriesTmdbId != null && seriesTmdbId > 0 && seasonNum != null && episodeNum != null) {
            return container.downloads
                .findCompletedDownload(MediaKind.SERIES, seriesTmdbId, seasonNum, episodeNum)
                ?.let { container.downloads.getCompletedDownload(it.downloadId) }
        }
        val movieTmdbId = activeRequest.libraryItem.canonical
            ?.takeIf { it.kind == TraktMediaKind.MOVIE }
            ?.tmdb
            ?: activeRequest.libraryItem.id.toIntOrNull()
                ?.takeIf { activeRequest.libraryItem.mediaType == "movie" }
        if (movieTmdbId != null && movieTmdbId > 0) {
            return container.downloads
                .findCompletedDownload(MediaKind.MOVIE, movieTmdbId)
                ?.let { container.downloads.getCompletedDownload(it.downloadId) }
        }
        return null
    }

    fun startSource(
        source: PlaybackSource,
        startMs: Long,
        playWhenReady: Boolean,
        preferOffline: Boolean = true
    ) {
        selectedSource = source
        requestedPositionMs = startMs
        positionMs = startMs
        durationMs = 0L
        ready = false
        buffering = true
        ended = false
        errorMessage = null
        tracks = Tracks.EMPTY
        upNextCountdownSec = 0
        upNextDismissed = false

        val completedDownload = if (preferOffline) resolveCompletedOfflineDownload() else null
        val mediaSource = if (completedDownload != null) {
            isOfflinePlayback = true
            val offlineHeaders = container.downloads.findEntry(completedDownload.request.id)
                ?.metadata
                ?.headers
                ?: source.headers
            val httpFactory = OkHttpDataSource.Factory(KairosNetworkConfig.mediaClient)
                .setDefaultRequestProperties(offlineHeaders)
            container.downloads
                .buildOfflineMediaSourceFactory(httpFactory)
                .createMediaSource(completedDownload.request.toMediaItem())
        } else {
            isOfflinePlayback = false
            val uri = Uri.parse(source.url)
            val httpFactory = OkHttpDataSource.Factory(KairosNetworkConfig.mediaClient)
                .setDefaultRequestProperties(source.headers)
            val mediaItem = MediaItem.Builder()
                .setMediaId(source.id)
                .setUri(uri)
                .setMimeType(source.mimeType)
                .build()
            DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
                .createMediaSource(mediaItem)
        }
        player.setMediaSource(mediaSource, startMs)
        player.playWhenReady = playWhenReady
        player.prepare()
    }

    fun switchToEpisode(
        episode: TmdbEpisode,
        targetSeasonEpisodes: List<TmdbEpisode> = activeRequest.seasonEpisodes
    ) {
        val series = activeRequest.seriesDetails ?: return
        if (loadingEpisode) return
        episodeResolveJob?.cancel()
        episodeResolveJob = null

        val isPreloadedTarget = nextTarget?.episode?.let {
            it.seasonNumber == episode.seasonNumber && it.episodeNumber == episode.episodeNumber
        } == true
        if (!isPreloadedTarget) {
            preloader.cancel()
        }

        upNextDismissed = true
        upNextCountdownSec = 0

        // 1. Abgeschlossenen Offline-Download sofort ohne Netzwerk starten
        val offlineEntry = container.downloads.findCompletedDownload(
            mediaKind = MediaKind.SERIES,
            tmdbId = series.id,
            seasonNumber = episode.seasonNumber,
            episodeNumber = episode.episodeNumber
        )
        if (offlineEntry != null) {
            loadingEpisode = false
            preloader.clear()
            container.startOfflinePlayback(
                entry = offlineEntry,
                details = series,
                episode = episode,
                seasonEpisodes = targetSeasonEpisodes
            )
            return
        }

        loadingEpisode = true
        val newSessionId = System.nanoTime()
        val preloadTarget = nextTarget?.takeIf { isPreloadedTarget } ?: NextEpisodeTarget(
            episode = episode,
            seasonEpisodes = targetSeasonEpisodes,
            isSeasonTransition = episode.seasonNumber != activeRequest.activeEpisode?.seasonNumber
        )

        episodeResolveJob = scope.launch {
            val enabledIds = container.preferences.enabledProviderIds(
                container.resolver.availableProviders().map { it.id }
            )

            // 2. Hintergrundvorbereitung nutzen (sofortiger Start + race-freie Nachlieferung späterer Backup-Quellen/Segmente)
            val handoffLock = Any()
            var sessionStarted = false
            var pendingLateSources: List<ResolvedMediaSource> = emptyList()
            var pendingLateSegments: List<PlaybackSegment> = emptyList()

            val preloaded = if (isPreloadedTarget) {
                preloader.awaitReadyOrNull(
                    seriesDetailsId = series.id,
                    target = preloadTarget,
                    onLateSources = { lateSources ->
                        if (lateSources.isNotEmpty()) {
                            val forwardNow = synchronized(handoffLock) {
                                if (sessionStarted) {
                                    true
                                } else {
                                    pendingLateSources = lateSources
                                    false
                                }
                            }
                            if (forwardNow) {
                                container.updatePlaybackSources(newSessionId, lateSources)
                            }
                        }
                    },
                    enabledProviderIds = enabledIds,
                    onLateSegments = { lateSegments ->
                        if (lateSegments.isNotEmpty()) {
                            val applyNow = synchronized(handoffLock) {
                                if (sessionStarted) {
                                    true
                                } else {
                                    pendingLateSegments = lateSegments
                                    false
                                }
                            }
                            if (applyNow) {
                                scope.launch {
                                    if (container.playback.value?.sessionId == newSessionId) {
                                        segments = lateSegments
                                    }
                                }
                            }
                        }
                    }
                )
            } else {
                null
            }

            if (preloaded != null && preloaded.resolvedSources.isNotEmpty()) {
                loadingEpisode = false
                val libItem = episode.toLibraryItem(series)
                val resume = container.sync.library.value.progressFor(libItem)?.takeIf { !it.seen }
                val resumeFractionNext = resume
                    ?.takeIf { it.positionMs <= 0L && it.progressPercent > 0.0 }
                    ?.let { (it.progressPercent / 100.0).toFloat().coerceIn(0f, 0.99f) }
                val (initialSources, initialSegments) = synchronized(handoffLock) {
                    val mergedSources = (preloaded.resolvedSources + pendingLateSources)
                        .map { it.toPlaybackSource() }
                        .distinctBy(PlaybackSource::url)
                    val mergedSegments = pendingLateSegments.ifEmpty { preloaded.segments }
                    pendingLateSources = emptyList()
                    pendingLateSegments = emptyList()
                    mergedSources to mergedSegments
                }
                container.startPlayback(
                    MobilePlaybackRequest(
                        sessionId = newSessionId,
                        title = series.title,
                        subtitle = "${formatEpisodeCode(episode)} · ${episode.name}",
                        libraryItem = libItem,
                        sources = initialSources,
                        initialPositionMs = resume?.positionMs ?: 0L,
                        initialProgressFraction = resumeFractionNext,
                        seriesDetails = series,
                        seasonEpisodes = targetSeasonEpisodes,
                        activeEpisode = episode,
                        initialSegments = initialSegments
                    )
                )
                val (postStartSources, postStartSegments) = synchronized(handoffLock) {
                    sessionStarted = true
                    val extraSources = pendingLateSources
                    val extraSegments = pendingLateSegments
                    pendingLateSources = emptyList()
                    pendingLateSegments = emptyList()
                    extraSources to extraSegments
                }
                if (postStartSources.isNotEmpty()) {
                    container.updatePlaybackSources(newSessionId, postStartSources)
                }
                if (postStartSegments.isNotEmpty() && container.playback.value?.sessionId == newSessionId) {
                    segments = postStartSegments
                }
                return@launch
            }

            // 3. Frische Auflösung: sofort mit erstem Treffer starten, übrige Anbieter im Hintergrund weiter einsammeln
            var started = false
            container.resolver.resolveEpisode(
                seriesTitle = series.title,
                originalSeriesTitle = series.originalTitle,
                seriesYear = series.year,
                seriesImdbId = series.imdbId,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                enabledProviderIds = enabledIds
            ).collect { update ->
                if (update.sources.isNotEmpty()) {
                    if (!started) {
                        started = true
                        loadingEpisode = false
                        val libItem = episode.toLibraryItem(series)
                        val resume = container.sync.library.value.progressFor(libItem)?.takeIf { !it.seen }
                        val resumeFractionNext = resume
                            ?.takeIf { it.positionMs <= 0L && it.progressPercent > 0.0 }
                            ?.let { (it.progressPercent / 100.0).toFloat().coerceIn(0f, 0.99f) }
                        container.startPlayback(
                            MobilePlaybackRequest(
                                sessionId = newSessionId,
                                title = series.title,
                                subtitle = "${formatEpisodeCode(episode)} · ${episode.name}",
                                libraryItem = libItem,
                                sources = update.sources.map { it.toPlaybackSource() },
                                initialPositionMs = resume?.positionMs ?: 0L,
                                initialProgressFraction = resumeFractionNext,
                                seriesDetails = series,
                                seasonEpisodes = targetSeasonEpisodes,
                                activeEpisode = episode
                            )
                        )
                    } else {
                        container.updatePlaybackSources(newSessionId, update.sources)
                    }
                }
            }

            if (!started) {
                loadingEpisode = false
                errorMessage = "Für ${formatEpisodeCode(episode)} wurde keine Quelle gefunden."
                showControls()
            }
        }
    }

    // TheIntroDB-Segmente (Intro, Rückblick, Abspann, Vorschau) laden oder vorab geladene übernehmen
    LaunchedEffect(activeRequest.sessionId) {
        if (activeRequest.initialSegments.isNotEmpty()) {
            segments = activeRequest.initialSegments
            return@LaunchedEffect
        }
        val canonical = activeRequest.libraryItem.canonical
        val showTmdb = canonical?.showTmdb ?: activeRequest.seriesDetails?.id
        val season = canonical?.season ?: activeRequest.activeEpisode?.seasonNumber
        val ep = canonical?.episode ?: activeRequest.activeEpisode?.episodeNumber
        if (showTmdb != null && showTmdb > 0 && season != null && ep != null) {
            segments = container.introDb.fetchSegments(showTmdb, season, ep)
        }
    }

    // Nächste Episode (inkl. automatischem Staffelwechsel) pro Sitzung ermitteln
    LaunchedEffect(activeRequest.sessionId) {
        val series = activeRequest.seriesDetails
        val currentEpisode = activeRequest.activeEpisode
        if (series != null && currentEpisode != null) {
            nextTarget = NextEpisodeResolver.resolveNext(
                seriesDetails = series,
                currentEpisode = currentEpisode,
                currentSeasonEpisodes = activeRequest.seasonEpisodes,
                fetchSeasonEpisodes = { showId, seasonNumber ->
                    container.tmdb.seasonEpisodes(showId, seasonNumber)
                },
                todayIsoDate = todayIsoDate()
            )
        } else {
            nextTarget = null
        }
    }

    // Hintergrundvorbereitung der nächsten Episode rechtzeitig vor dem Abspann anstoßen
    LaunchedEffect(
        activeRequest.sessionId,
        nextTarget,
        nextOfflineEntry,
        ready,
        ended,
        positionMs,
        durationMs,
        upNextTriggerMs,
        errorMessage,
        preloadTriggered
    ) {
        val target = nextTarget ?: return@LaunchedEffect
        val series = activeRequest.seriesDetails ?: return@LaunchedEffect
        if (preloadTriggered || nextOfflineEntry != null || errorMessage != null) return@LaunchedEffect
        val reachedThreshold = (ready && shouldStartNextEpisodePreload(positionMs, durationMs, upNextTriggerMs)) ||
            ended ||
            (ready && upNextTriggerMs != null && positionMs >= upNextTriggerMs)
        if (!reachedThreshold) return@LaunchedEffect

        preloadTriggered = true
        val enabledIds = container.preferences.enabledProviderIds(
            container.resolver.availableProviders().map { it.id }
        )
        preloader.prepare(
            seriesDetails = series,
            target = target,
            enabledProviderIds = enabledIds,
            resolver = container.resolver,
            introDb = container.introDb,
            scope = scope
        )
    }

    // ExoPlayer Listener & Lifecycle
    DisposableEffect(player, activeRequest.sessionId) {
        var reportedPlaying = false
        var sentStop = false

        fun readProgress() {
            if (ready) positionMs = player.currentPosition.coerceAtLeast(0L)
            player.duration.takeIf { it > 0L }?.let { durationMs = it }
        }

        fun restoreFraction() {
            val fraction = resumeFraction ?: return
            if (player.duration > 0L && player.isCurrentMediaItemSeekable) {
                val target = (player.duration.toDouble() * fraction).toLong()
                resumeFraction = null
                requestedPositionMs = target
                player.seekTo(target)
                positionMs = target
            }
        }

        fun report(event: PlaybackEvent) {
            readProgress()
            val syncEvent = when (event) {
                PlaybackEvent.START -> SyncPlaybackEvent.START
                PlaybackEvent.PAUSE -> SyncPlaybackEvent.PAUSE
                PlaybackEvent.STOP -> SyncPlaybackEvent.STOP
                PlaybackEvent.PROGRESS -> SyncPlaybackEvent.LOCAL
            }
            container.sync.saveProgress(activeRequest.libraryItem, positionMs, durationMs, event = syncEvent)
        }

        fun reportStop() {
            if (!sentStop && (reportedPlaying || ready)) {
                report(PlaybackEvent.STOP)
                sentStop = true
                reportedPlaying = false
            }
        }

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playingNow: Boolean) {
                isPlaying = playingNow
                onPlayingChanged(playingNow)
                if (playingNow && !reportedPlaying) {
                    restoreFraction()
                    resumeFraction = null
                    reportedPlaying = true
                    sentStop = false
                    report(PlaybackEvent.START)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reportedPlaying && player.playbackState != Player.STATE_ENDED && player.playerError == null) {
                    reportedPlaying = false
                    report(PlaybackEvent.PAUSE)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    ready = true
                    if (playbackState == Player.STATE_READY && !reportedPlaying) restoreFraction()
                    readProgress()
                }
                if (playbackState == Player.STATE_ENDED) {
                    reportStop()
                    ended = true
                    showControls()
                }
            }

            override fun onTracksChanged(value: Tracks) {
                tracks = value
            }

            override fun onPlayerError(failure: PlaybackException) {
                val lastPosition = if (ready) player.currentPosition.coerceAtLeast(0L) else requestedPositionMs
                selectedSource?.let { failedIds = failedIds + it.id }
                val alternative = nextPlaybackSource(currentSources, failedIds)
                if (alternative != null) {
                    startSource(alternative, lastPosition, playWhenReady = true, preferOffline = false)
                } else {
                    errorMessage = "Quelle konnte nicht abgespielt werden (${failure.errorCodeName})."
                    showControls()
                }
            }
        }

        player.addListener(listener)

        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !inPipMode) {
                player.pause()
            }
        }
        lifecycle?.addObserver(observer)

        onDispose {
            lifecycle?.removeObserver(observer)
            reportStop()
            onPlayingChanged(false)
            player.removeListener(listener)
        }
    }

    // Player, Preloader & laufende Episoden-Auflösung beim vollständigen Verlassen freigeben
    DisposableEffect(player, preloader) {
        onDispose {
            episodeResolveJob?.cancel()
            episodeResolveJob = null
            preloader.cancel()
            player.release()
        }
    }

    // Starten, sobald Quellen vorliegen
    LaunchedEffect(activeRequest.sessionId, activeRequest.sources) {
        when {
            selectedSource == null -> {
                val initial = activeRequest.sources.getOrNull(activeRequest.initialSourceIndex)
                    ?: activeRequest.sources.firstOrNull()
                if (initial != null) startSource(initial, requestedPositionMs, true)
            }
            errorMessage != null -> {
                nextPlaybackSource(activeRequest.sources, failedIds)?.let { alt ->
                    startSource(alt, positionMs, playWhenReady = true, preferOffline = false)
                }
            }
        }
    }

    // Fortschritts-Ticker (alle 500 ms UI, alle 15 s lokales Speichern)
    LaunchedEffect(player, activeRequest.sessionId) {
        var ticks = 0
        while (true) {
            delay(500)
            if (ready) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                player.duration.takeIf { it > 0L }?.let { durationMs = it }
            }
            if (player.isPlaying) {
                ticks++
                if (ticks >= 30) {
                    container.sync.saveProgress(activeRequest.libraryItem, positionMs, durationMs, event = SyncPlaybackEvent.LOCAL)
                    ticks = 0
                }
            } else {
                ticks = 0
            }
        }
    }

    // Nachtmodus klickfrei im DSP-Processor synchron halten
    LaunchedEffect(settings.nightMode, nightModeProcessor) {
        nightModeProcessor.enabled = settings.nightMode
    }

    // Wiedergabegeschwindigkeit auf ExoPlayer anwenden
    LaunchedEffect(player, settings.playbackSpeed, activeRequest.sessionId) {
        player.setPlaybackParameters(PlaybackParameters(settings.playbackSpeed))
    }

    // Controls nach 4 Sekunden automatisch ausblenden
    LaunchedEffect(controlsVisible, interactionTick, isPlaying, ended, errorMessage, activeSheet) {
        if (controlsVisible && isPlaying && !ended && errorMessage == null && activeSheet == null) {
            delay(4_000)
            controlsVisible = false
        }
    }

    // Pausierbarer UpNext-Countdown bei Abspann / Outro / Episodenende
    val isPlayingNow by rememberUpdatedState(isPlaying)
    val isEndedNow by rememberUpdatedState(ended)
    val isLoadingEpisodeNow by rememberUpdatedState(loadingEpisode)
    val activeSheetNow by rememberUpdatedState(activeSheet)
    LaunchedEffect(showUpNext, settings.autoPlayNext, activeRequest.sessionId, nextTarget) {
        if (!showUpNext || !settings.autoPlayNext || nextTarget == null) {
            upNextCountdownSec = 0
            return@LaunchedEffect
        }
        val remainingSec = if (durationMs > 0L && !ended) {
            ((durationMs - positionMs).coerceAtLeast(0L) / 1_000L).toInt()
        } else {
            15
        }
        val initialSec = if (!ended && remainingSec > 5) {
            minOf(15, remainingSec).coerceAtLeast(8)
        } else {
            15
        }
        upNextCountdownTotalSec = initialSec
        var sec = initialSec
        upNextCountdownSec = sec
        while (sec > 0) {
            delay(1_000L)
            if ((isPlayingNow || isEndedNow) && !isLoadingEpisodeNow && activeSheetNow == null) {
                sec--
                upNextCountdownSec = sec
            }
        }
        val target = nextTarget ?: return@LaunchedEffect
        switchToEpisode(target.episode, target.seasonEpisodes)
    }

    // Doppeltipp-Feedback kurz ausblenden
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(750)
            seekFeedback = null
        }
    }

    // Nachtmodus-HUD-Feedback nach ~2 Sekunden ausblenden
    LaunchedEffect(nightModeFeedback) {
        if (nightModeFeedback != null) {
            delay(2_000)
            nightModeFeedback = null
        }
    }

    BackHandler {
        when {
            activeSheet != null -> activeSheet = null
            showUpNext -> upNextDismissed = true
            else -> onClose()
        }
    }

    fun seekTo(targetMs: Long) {
        if (!player.isCurrentMediaItemSeekable) return
        val clamped = targetMs.coerceIn(0L, durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        player.seekTo(clamped)
        positionMs = clamped
        if (ended && durationMs > 0L && clamped < durationMs - 1_000L) {
            ended = false
        }
        if (
            (upNextTriggerMs != null && clamped < upNextTriggerMs) ||
            (upNextTriggerMs == null && durationMs > 0L && clamped < durationMs - 1_000L)
        ) {
            upNextDismissed = false
            upNextCountdownSec = 0
        }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(player.currentPosition + deltaMs)
        seekFeedback = if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
    }

    fun togglePlayPause() {
        showControls()
        when {
            ended -> selectedSource?.let { startSource(it, 0L, true, preferOffline = isOfflinePlayback) }
            errorMessage != null -> {
                failedIds = emptySet()
                selectedSource?.let { startSource(it, positionMs, true, preferOffline = isOfflinePlayback) }
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var dragBrightness by remember { mutableFloatStateOf(0.5f) }
    var dragVolume by remember { mutableFloatStateOf(0.5f) }

    val keepAwake = (isPlaying || buffering || loadingEpisode) && !ended && errorMessage == null
    DisposableEffect(activity, view, keepAwake) {
        view.keepScreenOn = keepAwake
        if (keepAwake) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            view.keepScreenOn = false
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val activeSegment = if (ended || errorMessage != null) null else findActiveSegment(segments, positionMs, durationMs)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (controlsVisible) controlsVisible = false else showControls()
                    },
                    onDoubleTap = { offset ->
                        val isRight = offset.x > size.width / 2f
                        seekBy(if (isRight) 10_000L else -10_000L)
                    }
                )
            }
            .pointerInput(activity, inPipMode, activeSheet) {
                var activeZone = PlayerGestureZone.NONE
                var accumulatedDragPx = 0f
                var gestureEngaged = false

                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        accumulatedDragPx = 0f
                        gestureEngaged = false
                        if (inPipMode || activeSheet != null || size.width <= 0 || size.height <= 0) {
                            activeZone = PlayerGestureZone.NONE
                            return@detectVerticalDragGestures
                        }
                        // Eingegrenzte Gestenzonen:
                        // - Vertikal: obere 16 % (Statusbar/Header) und untere 18 % (Navbar/Seekbar) ausgespart
                        // - Horizontal: äußere 4 % (Android Zurück-Geste) und mittlere 44 % neutral ausgespart
                        val width = size.width.toFloat()
                        val height = size.height.toFloat()
                        val inVerticalBand = startOffset.y in (height * 0.16f)..(height * 0.82f)
                        val outerEdge = (width * 0.04f).coerceAtLeast(24f)

                        activeZone = when {
                            !inVerticalBand -> PlayerGestureZone.NONE
                            startOffset.x in outerEdge..(width * 0.28f) -> PlayerGestureZone.BRIGHTNESS
                            startOffset.x in (width * 0.72f)..(width - outerEdge) -> PlayerGestureZone.VOLUME
                            else -> PlayerGestureZone.NONE
                        }

                        when (activeZone) {
                            PlayerGestureZone.VOLUME -> {
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                dragVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol
                            }
                            PlayerGestureZone.BRIGHTNESS -> {
                                val current = activity?.window?.attributes?.screenBrightness ?: 0.5f
                                dragBrightness = if (current < 0f) 0.5f else current
                            }
                            PlayerGestureZone.NONE -> Unit
                        }
                    },
                    onDragEnd = {
                        activeZone = PlayerGestureZone.NONE
                        gestureEngaged = false
                        gestureHud = null
                    },
                    onDragCancel = {
                        activeZone = PlayerGestureZone.NONE
                        gestureEngaged = false
                        gestureHud = null
                    },
                    onVerticalDrag = { _, dragAmount ->
                        if (activeZone == PlayerGestureZone.NONE) return@detectVerticalDragGestures
                        accumulatedDragPx += abs(dragAmount)
                        if (!gestureEngaged) {
                            if (accumulatedDragPx < 14f) return@detectVerticalDragGestures
                            gestureEngaged = true
                        }
                        val delta = -dragAmount / (size.height.coerceAtLeast(1) * 0.62f)
                        when (activeZone) {
                            PlayerGestureZone.VOLUME -> {
                                dragVolume = (dragVolume + delta).coerceIn(0f, 1f)
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val targetVol = (dragVolume * maxVol).roundToInt().coerceIn(0, maxVol)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                gestureHud = GestureHudFeedback(isVolume = true, percent = (dragVolume * 100).roundToInt())
                            }
                            PlayerGestureZone.BRIGHTNESS -> if (activity != null) {
                                dragBrightness = (dragBrightness + delta).coerceIn(0.05f, 1f)
                                activity.window.attributes = activity.window.attributes.apply {
                                    screenBrightness = dragBrightness
                                }
                                gestureHud = GestureHudFeedback(isVolume = false, percent = (dragBrightness * 100).roundToInt())
                            }
                            PlayerGestureZone.NONE -> Unit
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    isClickable = false
                    keepScreenOn = keepAwake
                    this.player = player
                }
            },
            update = { playerView ->
                playerView.keepScreenOn = keepAwake
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = {
                it.keepScreenOn = false
                it.player = null
            }
        )

        // Lokalen ExoPlayer pausieren, sobald eine Google-Cast-Sitzung aktiv ist
        val activeCast = castState.activeSession
        LaunchedEffect(activeCast != null) {
            if (activeCast != null && player.playWhenReady) {
                player.pause()
            }
        }

        if (activeCast != null && !inPipMode) {
            ActiveCastPlayerSurface(
                session = activeCast,
                onBack = onClose,
                onOpenDevices = { activeSheet = MobilePlayerSheet.CAST },
                onTogglePlayPause = container.castManager::togglePlayPauseCast,
                onSeekBy = container.castManager::seekCastBy,
                onSeekTo = container.castManager::seekCastTo,
                onDisconnect = container.castManager::disconnectCast
            )
        } else {
            MobilePlayerOverlay(
                title = activeRequest.title,
                subtitle = activeRequest.subtitle,
                activeSourceLabel = selectedSource?.label,
                positionMs = positionMs,
                durationMs = durationMs,
                isPlaying = isPlaying,
                isBuffering = (buffering || loadingEpisode) && !ended && errorMessage == null,
                isCasting = activeCast != null,
                isOfflinePlayback = isOfflinePlayback,
                errorMessage = errorMessage ?: if (activeRequest.sources.isEmpty()) {
                    stringResource(R.string.player_error_no_source)
                } else {
                    null
                },
                controlsVisible = controlsVisible,
                inPipMode = inPipMode,
                hasNextEpisode = nextTarget != null,
                hasEpisodes = activeRequest.seasonEpisodes.isNotEmpty(),
                upNextInfo = upNextInfo,
                showUpNext = showUpNext,
                upNextCountdownSec = upNextCountdownSec,
                upNextCountdownTotalSec = upNextCountdownTotalSec,
                activeSegment = activeSegment,
                nightModeEnabled = settings.nightMode,
                nightModeFeedbackText = nightModeFeedback,
                playbackSpeed = settings.playbackSpeed,
                seekFeedbackText = seekFeedback,
                gestureHud = gestureHud,
                onBack = onClose,
                onTogglePlayPause = ::togglePlayPause,
                onSeekBy = ::seekBy,
                onSeekTo = ::seekTo,
                onSkipSegment = { activeSegment?.endMs?.let(::seekTo) },
                onOpenSheet = { sheet ->
                    if (ended) upNextDismissed = true
                    activeSheet = sheet
                    showControls()
                },
                onToggleNightMode = {
                    val nextEnabled = !settings.nightMode
                    container.preferences.setNightMode(nextEnabled)
                    nightModeProcessor.enabled = nextEnabled
                    nightModeFeedback = context.getString(
                        if (nextEnabled) R.string.player_night_mode_enabled else R.string.player_night_mode_disabled
                    )
                    showControls()
                },
                onToggleOrientation = {
                    landscapePreferred = !landscapePreferred
                    showControls()
                },
                onEnterPip = onEnterPip,
                onNextEpisode = {
                    nextTarget?.let { target ->
                        switchToEpisode(target.episode, target.seasonEpisodes)
                    }
                },
                onDismissUpNext = {
                    upNextDismissed = true
                    upNextCountdownSec = 0
                },
                onRetry = {
                    failedIds = emptySet()
                    selectedSource?.let { startSource(it, positionMs, true, preferOffline = isOfflinePlayback) }
                }
            )
        }

        // Auswahl-Bottom-Sheets (Cast, Quellen, Tempo, Tonspur, Untertitel, Episoden)
        activeSheet?.let { sheet ->
            if (sheet == MobilePlayerSheet.CAST) {
                MobileCastSheet(
                    castState = castState,
                    onStartDiscovery = container.castManager::startDiscovery,
                    onStopDiscovery = container.castManager::stopDiscovery,
                    onSelectDevice = { device ->
                        val activeIdx = activeRequest.sources.indexOfFirst { it.id == selectedSource?.id }
                            .takeIf { it >= 0 } ?: 0
                        val payload = CastMediaPayload(
                            title = activeRequest.title,
                            subtitle = activeRequest.subtitle.orEmpty(),
                            artworkUrl = activeRequest.libraryItem.artwork,
                            sources = activeRequest.sources,
                            activeSourceIndex = activeIdx,
                            positionMs = positionMs.coerceAtLeast(0L)
                        )
                        container.castManager.castToDevice(device, payload) {
                            player.pause()
                        }
                    },
                    onTogglePlayPause = container.castManager::togglePlayPauseCast,
                    onSeekBy = container.castManager::seekCastBy,
                    onSeekTo = container.castManager::seekCastTo,
                    onDisconnect = container.castManager::disconnectCast,
                    onDismiss = {
                        activeSheet = null
                        container.castManager.clearStatusMessage()
                        showControls()
                    }
                )
            } else {
                val (sheetTitle, options) = when (sheet) {
                    MobilePlayerSheet.SOURCES -> stringResource(R.string.player_sources) to activeRequest.sources.map { source ->
                        val suffix = if (source.id in failedIds) " (fehlgeschlagen)" else ""
                        MobileTrackOption(
                            id = source.id,
                            label = source.label + suffix,
                            selected = source.id == selectedSource?.id
                        ) {
                            failedIds = emptySet()
                            startSource(
                                source = source,
                                startMs = if (ended) 0L else positionMs,
                                playWhenReady = true,
                                preferOffline = source.id.startsWith("offline:")
                            )
                        }
                    }
                    MobilePlayerSheet.SPEED -> stringResource(R.string.player_speed) to PlaybackSpeedOptions.map { (value, label) ->
                        MobileTrackOption(
                            id = "speed_$value",
                            label = label,
                            selected = abs(settings.playbackSpeed - value) < 0.01f
                        ) {
                            container.preferences.setPlaybackSpeed(value)
                            player.setPlaybackParameters(PlaybackParameters(value))
                        }
                    }
                    MobilePlayerSheet.AUDIO -> stringResource(R.string.player_audio) to buildTrackOptions(player, tracks, C.TRACK_TYPE_AUDIO)
                    MobilePlayerSheet.SUBTITLES -> stringResource(R.string.player_subtitles) to buildTrackOptions(player, tracks, C.TRACK_TYPE_TEXT)
                    MobilePlayerSheet.EPISODES -> stringResource(R.string.player_episodes) to activeRequest.seasonEpisodes.map { ep ->
                        val isCurrent = activeRequest.activeEpisode?.seasonNumber == ep.seasonNumber &&
                            activeRequest.activeEpisode?.episodeNumber == ep.episodeNumber
                        val code = formatEpisodeCode(ep)
                        MobileTrackOption(
                            id = "ep_${ep.seasonNumber}_${ep.episodeNumber}",
                            label = "$code · ${ep.name}",
                            selected = isCurrent
                        ) {
                            if (!isCurrent) switchToEpisode(ep, activeRequest.seasonEpisodes)
                        }
                    }
                    MobilePlayerSheet.CAST -> "" to emptyList()
                }
                PlayerSelectionSheet(
                    title = sheetTitle,
                    options = options,
                    onDismiss = {
                        activeSheet = null
                        showControls()
                    }
                )
            }
        }
    }
}
