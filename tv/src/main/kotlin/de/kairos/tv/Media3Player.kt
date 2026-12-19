@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package de.kairos.tv

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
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
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private val TV_SPEED_PRESETS = listOf(
    0.5f to "0,5×",
    0.75f to "0,75×",
    0.95f to "0,95× (Kino-Tempo)",
    1.0f to "1,0× (Normal)",
    1.25f to "1,25×",
    1.5f to "1,5×",
    1.75f to "1,75×",
    2.0f to "2,0×",
)

@Composable
internal fun KairosPlayer(
    title: String,
    sources: List<PlaybackSource>,
    initialPositionMs: Long = 0,
    initialProgressFraction: Float? = null,
    segments: List<PlaybackSegment> = emptyList(),
    episodes: List<PlaybackEpisode> = emptyList(),
    hasNext: Boolean = false,
    upNextInfo: UpNextEpisodeInfo? = null,
    autoPlayNext: Boolean = true,
    nightModeEnabled: Boolean = false,
    playbackSpeed: Float = 1.0f,
    notice: String? = null,
    onNightModeChanged: (Boolean) -> Unit = {},
    onPlaybackSpeedChanged: (Float) -> Unit = {},
    onPrepareNextEpisode: () -> Unit = {},
    onProgress: (PlaybackEvent, PlaybackProgress) -> Unit = { _, _ -> },
    onNext: () -> Unit = {},
    onEpisode: (String) -> Unit = {},
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val currentSources by rememberUpdatedState(sources)
    val progressCallback by rememberUpdatedState(onProgress)
    val nextCallback by rememberUpdatedState(onNext)
    val prepareNextCallback by rememberUpdatedState(onPrepareNextEpisode)
    var currentSpeed by remember { mutableFloatStateOf(playbackSpeed.coerceIn(0.5f, 2.0f)) }

    val nightModeProcessor = remember { NightModeAudioProcessor(initialEnabled = nightModeEnabled) }
    val player = remember(context, nightModeProcessor) {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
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
            setPlaybackParameters(PlaybackParameters(currentSpeed))
        }
    }
    var selectedSource by remember { mutableStateOf<PlaybackSource?>(null) }
    var failedIds by remember { mutableStateOf(emptySet<String>()) }
    var requestedPositionMs by remember { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var resumeFraction by remember {
        mutableStateOf(initialProgressFraction?.takeIf { initialPositionMs <= 0L && it > 0f && it < 1f })
    }
    var positionMs by remember { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var nightModeRequested by remember { mutableStateOf(nightModeEnabled) }
    val nightModeStatus = if (nightModeRequested) NightModeStatus.ACTIVE else NightModeStatus.OFF
    var hudNotice by remember { mutableStateOf<String?>(null) }
    var hudNoticeTick by remember { mutableIntStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var openOnTimeline by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf<PlayerMenu?>(null) }
    var upNextDismissed by remember { mutableStateOf(false) }
    var upNextCountdownSec by remember { mutableIntStateOf(0) }
    var upNextCountdownTotalSec by remember { mutableIntStateOf(15) }
    var nextTriggered by remember { mutableStateOf(false) }
    var preloadTriggered by remember { mutableStateOf(false) }
    // Spulen auf der Zeitleiste wird erst gesammelt und nach kurzer Pause (oder OK) angewendet,
    // damit nicht jeder Tastendruck einen eigenen Seek mit Nachladen auslöst.
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var scrubTick by remember { mutableIntStateOf(0) }
    var timelineFocused by remember { mutableStateOf(false) }
    val videoFocus = remember { FocusRequester() }

    fun showControls() {
        controlsVisible = true
        interaction++
    }

    fun toggleNightMode() {
        val next = !nightModeRequested
        nightModeRequested = next
        nightModeProcessor.enabled = next
        onNightModeChanged(next)
        hudNotice = if (next) "Nachtmodus aktiviert" else "Nachtmodus deaktiviert"
        hudNoticeTick++
        interaction++
    }

    fun startSource(source: PlaybackSource, startMs: Long, play: Boolean) {
        selectedSource = source
        requestedPositionMs = startMs
        positionMs = startMs
        durationMs = 0
        ready = false
        buffering = true
        ended = false
        error = null
        tracks = Tracks.EMPTY
        upNextDismissed = false
        upNextCountdownSec = 0
        nextTriggered = false
        scrubMs = null
        val uri = Uri.parse(source.url)
        val http = OkHttpDataSource.Factory(KairosNetworkConfig.mediaClient)
            .setDefaultRequestProperties(source.headers)
        val subtitles = source.subtitles
            .filter { source.headers.isEmpty() || sameOrigin(uri, Uri.parse(it.url)) }
            .map {
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.url))
                    .setMimeType(it.mimeType).setLanguage(it.language).setLabel(it.label).build()
            }
        val media = MediaItem.Builder().setMediaId(source.id).setUri(uri)
            .setMimeType(source.mimeType).setSubtitleConfigurations(subtitles).build()
        val mediaSource = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)).createMediaSource(media)
        player.setMediaSource(mediaSource, startMs)
        player.setPlaybackParameters(PlaybackParameters(currentSpeed))
        player.playWhenReady = play
        player.prepare()
    }

    LaunchedEffect(nightModeEnabled) {
        nightModeRequested = nightModeEnabled
        nightModeProcessor.enabled = nightModeEnabled
    }
    LaunchedEffect(hudNoticeTick) {
        if (hudNotice != null) {
            delay(2_400L)
            hudNotice = null
        }
    }
    LaunchedEffect(playbackSpeed) {
        val clamped = playbackSpeed.coerceIn(0.5f, 2.0f)
        currentSpeed = clamped
        player.setPlaybackParameters(PlaybackParameters(clamped))
    }
    LaunchedEffect(notice) { if (!notice.isNullOrBlank()) showControls() }

    DisposableEffect(player, context) {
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

        fun emit(event: PlaybackEvent) {
            readProgress()
            progressCallback(event, PlaybackProgress(positionMs, durationMs))
        }

        fun stop() {
            if (!sentStop && (reportedPlaying || ready)) {
                emit(PlaybackEvent.STOP)
                sentStop = true
                reportedPlaying = false
            }
        }

        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying && !reportedPlaying) {
                    restoreFraction()
                    resumeFraction = null
                    reportedPlaying = true
                    sentStop = false
                    emit(PlaybackEvent.START)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reportedPlaying && player.playbackState != Player.STATE_ENDED &&
                    player.playerError == null) {
                    reportedPlaying = false
                    emit(PlaybackEvent.PAUSE)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
                    ready = true
                    if (state == Player.STATE_READY && !reportedPlaying) restoreFraction()
                    readProgress()
                }
                if (state == Player.STATE_ENDED) {
                    stop()
                    ended = true
                    showControls()
                }
            }

            override fun onTracksChanged(value: Tracks) { tracks = value }

            override fun onPlayerError(failure: PlaybackException) {
                val lastPosition = if (ready) player.currentPosition.coerceAtLeast(0L) else requestedPositionMs
                selectedSource?.let { failedIds = failedIds + it.id }
                val alternative = nextPlaybackSource(currentSources, failedIds)
                if (alternative != null) {
                    startSource(alternative, lastPosition, true)
                } else {
                    error = "Quelle konnte nicht abgespielt werden (" + failure.errorCodeName + ")."
                    showControls()
                }
            }
        }
        player.addListener(listener)
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycle?.addObserver(lifecycleObserver)
        onDispose {
            lifecycle?.removeObserver(lifecycleObserver)
            stop()
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(sources) {
        when {
            selectedSource == null -> sources.firstOrNull()?.let { startSource(it, requestedPositionMs, true) }
            error != null -> nextPlaybackSource(sources, failedIds)?.let { startSource(it, positionMs, true) }
        }
    }

    LaunchedEffect(player) {
        var elapsed = 0
        while (true) {
            delay(500)
            if (ready) {
                positionMs = player.currentPosition.coerceAtLeast(0L)
                player.duration.takeIf { it > 0L }?.let { durationMs = it }
            }
            if (player.isPlaying) {
                elapsed++
                if (elapsed >= 30) {
                    progressCallback(PlaybackEvent.PROGRESS, PlaybackProgress(positionMs, durationMs))
                    elapsed = 0
                }
            } else elapsed = 0
        }
    }

    val upNextTriggerMs = remember(segments, durationMs) {
        resolveUpNextTriggerMs(segments, durationMs)
    }
    val inCreditsWindow = upNextTriggerMs != null && durationMs > 0L && positionMs >= upNextTriggerMs
    val inUpNextWindow = ended || inCreditsWindow
    val showUpNext = hasNext && upNextInfo != null && !upNextDismissed && error == null && inUpNextWindow

    // Hintergrundvorbereitung für die nächste Folge genau einmal pro Sitzung starten, sobald der
    // Preload-Schwellenwert (70 % / 180 s vor Ende / 90 s vor Abspann) oder UpNext erreicht wird.
    LaunchedEffect(hasNext, ready, ended, inCreditsWindow, positionMs / 2_000L, durationMs, upNextTriggerMs) {
        if (!preloadTriggered && hasNext && ready && (
                ended ||
                    inCreditsWindow ||
                    shouldStartNextEpisodePreload(positionMs, durationMs, upNextTriggerMs)
                )
        ) {
            preloadTriggered = true
            prepareNextCallback()
        }
    }

    fun playNext() {
        if (nextTriggered) return
        nextTriggered = true
        upNextCountdownSec = 0
        if (ready && durationMs > 0L) {
            val currentPos = player.currentPosition.coerceAtLeast(0L)
            positionMs = currentPos
            progressCallback(PlaybackEvent.PROGRESS, PlaybackProgress(currentPos, durationMs))
        }
        nextCallback()
    }

    LaunchedEffect(controlsVisible, interaction, playing, ended, error, menu) {
        if (controlsVisible && playing && !ended && error == null && menu == null) {
            delay(5_000)
            controlsVisible = false
            openOnTimeline = false
        }
    }
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) {
            withFrameNanos { }
            videoFocus.focusSafely()
        }
    }

    val playingState by rememberUpdatedState(playing)
    val endedState by rememberUpdatedState(ended)
    val menuOpenState by rememberUpdatedState(menu != null)
    val scrubbingState by rememberUpdatedState(scrubMs != null)

    LaunchedEffect(showUpNext, autoPlayNext) {
        if (!showUpNext || !autoPlayNext) {
            upNextCountdownSec = 0
            return@LaunchedEffect
        }
        val remainingSec = if (!endedState && durationMs > positionMs) {
            ((durationMs - positionMs) / 1_000L).toInt()
        } else {
            15
        }
        val initialSeconds = if (!endedState && remainingSec > 5) {
            minOf(15, remainingSec).coerceAtLeast(8)
        } else {
            15
        }
        upNextCountdownTotalSec = initialSeconds
        var remaining = initialSeconds
        upNextCountdownSec = remaining
        while (remaining > 0) {
            delay(1_000L)
            if ((playingState || endedState) && !menuOpenState && !scrubbingState) {
                remaining--
                upNextCountdownSec = remaining
            }
        }
        playNext()
    }

    BackHandler {
        when {
            menu != null -> menu = null
            scrubMs != null -> scrubMs = null
            showUpNext -> upNextDismissed = true
            else -> onClose()
        }
    }

    fun seekTo(position: Long) {
        if (!player.isCurrentMediaItemSeekable) return
        val target = position.coerceIn(0L, durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
        player.seekTo(target)
        positionMs = target
        if (ended && durationMs > 0L && target < durationMs - 1_000L) {
            ended = false
        }
        if (upNextTriggerMs != null && target < upNextTriggerMs) {
            upNextDismissed = false
            upNextCountdownSec = 0
            nextTriggered = false
        }
    }

    fun seekBy(deltaMs: Long) = seekTo(player.currentPosition + deltaMs)

    /** Verschiebt die Spul-Vorschau; ohne bekannte Dauer wird direkt gesprungen. */
    fun scrub(direction: Int, repeatCount: Int) {
        if (durationMs <= 0L || !player.isCurrentMediaItemSeekable) {
            seekBy(if (direction < 0) -10_000L else 30_000L)
            return
        }
        val base = scrubMs ?: positionMs
        scrubMs = (base + direction * scrubStepMs(repeatCount)).coerceIn(0L, durationMs)
        scrubTick++
    }

    fun commitScrub() {
        val target = scrubMs ?: return
        scrubMs = null
        seekTo(target)
    }

    LaunchedEffect(scrubTick) {
        if (scrubMs != null) {
            delay(900)
            commitScrub()
        }
    }

    fun togglePlayback() {
        showControls()
        when {
            ended -> selectedSource?.let { startSource(it, 0L, true) }
            error != null -> {
                failedIds = emptySet()
                selectedSource?.let { startSource(it, positionMs, true) }
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    val keepAwake = (playing || buffering) && !ended && error == null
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

    val segment = if (ended || error != null) null else findActiveSegment(segments, positionMs, durationMs)
    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { key ->
            if (key.type != KeyEventType.KeyDown || menu != null) return@onPreviewKeyEvent false
            // Zurück-, Escape- und Lautstärketasten dürfen niemals die Zeitleiste aufblenden
            if (key.key == Key.Back || key.key == Key.Escape ||
                key.key == Key.VolumeUp || key.key == Key.VolumeDown || key.key == Key.VolumeMute
            ) {
                return@onPreviewKeyEvent false
            }
            val wasHidden = !controlsVisible
            val okKey = key.key == Key.DirectionCenter || key.key == Key.Enter || key.key == Key.NumPadEnter
            // Ist UpNext eingeblendet und die Steuerung ausgeblendet, startet OK direkt die nächste Folge.
            if (wasHidden && okKey && showUpNext) {
                if (key.nativeKeyEvent.repeatCount == 0) playNext()
                return@onPreviewKeyEvent true
            }
            // Wie bei Netflix: Ist „Intro überspringen“ eingeblendet, löst OK es direkt aus.
            if (wasHidden && okKey && segment != null) {
                if (key.nativeKeyEvent.repeatCount == 0) segment.endMs?.let(::seekTo)
                return@onPreviewKeyEvent true
            }
            val repeat = key.nativeKeyEvent.repeatCount
            val seekKey = key.key == Key.DirectionLeft || key.key == Key.DirectionRight ||
                key.key == Key.MediaRewind || key.key == Key.MediaFastForward
            if (wasHidden) openOnTimeline = seekKey
            showControls()
            when (key.key) {
                Key.MediaPlayPause -> { togglePlayback(); true }
                Key.MediaPlay -> { if (ended || error != null) togglePlayback() else player.play(); true }
                Key.MediaPause -> { player.pause(); true }
                Key.MediaFastForward -> { scrub(1, repeat); true }
                Key.MediaRewind -> { scrub(-1, repeat); true }
                Key.MediaNext -> { if (hasNext) playNext(); true }
                Key.DirectionLeft -> if (wasHidden || timelineFocused) { scrub(-1, repeat); true } else false
                Key.DirectionRight -> if (wasHidden || timelineFocused) { scrub(1, repeat); true } else false
                // Ausgeblendet: OK pausiert/startet sofort, Hoch/Runter zeigt nur die Steuerung.
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                    if (wasHidden && repeat == 0) togglePlayback()
                    wasHidden
                }
                Key.DirectionUp, Key.DirectionDown -> wasHidden
                else -> false
            }
        },
    ) {
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    isFocusable = false
                    isClickable = false
                    keepScreenOn = keepAwake
                    this.player = player
                }
            },
            update = { it.keepScreenOn = keepAwake },
            modifier = Modifier.fillMaxSize(),
            onReset = null,
            onRelease = {
                it.keepScreenOn = false
                it.player = null
            },
        )
        Box(Modifier.fillMaxSize().focusRequester(videoFocus).focusable(enabled = !controlsVisible))
        PlayerOverlay(
            title = title,
            source = selectedSource?.label,
            positionMs = positionMs,
            durationMs = durationMs,
            scrubMs = scrubMs,
            playing = playing,
            loading = buffering && !ended && error == null && sources.isNotEmpty(),
            error = error ?: if (sources.isEmpty()) "Keine abspielbare Quelle gefunden." else null,
            notice = notice,
            hudNotice = hudNotice,
            ended = ended,
            visible = controlsVisible,
            openOnTimeline = openOnTimeline,
            hasNext = hasNext,
            hasEpisodes = episodes.isNotEmpty(),
            upNextInfo = upNextInfo,
            showUpNext = showUpNext,
            upNextCountdownSec = upNextCountdownSec,
            upNextCountdownTotalSec = upNextCountdownTotalSec,
            segment = segment,
            nightMode = nightModeStatus,
            playbackSpeed = currentSpeed,
            menu = menu,
            onShowControls = ::showControls,
            onPlayPause = ::togglePlayback,
            onSeek = ::seekBy,
            onSeekTo = ::seekTo,
            onCommitScrub = ::commitScrub,
            onTimelineFocus = { timelineFocused = it },
            onSkip = { segment?.endMs?.let(::seekTo) },
            onMenu = {
                menu = it
                showControls()
            },
            onToggleNightMode = ::toggleNightMode,
            onDismissUpNext = { upNextDismissed = true },
            onNext = ::playNext,
        )
        menu?.let { selectedMenu ->
            val options = when (selectedMenu) {
                PlayerMenu.SOURCES -> sources.map { source ->
                    val label = if (source.id in failedIds) source.label + " (fehlgeschlagen)" else source.label
                    PlayerOption(label, source.id == selectedSource?.id) {
                        failedIds = emptySet()
                        startSource(source, if (ended) 0L else positionMs, player.playWhenReady || error != null)
                    }
                }
                PlayerMenu.EPISODES -> episodes.map { episode ->
                    PlayerOption(episode.title, episode.active) {
                        if (!episode.active) onEpisode(episode.id)
                    }
                }
                PlayerMenu.SETTINGS -> listOf(
                    PlayerOption(
                        "Wiedergabetempo · " + formatSpeedLabel(currentSpeed),
                        kotlin.math.abs(currentSpeed - 1.0f) >= 0.01f,
                        dismiss = false,
                    ) { menu = PlayerMenu.SPEED },
                    PlayerOption(
                        "Nachtmodus · " + if (nightModeStatus == NightModeStatus.ACTIVE) "An" else "Aus",
                        nightModeStatus == NightModeStatus.ACTIVE,
                        dismiss = false,
                    ) { toggleNightMode() },
                )
                PlayerMenu.SPEED -> TV_SPEED_PRESETS.map { (speed, label) ->
                    PlayerOption(label, kotlin.math.abs(currentSpeed - speed) < 0.01f) {
                        currentSpeed = speed
                        player.setPlaybackParameters(PlaybackParameters(speed))
                        onPlaybackSpeedChanged(speed)
                    }
                }
                PlayerMenu.AUDIO -> playbackTrackOptions(player, tracks, C.TRACK_TYPE_AUDIO)
                PlayerMenu.SUBTITLES -> playbackTrackOptions(player, tracks, C.TRACK_TYPE_TEXT)
            }
            // key(): beim Wechsel ins Untermenü (Einstellungen → Tempo) Fokus neu setzen.
            key(selectedMenu) {
                PlayerPicker(selectedMenu.title, options) { menu = null; showControls() }
            }
        }
    }
}

private fun sameOrigin(first: Uri, second: Uri): Boolean {
    fun Uri.effectivePort(): Int =
        if (port != -1) port else if (scheme.equals("https", ignoreCase = true)) 443 else 80
    return first.scheme.equals(second.scheme, ignoreCase = true) &&
        first.host != null && first.host.equals(second.host, ignoreCase = true) &&
        first.effectivePort() == second.effectivePort()
}
