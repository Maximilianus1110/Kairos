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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.MobilePlaybackRequest
import de.kairos.mobile.R
import de.kairos.mobile.cast.CastMediaPayload
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.KairosNetworkConfig
import de.kairos.tv.PlaybackEvent
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PlaybackSource
import de.kairos.tv.SyncPlaybackEvent
import de.kairos.tv.findActiveSegment
import de.kairos.tv.nextPlaybackSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlayerGestureZone { NONE, BRIGHTNESS, VOLUME }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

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
 * Vollbild-Media3-Videoplayer für Android Mobile mit Auto-Failover, Touch-Gesten
 * (Doppeltipp ±10s, vertikal Helligkeit/Lautstärke), Landscape/Portrait-Toggle,
 * Intro/Recap-Skip (TheIntroDB), Nachtmodus, 15s-Next-Episode und Picture-in-Picture (PiP).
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

    val player = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.DEFAULT, true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_NETWORK)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage("de")
                .build()
        }
    }

    var selectedSource by remember(activeRequest.sessionId) { mutableStateOf<PlaybackSource?>(null) }
    var failedIds by remember(activeRequest.sessionId) { mutableStateOf(emptySet<String>()) }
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
    var audioSessionId by remember(activeRequest.sessionId) { mutableIntStateOf(C.AUDIO_SESSION_ID_UNSET) }
    var nightModeStatus by remember { mutableStateOf(MobileNightModeStatus.OFF) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var activeSheet by remember { mutableStateOf<MobilePlayerSheet?>(null) }
    var segments by remember(activeRequest.sessionId) { mutableStateOf(emptyList<PlaybackSegment>()) }
    var nextCountdown by remember(activeRequest.sessionId) { mutableIntStateOf(0) }
    var nextCancelled by remember(activeRequest.sessionId) { mutableStateOf(false) }
    var loadingEpisode by remember { mutableStateOf(false) }
    var seekFeedback by remember { mutableStateOf<String?>(null) }
    var gestureHud by remember { mutableStateOf<GestureHudFeedback?>(null) }

    val nextEpisode: TmdbEpisode? = remember(activeRequest.activeEpisode, activeRequest.seasonEpisodes) {
        val current = activeRequest.activeEpisode ?: return@remember null
        val index = activeRequest.seasonEpisodes.indexOfFirst {
            it.seasonNumber == current.seasonNumber && it.episodeNumber == current.episodeNumber
        }
        if (index >= 0) activeRequest.seasonEpisodes.getOrNull(index + 1) else null
    }

    fun showControls() {
        controlsVisible = true
        interactionTick++
    }

    fun startSource(source: PlaybackSource, startMs: Long, playWhenReady: Boolean) {
        selectedSource = source
        requestedPositionMs = startMs
        positionMs = startMs
        durationMs = 0L
        ready = false
        buffering = true
        ended = false
        errorMessage = null
        tracks = Tracks.EMPTY
        nextCountdown = 0
        nextCancelled = false

        val uri = Uri.parse(source.url)
        val httpFactory = OkHttpDataSource.Factory(KairosNetworkConfig.mediaClient)
            .setDefaultRequestProperties(source.headers)
        val mediaItem = MediaItem.Builder()
            .setMediaId(source.id)
            .setUri(uri)
            .setMimeType(source.mimeType)
            .build()
        val mediaSource = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
            .createMediaSource(mediaItem)
        player.setMediaSource(mediaSource, startMs)
        player.playWhenReady = playWhenReady
        player.prepare()
    }

    fun switchToEpisode(episode: TmdbEpisode) {
        val series = activeRequest.seriesDetails ?: return
        if (loadingEpisode) return
        loadingEpisode = true
        nextCancelled = true
        scope.launch {
            val enabledIds = container.preferences.enabledProviderIds(
                container.resolver.availableProviders().map { it.id }
            )
            val resolved = container.resolver.resolveEpisode(
                seriesTitle = series.title,
                originalSeriesTitle = series.originalTitle,
                seriesYear = series.year,
                seriesImdbId = series.imdbId,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                enabledProviderIds = enabledIds
            ).firstOrNull { it.sources.isNotEmpty() || !it.isLoading }

            loadingEpisode = false
            if (resolved != null && resolved.sources.isNotEmpty()) {
                val libItem = episode.toLibraryItem(series)
                val resume = container.sync.library.value.progressFor(libItem)?.takeIf { !it.seen }
                container.startPlayback(
                    MobilePlaybackRequest(
                        title = series.title,
                        subtitle = "S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')} · ${episode.name}",
                        libraryItem = libItem,
                        sources = resolved.sources.map { it.toPlaybackSource() },
                        initialPositionMs = resume?.positionMs ?: 0L,
                        seriesDetails = series,
                        seasonEpisodes = activeRequest.seasonEpisodes,
                        activeEpisode = episode
                    )
                )
            } else {
                errorMessage = "Für S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')} wurde keine Quelle gefunden."
                showControls()
            }
        }
    }

    // TheIntroDB-Segmente für Serienepisoden laden
    LaunchedEffect(activeRequest.sessionId) {
        val canonical = activeRequest.libraryItem.canonical
        val showTmdb = canonical?.showTmdb
        val season = canonical?.season
        val ep = canonical?.episode
        if (showTmdb != null && season != null && ep != null) {
            segments = container.introDb.fetchSegments(showTmdb, season, ep)
        }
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

            override fun onAudioSessionIdChanged(value: Int) {
                audioSessionId = value
            }

            override fun onPlayerError(failure: PlaybackException) {
                val lastPosition = if (ready) player.currentPosition.coerceAtLeast(0L) else requestedPositionMs
                selectedSource?.let { failedIds = failedIds + it.id }
                val alternative = nextPlaybackSource(currentSources, failedIds)
                if (alternative != null) {
                    startSource(alternative, lastPosition, true)
                } else {
                    errorMessage = "Quelle konnte nicht abgespielt werden (${failure.errorCodeName})."
                    showControls()
                }
            }
        }

        player.addListener(listener)
        audioSessionId = player.audioSessionId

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

    // Player beim vollständigen Verlassen freigeben
    DisposableEffect(player) {
        onDispose { player.release() }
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
                    startSource(alt, positionMs, true)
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

    // Nachtmodus (DynamicsProcessing)
    DisposableEffect(settings.nightMode, audioSessionId) {
        val effect = if (settings.nightMode) createMobileNightModeEffect(audioSessionId) else null
        nightModeStatus = when {
            !settings.nightMode -> MobileNightModeStatus.OFF
            effect != null -> MobileNightModeStatus.ACTIVE
            else -> MobileNightModeStatus.UNAVAILABLE
        }
        onDispose { effect?.release() }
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

    // 15-Sekunden-Countdown für nächste Episode
    LaunchedEffect(ended, nextEpisode, settings.autoPlayNext, nextCancelled) {
        if (ended && nextEpisode != null && settings.autoPlayNext && !nextCancelled) {
            for (sec in 15 downTo 1) {
                nextCountdown = sec
                delay(1_000)
            }
            nextCountdown = 0
            switchToEpisode(nextEpisode)
        } else {
            nextCountdown = 0
        }
    }

    // Doppeltipp-Feedback kurz ausblenden
    LaunchedEffect(seekFeedback) {
        if (seekFeedback != null) {
            delay(750)
            seekFeedback = null
        }
    }

    BackHandler {
        if (activeSheet != null) {
            activeSheet = null
        } else {
            onClose()
        }
    }

    fun seekTo(targetMs: Long) {
        if (!player.isCurrentMediaItemSeekable) return
        val clamped = targetMs.coerceIn(0L, durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        player.seekTo(clamped)
        positionMs = clamped
    }

    fun seekBy(deltaMs: Long) {
        seekTo(player.currentPosition + deltaMs)
        seekFeedback = if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
    }

    fun togglePlayPause() {
        showControls()
        when {
            ended -> selectedSource?.let { startSource(it, 0L, true) }
            errorMessage != null -> {
                failedIds = emptySet()
                selectedSource?.let { startSource(it, positionMs, true) }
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
                errorMessage = errorMessage ?: if (activeRequest.sources.isEmpty()) {
                    stringResource(R.string.player_error_no_source)
                } else {
                    null
                },
                controlsVisible = controlsVisible,
                inPipMode = inPipMode,
                hasNextEpisode = nextEpisode != null,
                hasEpisodes = activeRequest.seasonEpisodes.isNotEmpty(),
                nextCountdownSec = nextCountdown,
                activeSegment = activeSegment,
                nightModeStatus = nightModeStatus,
                playbackSpeed = settings.playbackSpeed,
                seekFeedbackText = seekFeedback,
                gestureHud = gestureHud,
                onBack = onClose,
                onTogglePlayPause = ::togglePlayPause,
                onSeekBy = ::seekBy,
                onSeekTo = ::seekTo,
                onSkipSegment = { activeSegment?.let { seekTo(it.endMs) } },
                onOpenSheet = { sheet ->
                    if (ended) nextCancelled = true
                    activeSheet = sheet
                    showControls()
                },
                onToggleNightMode = {
                    container.preferences.setNightMode(!settings.nightMode)
                    showControls()
                },
                onToggleOrientation = {
                    landscapePreferred = !landscapePreferred
                    showControls()
                },
                onEnterPip = onEnterPip,
                onNextEpisode = { nextEpisode?.let(::switchToEpisode) },
                onCancelNextCountdown = { nextCancelled = true },
                onRetry = {
                    failedIds = emptySet()
                    selectedSource?.let { startSource(it, positionMs, true) }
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
                            startSource(source, if (ended) 0L else positionMs, true)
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
                        val code = "S${ep.seasonNumber.toString().padStart(2, '0')}E${ep.episodeNumber.toString().padStart(2, '0')}"
                        MobileTrackOption(
                            id = "ep_${ep.seasonNumber}_${ep.episodeNumber}",
                            label = "$code · ${ep.name}",
                            selected = isCurrent
                        ) {
                            if (!isCurrent) switchToEpisode(ep)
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
