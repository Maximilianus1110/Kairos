@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.kairos.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal enum class PlayerMenu(val title: String) {
    SOURCES("Quelle wählen"),
    EPISODES("Episode wählen"),
    SPEED("Geschwindigkeit"),
    AUDIO("Tonspur"),
    SUBTITLES("Untertitel"),
}

internal data class PlayerOption(val label: String, val selected: Boolean, val apply: () -> Unit)

private data class OsdAction(
    val id: String,
    val label: String,
    val symbol: TvSymbol,
    val active: Boolean = false,
    val run: () -> Unit,
)

@Composable
internal fun PlayerOverlay(
    title: String,
    source: String?,
    positionMs: Long,
    durationMs: Long,
    playing: Boolean,
    loading: Boolean,
    error: String?,
    notice: String?,
    ended: Boolean,
    visible: Boolean,
    openOnTimeline: Boolean,
    hasNext: Boolean,
    hasEpisodes: Boolean,
    countdown: Int,
    segment: PlaybackSegment?,
    nightMode: NightModeStatus,
    playbackSpeed: Float,
    menu: PlayerMenu?,
    onShowControls: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkip: () -> Unit,
    onMenu: (PlayerMenu) -> Unit,
    onNightMode: () -> Unit,
    onCancelNext: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    val timeline = remember { FocusRequester() }
    val speedChanged = kotlin.math.abs(playbackSpeed - 1.0f) >= 0.01f
    val speedText = formatSpeedLabel(playbackSpeed)
    val currentClock = rememberLiveClock()
    val finishClock = remember(positionMs / 15_000L, durationMs, playbackSpeed) {
        if (durationMs > positionMs && durationMs > 0L) {
            val remainingAdjustedMs = ((durationMs - positionMs) / playbackSpeed.coerceAtLeast(0.5f)).toLong()
            formatCurrentTime(remainingAdjustedMs)
        } else {
            null
        }
    }

    val actions = buildList {
        val label = when {
            ended -> "Von Anfang an"
            error != null -> "Erneut versuchen"
            playing -> "Pause"
            else -> "Wiedergabe"
        }
        val icon = when {
            ended || error != null -> TvSymbol.REPLAY
            playing -> TvSymbol.PAUSE
            else -> TvSymbol.PLAY
        }
        add(OsdAction("play", label, icon, run = onPlayPause))
        if (!ended && error == null) {
            add(OsdAction("back", "10 Sekunden zurück", TvSymbol.REWIND) { onSeek(-10_000) })
            add(OsdAction("forward", "30 Sekunden vor", TvSymbol.FORWARD) { onSeek(30_000) })
        }
        if (hasNext) add(OsdAction("next", "Nächste Folge", TvSymbol.NEXT, run = onNext))
        if (hasEpisodes) add(OsdAction("episodes", "Episoden", TvSymbol.EPISODES) { onMenu(PlayerMenu.EPISODES) })
        add(OsdAction("sources", "Quellen", TvSymbol.SOURCES) { onMenu(PlayerMenu.SOURCES) })
        add(OsdAction("speed", "Tempo · $speedText", TvSymbol.SPEED, active = speedChanged) { onMenu(PlayerMenu.SPEED) })
        add(OsdAction("audio", "Tonspur", TvSymbol.AUDIO) { onMenu(PlayerMenu.AUDIO) })
        add(OsdAction("subtitles", "Untertitel", TvSymbol.SUBTITLES) { onMenu(PlayerMenu.SUBTITLES) })
        if (nightMode != NightModeStatus.UNAVAILABLE) {
            add(
                OsdAction(
                    "night",
                    if (nightMode == NightModeStatus.ACTIVE) "Nachtmodus an" else "Nachtmodus aus",
                    TvSymbol.MOON,
                    nightMode == NightModeStatus.ACTIVE,
                    onNightMode
                )
            )
        }
        add(OsdAction("close", "Player schließen", TvSymbol.CLOSE, run = onClose))
    }
    val ids = actions.map(OsdAction::id)
    val requesters = remember(ids) { ids.associateWith { FocusRequester() } }
    val primary = requesters.getValue("play")
    val skipFocus = remember { FocusRequester() }
    var focusedId by remember { mutableStateOf("play") }
    val showCallback by rememberUpdatedState(onShowControls)
    val cancelAuto = countdown > 0
    val hasQuickAction = (segment != null && !ended) || cancelAuto

    LaunchedEffect(visible, menu, ended) {
        if (!visible) focusedId = "play"
        else if (menu == null) {
            val target = when {
                (openOnTimeline || focusedId == "timeline") && durationMs > 0L -> timeline
                focusedId == "quick" && hasQuickAction -> skipFocus
                else -> requesters[focusedId] ?: primary
            }
            withFrameNanos { }
            if (!target.focusSafely()) primary.focusSafely()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { showCallback() } })
        if (!visible && segment != null) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(30.dp)
                    .shadow(16.dp, RoundedCornerShape(999.dp), ambientColor = tvPrimary, spotColor = tvPrimaryLight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(tvSurfaceGlass)
                    .border(1.dp, tvPrimaryLight.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 20.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ArcticIcon(TvSymbol.NEXT, color = tvPrimaryLight, size = 13)
                TvLabel(segment.label, 14, color = tvText, weight = FontWeight.Bold)
            }
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(animationSpec = tween(240)),
            exit = fadeOut(animationSpec = tween(190)),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Obere Kino-Leiste mit Titel, Quelle, Uhrzeit & voraussichtlichem Ende (Arctic Fuse 2 Stil)
                Row(
                    Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(tvBackground.copy(alpha = 0.92f), Color.Transparent)))
                        .padding(start = 38.dp, top = 26.dp, end = 38.dp, bottom = 46.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f).padding(end = 24.dp)) {
                        TvLabel(title, 28, weight = FontWeight.Bold, lines = 2)
                        val topSub = listOfNotNull(
                            source?.takeIf(String::isNotBlank),
                            if (speedChanged) "Tempo $speedText" else null
                        ).joinToString("  ·  ")
                        if (topSub.isNotBlank()) {
                            TvLabel(topSub, 14, Modifier.padding(top = 4.dp), color = tvMuted)
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (finishClock != null) {
                            TvGlassPill(
                                text = "Endet um $finishClock",
                                accent = true,
                                textColor = tvPrimaryLight
                            )
                        }
                        TvGlassPill(
                            text = currentClock,
                            symbol = TvSymbol.CLOCK,
                            symbolColor = tvSubtle,
                            textColor = tvText
                        )
                    }
                }

                // Untere Kino-Leiste mit Timeline & Frosted-Glass-Dock
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, tvBackground.copy(alpha = 0.97f))))
                        .padding(start = 38.dp, top = 60.dp, end = 38.dp, bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hasQuickAction) {
                        val label = if (cancelAuto) "Autoplay abbrechen · $countdown s" else segment!!.label
                        TvButton(
                            text = label,
                            modifier = Modifier
                                .align(Alignment.End)
                                .focusRequester(skipFocus)
                                .focusProperties { down = if (durationMs > 0) timeline else primary },
                            primary = !cancelAuto,
                            symbol = if (cancelAuto) TvSymbol.CLOSE else TvSymbol.NEXT,
                            onFocus = { if (it) focusedId = "quick" },
                            onClick = if (cancelAuto) onCancelNext else onSkip
                        )
                    }
                    val status = error ?: notice?.takeIf(String::isNotBlank) ?: when {
                        ended -> if (cancelAuto) "Nächste Folge startet gleich …" else "Wiedergabe beendet"
                        loading -> "Stream wird geladen …"
                        else -> null
                    }
                    if (status != null) {
                        TvLabel(status, 15, color = if (error != null) tvError else tvPrimaryLight, lines = 2)
                    }
                    if (durationMs > 0L) {
                        SeekStrip(
                            positionMs, durationMs, timeline, primary, skipFocus.takeIf { hasQuickAction },
                            onShowControls, { focusedId = "timeline" }, onSeek, onSeekTo,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(tvSurfaceGlass)
                                .border(1.dp, tvBorder.copy(alpha = 0.78f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            actions.forEachIndexed { index, action ->
                                val leftKey = ids.getOrNull(index - 1)
                                val rightKey = ids.getOrNull(index + 1)
                                OsdButton(
                                    action = action,
                                    modifier = Modifier.focusRequester(requesters.getValue(action.id)).focusProperties {
                                        left = leftKey?.let(requesters::getValue) ?: FocusRequester.Cancel
                                        right = rightKey?.let(requesters::getValue) ?: FocusRequester.Cancel
                                        up = when {
                                            durationMs > 0L -> timeline
                                            hasQuickAction -> skipFocus
                                            else -> FocusRequester.Cancel
                                        }
                                        down = FocusRequester.Cancel
                                    },
                                    primary = index == 0,
                                    onFocus = {
                                        focusedId = action.id
                                        onShowControls()
                                    },
                                )
                            }
                        }

                        val caption = if (focusedId == "timeline") "Spulen (◄ −10 s / ► +30 s)" else
                            actions.firstOrNull { it.id == focusedId }?.label.orEmpty()
                        if (caption.isNotBlank()) {
                            TvGlassPill(text = caption, textColor = tvText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekStrip(
    position: Long, duration: Long, focusRequester: FocusRequester, primary: FocusRequester,
    quickAction: FocusRequester?, onInteraction: () -> Unit, onFocus: () -> Unit,
    onSeek: (Long) -> Unit, onSeekTo: (Long) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val fraction = (position.toDouble() / duration).toFloat().coerceIn(0f, 1f)
    val seekCallback by rememberUpdatedState(onSeekTo)
    val interactionCallback by rememberUpdatedState(onInteraction)
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TvLabel(timestamp(position), 13, color = if (focused) tvText else tvMuted, weight = FontWeight.Bold)
            TvLabel("-" + timestamp((duration - position).coerceAtLeast(0)), 13, color = tvMuted)
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(30.dp)
                .focusRequester(focusRequester)
                .focusProperties { down = primary; up = quickAction ?: FocusRequester.Cancel }
                .onFocusChanged {
                    focused = it.isFocused
                    if (focused) {
                        onFocus()
                        onInteraction()
                    }
                }
                .onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) false
                    else when (it.key) {
                        Key.DirectionLeft -> { onSeek(-10_000L); onInteraction(); true }
                        Key.DirectionRight -> { onSeek(30_000L); onInteraction(); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { primary.focusSafely(); true }
                        else -> false
                    }
                }
                .semantics {
                    contentDescription = "Wiedergabeposition"
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress {
                        onSeekTo((it * duration).toLong())
                        onInteraction()
                        true
                    }
                }
                .focusable()
                .pointerInput(duration) {
                    detectTapGestures { pointer ->
                        if (size.width > 0) {
                            seekCallback((pointer.x.div(size.width).coerceIn(0f, 1f) * duration).toLong())
                            interactionCallback()
                        }
                    }
                }
        ) {
            val diameter = if (focused) 17.dp else 11.dp
            val track = if (focused) 6.dp else 4.dp
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth()
                    .height(track)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (focused) 0.34f else 0.20f))
            ) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(tvProgressGradient))
            }
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = (maxWidth - diameter) * fraction)
                    .size(diameter)
                    .shadow(if (focused) 12.dp else 0.dp, CircleShape, ambientColor = tvPrimary, spotColor = tvPrimaryLight)
                    .clip(CircleShape)
                    .background(if (focused) tvPlayFill else tvPrimaryLight)
            )
        }
    }
}

@Composable
private fun OsdButton(action: OsdAction, modifier: Modifier, primary: Boolean, onFocus: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val iconColor = when {
        focused -> tvOnPlay
        action.active -> tvPrimaryLight
        else -> tvText
    }
    val fill = when {
        focused -> tvPlayFill
        action.active -> tvPrimary.copy(alpha = 0.28f)
        primary -> tvPanel
        else -> Color.White.copy(alpha = 0.08f)
    }
    val borderColor = when {
        focused -> tvPrimaryLight
        action.active -> tvPrimary.copy(alpha = 0.72f)
        else -> Color.Transparent
    }
    Box(
        modifier
            .size(if (primary) 50.dp else 42.dp)
            .shadow(if (focused) 12.dp else 0.dp, CircleShape, ambientColor = tvPrimary, spotColor = tvPrimaryLight)
            .onFocusChanged {
                focused = it.isFocused
                if (focused) onFocus()
            }
            .clip(CircleShape)
            .background(fill)
            .border(if (focused || action.active) 1.5.dp else 0.dp, borderColor, CircleShape)
            .semantics { contentDescription = action.label }
            .clickable(role = Role.Button, onClick = action.run),
        contentAlignment = Alignment.Center
    ) {
        ArcticIcon(action.symbol, iconColor, size = if (primary) 19 else 15)
    }
}

@Composable
internal fun PlayerPicker(title: String, options: List<PlayerOption>, close: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val firstFocus = remember { FocusRequester() }
        val firstIndex = remember(options.size) { options.indexOfFirst(PlayerOption::selected).coerceAtLeast(0) }
        val listState = rememberLazyListState(firstIndex)
        LaunchedEffect(Unit) {
            withFrameNanos { }
            firstFocus.focusSafely()
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(horizontal = 36.dp, vertical = 28.dp)
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .widthIn(max = 460.dp)
                    .fillMaxWidth(0.52f)
                    .shadow(24.dp, RoundedCornerShape(20.dp), ambientColor = tvPrimary, spotColor = tvPrimaryDeep)
                    .clip(RoundedCornerShape(20.dp))
                    .background(tvSurface)
                    .border(1.dp, tvBorder, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvLabel(title, 25, weight = FontWeight.Bold)
                if (options.isNotEmpty()) {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth(),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        itemsIndexed(options) { index, option ->
                            TvButton(
                                text = (if (option.selected) "✓  " else "") + option.label,
                                modifier = Modifier.fillMaxWidth().then(
                                    if (index == firstIndex) Modifier.focusRequester(firstFocus) else Modifier
                                ),
                                selected = option.selected,
                            ) {
                                option.apply()
                                close()
                            }
                        }
                    }
                } else {
                    TvLabel("Keine Auswahl verfügbar.", 15, color = tvMuted)
                    Spacer(Modifier.weight(1f))
                }
                TvButton(
                    text = "Zurück",
                    modifier = if (options.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                    symbol = TvSymbol.CLOSE,
                    onClick = close
                )
            }
        }
    }
}

internal fun FocusRequester.focusSafely(): Boolean =
    runCatching { requestFocus(); true }.getOrDefault(false)

private fun timestamp(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    val minutes = seconds / 60
    val clock = (minutes % 60).toString().padStart(2, '0') + ":" + (seconds % 60).toString().padStart(2, '0')
    return if (minutes >= 60) (minutes / 60).toString() + ":" + clock else clock
}
