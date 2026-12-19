@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.kairos.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    SETTINGS("Einstellungen"),
    SPEED("Geschwindigkeit"),
    AUDIO("Tonspur"),
    SUBTITLES("Untertitel"),
}

/** [dismiss] = false hält das Auswahlfenster nach der Aktion offen (z. B. Umschalter oder Untermenü). */
internal data class PlayerOption(
    val label: String,
    val selected: Boolean,
    val dismiss: Boolean = true,
    val apply: () -> Unit,
)

private data class OsdAction(
    val id: String,
    val label: String,
    val symbol: TvSymbol,
    val active: Boolean = false,
    val run: () -> Unit,
)

/** Schrittweite beim Spulen auf der Zeitleiste – beschleunigt, je länger die Taste gehalten wird. */
internal fun scrubStepMs(repeatCount: Int): Long = when {
    repeatCount < 4 -> 10_000L
    repeatCount < 12 -> 30_000L
    repeatCount < 24 -> 60_000L
    else -> 120_000L
}

@Composable
internal fun PlayerOverlay(
    title: String,
    source: String?,
    positionMs: Long,
    durationMs: Long,
    scrubMs: Long?,
    playing: Boolean,
    loading: Boolean,
    error: String?,
    notice: String?,
    hudNotice: String? = null,
    ended: Boolean,
    visible: Boolean,
    openOnTimeline: Boolean,
    hasNext: Boolean,
    hasEpisodes: Boolean,
    upNextInfo: UpNextEpisodeInfo? = null,
    showUpNext: Boolean = false,
    upNextCountdownSec: Int = 0,
    upNextCountdownTotalSec: Int = 15,
    segment: PlaybackSegment?,
    nightMode: NightModeStatus,
    playbackSpeed: Float,
    menu: PlayerMenu?,
    onShowControls: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onCommitScrub: () -> Unit,
    onTimelineFocus: (Boolean) -> Unit,
    onSkip: () -> Unit,
    onMenu: (PlayerMenu) -> Unit,
    onToggleNightMode: () -> Unit,
    onDismissUpNext: () -> Unit,
    onNext: () -> Unit,
) {
    val timeline = remember { FocusRequester() }
    val speedChanged = kotlin.math.abs(playbackSpeed - 1.0f) >= 0.01f
    val speedText = formatSpeedLabel(playbackSpeed)
    val nightModeActive = nightMode == NightModeStatus.ACTIVE
    val currentClock = rememberLiveClock()
    val finishClock = remember(positionMs / 15_000L, durationMs, playbackSpeed) {
        if (durationMs > positionMs && durationMs > 0L) {
            val remainingAdjustedMs = ((durationMs - positionMs) / playbackSpeed.coerceAtLeast(0.5f)).toLong()
            formatCurrentTime(remainingAdjustedMs)
        } else {
            null
        }
    }

    // Linke Gruppe: reine Wiedergabesteuerung (wie in der Vorlage: Play · Zurück · Vor).
    val playbackActions = buildList {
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
            add(OsdAction("back", "−10 s", TvSymbol.REWIND) { onSeek(-10_000) })
            add(OsdAction("forward", "+30 s", TvSymbol.FORWARD) { onSeek(30_000) })
        }
        if (hasNext) add(OsdAction("next", "Nächste Folge", TvSymbol.NEXT, run = onNext))
    }
    // Rechte Gruppe: Optionen inkl. direktem Nachtmodus-Schnellschalter.
    val optionActions = buildList {
        if (hasEpisodes) add(OsdAction("episodes", "Episoden", TvSymbol.EPISODES) { onMenu(PlayerMenu.EPISODES) })
        add(OsdAction("sources", "Quellen", TvSymbol.SOURCES) { onMenu(PlayerMenu.SOURCES) })
        add(OsdAction("audio", "Tonspur", TvSymbol.AUDIO) { onMenu(PlayerMenu.AUDIO) })
        add(OsdAction("subtitles", "Untertitel", TvSymbol.SUBTITLES) { onMenu(PlayerMenu.SUBTITLES) })
        add(
            OsdAction(
                id = "nightmode",
                label = if (nightModeActive) "Nachtmodus · An" else "Nachtmodus · Aus",
                symbol = TvSymbol.MOON,
                active = nightModeActive,
                run = onToggleNightMode,
            )
        )
        add(
            OsdAction(
                "settings", "Einstellungen", TvSymbol.SETTINGS,
                active = speedChanged,
            ) { onMenu(PlayerMenu.SETTINGS) }
        )
    }
    val actions = playbackActions + optionActions
    val ids = actions.map(OsdAction::id)
    val requesters = remember(ids) { ids.associateWith { FocusRequester() } }
    val primary = requesters.getValue("play")
    val skipFocus = remember { FocusRequester() }
    val upNextPlayFocus = remember { FocusRequester() }
    val upNextDismissFocus = remember { FocusRequester() }
    var focusedId by remember { mutableStateOf("play") }
    var lastButtonId by remember { mutableStateOf("play") }
    val showCallback by rememberUpdatedState(onShowControls)
    val hasUpNextCard = showUpNext && upNextInfo != null
    val hasSkipAction = segment != null && !ended && !hasUpNextCard
    val aboveTimelineFocus = when {
        hasUpNextCard -> upNextPlayFocus
        hasSkipAction -> skipFocus
        else -> null
    }
    val lastButton = requesters[lastButtonId] ?: primary

    LaunchedEffect(visible, menu, ended, hasUpNextCard) {
        if (!visible) {
            focusedId = "play"
            lastButtonId = "play"
        } else if (menu == null) {
            val target = when {
                ended && hasUpNextCard -> upNextPlayFocus
                (openOnTimeline || focusedId == "timeline") && durationMs > 0L -> timeline
                focusedId == "upnext_play" && hasUpNextCard -> upNextPlayFocus
                focusedId == "upnext_dismiss" && hasUpNextCard -> upNextDismissFocus
                focusedId == "quick" && hasSkipAction -> skipFocus
                else -> requesters[focusedId] ?: primary
            }
            withFrameNanos { }
            if (!target.focusSafely()) primary.focusSafely()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { showCallback() } })

        // Lade-Ring in der Bildmitte – auch bei ausgeblendeter Steuerung sichtbar.
        if (loading && error == null) {
            LoadingRing(Modifier.align(Alignment.Center))
        }

        // Flüchtiger HUD-Statushinweis (z. B. „Nachtmodus aktiviert“ / „Nachtmodus deaktiviert“).
        AnimatedVisibility(
            visible = !hudNotice.isNullOrBlank(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp),
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(200)) { -it / 2 },
        ) {
            val text = hudNotice.orEmpty()
            val isNightHud = text.contains("Nachtmodus", ignoreCase = true)
            Row(
                Modifier
                    .shadow(20.dp, RoundedCornerShape(999.dp), ambientColor = tvPrimary, spotColor = tvPrimaryLight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(tvSurface.copy(alpha = 0.92f))
                    .border(
                        width = 1.dp,
                        color = if (isNightHud && nightModeActive) tvPrimaryLight.copy(alpha = 0.72f) else tvBorderLight,
                        shape = RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (isNightHud) {
                    ArcticIcon(
                        TvSymbol.MOON,
                        color = if (nightModeActive) tvPrimaryLight else tvSubtle,
                        size = 15,
                    )
                }
                TvLabel(text, 15, color = tvText, weight = FontWeight.Bold)
            }
        }

        // Skip-Pille (Intro / Rückblick) bei ausgeblendeter Steuerung.
        if (!visible && segment != null && !hasUpNextCard) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(30.dp)
                    .shadow(16.dp, RoundedCornerShape(999.dp), ambientColor = tvPrimary, spotColor = tvPrimaryLight)
                    .clip(RoundedCornerShape(999.dp))
                    .background(tvSurfaceGlass)
                    .border(1.dp, tvPrimaryLight.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                    .padding(start = 8.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                KeyHint("OK")
                ArcticIcon(TvSymbol.NEXT, color = tvPrimaryLight, size = 13)
                TvLabel(segment.label, 14, color = tvText, weight = FontWeight.Bold)
            }
        }

        // UpNext-Karte bei ausgeblendeter Steuerung (schwebend unten rechts mit [OK]-Direktstart).
        AnimatedVisibility(
            visible = !visible && hasUpNextCard,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(30.dp),
            enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 4 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 4 },
        ) {
            upNextInfo?.let { info ->
                UpNextCard(
                    info = info,
                    countdownSec = upNextCountdownSec,
                    countdownTotalSec = upNextCountdownTotalSec,
                    countdownPaused = upNextCountdownSec > 0 && !playing && !ended,
                    interactive = false,
                    playFocusRequester = upNextPlayFocus,
                    dismissFocusRequester = upNextDismissFocus,
                    downFocusRequester = null,
                    onFocusId = {},
                    onPlayNow = onNext,
                    onDismiss = onDismissUpNext,
                )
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
                            if (speedChanged) "Tempo $speedText" else null,
                            if (nightModeActive) "Nachtmodus" else null,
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

                // Großer Glas-Play-Button in der Mitte, solange pausiert ist (Vorlage).
                AnimatedVisibility(
                    visible = !playing && !loading && error == null && !ended,
                    modifier = Modifier.align(Alignment.Center),
                    enter = fadeIn(tween(200)) + scaleIn(tween(200), initialScale = 0.8f),
                    exit = fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.8f),
                ) {
                    CenterPlayBadge()
                }

                // Untere Kino-Leiste: UpNext / Skip, Status, Zeitleiste über voller Breite, darunter die Steuerleiste.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, tvBackground.copy(alpha = 0.97f))))
                        .padding(start = 38.dp, top = 48.dp, end = 38.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showUpNext && upNextInfo != null) {
                        Box(Modifier.align(Alignment.End).padding(bottom = 4.dp)) {
                            UpNextCard(
                                info = upNextInfo,
                                countdownSec = upNextCountdownSec,
                                countdownTotalSec = upNextCountdownTotalSec,
                                countdownPaused = upNextCountdownSec > 0 && !playing && !ended,
                                interactive = true,
                                playFocusRequester = upNextPlayFocus,
                                dismissFocusRequester = upNextDismissFocus,
                                downFocusRequester = if (durationMs > 0L) timeline else lastButton,
                                onFocusId = { id ->
                                    focusedId = id
                                    onShowControls()
                                },
                                onPlayNow = onNext,
                                onDismiss = onDismissUpNext,
                            )
                        }
                    } else if (hasSkipAction) {
                        TvButton(
                            text = segment!!.label,
                            modifier = Modifier
                                .align(Alignment.End)
                                .focusRequester(skipFocus)
                                .focusProperties { down = if (durationMs > 0L) timeline else lastButton },
                            primary = true,
                            symbol = TvSymbol.NEXT,
                            onFocus = { if (it) focusedId = "quick" },
                            onClick = onSkip
                        )
                    }
                    val status = error ?: notice?.takeIf(String::isNotBlank) ?: when {
                        ended && !hasUpNextCard -> "Wiedergabe beendet"
                        loading -> "Stream wird geladen …"
                        else -> null
                    }
                    if (status != null) {
                        TvLabel(status, 15, color = if (error != null) tvError else tvPrimaryLight, lines = 2)
                    }
                    if (durationMs > 0L) {
                        SeekStrip(
                            position = positionMs,
                            duration = durationMs,
                            scrub = scrubMs,
                            focusRequester = timeline,
                            down = lastButton,
                            up = aboveTimelineFocus,
                            onInteraction = onShowControls,
                            onFocus = { focused ->
                                if (focused) focusedId = "timeline"
                                onTimelineFocus(focused)
                            },
                            onSeekTo = onSeekTo,
                            onOk = { if (scrubMs != null) onCommitScrub() else onPlayPause() },
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        @Composable
                        fun ActionButton(action: OsdAction) {
                            val index = ids.indexOf(action.id)
                            val leftKey = ids.getOrNull(index - 1)
                            val rightKey = ids.getOrNull(index + 1)
                            OsdButton(
                                action = action,
                                modifier = Modifier.focusRequester(requesters.getValue(action.id)).focusProperties {
                                    left = leftKey?.let(requesters::getValue) ?: FocusRequester.Cancel
                                    right = rightKey?.let(requesters::getValue) ?: FocusRequester.Cancel
                                    up = when {
                                        durationMs > 0L -> timeline
                                        aboveTimelineFocus != null -> aboveTimelineFocus
                                        else -> FocusRequester.Cancel
                                    }
                                    down = FocusRequester.Cancel
                                },
                                primary = action.id == "play",
                                onFocus = {
                                    focusedId = action.id
                                    lastButtonId = action.id
                                    onShowControls()
                                },
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            playbackActions.forEach { ActionButton(it) }
                        }
                        if (durationMs > 0L) {
                            Row(Modifier.padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                                TvLabel(timestamp(scrubMs ?: positionMs), 15, color = tvText, weight = FontWeight.Bold)
                                TvLabel("  /  " + timestamp(durationMs), 15, color = tvSubtle)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            optionActions.forEach { ActionButton(it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpNextCard(
    info: UpNextEpisodeInfo,
    countdownSec: Int,
    countdownTotalSec: Int,
    countdownPaused: Boolean,
    interactive: Boolean,
    playFocusRequester: FocusRequester,
    dismissFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester?,
    onFocusId: (String) -> Unit,
    onPlayNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cardShape = RoundedCornerShape(20.dp)
    val accentBorder = if (info.isSeasonTransition) tvPrimaryLight.copy(alpha = 0.72f) else tvPrimary.copy(alpha = 0.58f)
    Column(
        Modifier
            .width(452.dp)
            .shadow(28.dp, cardShape, ambientColor = tvPrimary, spotColor = tvPrimaryDeep)
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        tvSurface.copy(alpha = 0.96f),
                        tvPanel.copy(alpha = 0.94f),
                    )
                )
            )
            .border(1.2.dp, accentBorder, cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(152.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, tvBorderLight, RoundedCornerShape(12.dp))
            ) {
                TvArtwork(
                    address = info.stillUrl,
                    modifier = Modifier.fillMaxSize(),
                    wide = true,
                    contentDescription = info.title,
                )
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(tvBackground.copy(alpha = 0.82f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    TvLabel(info.episodeCode, 11, color = tvPrimaryLight, weight = FontWeight.Bold)
                }
            }

            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvGlassPill(
                        text = if (info.isSeasonTransition) "Neue Staffel" else "Nächste Episode",
                        symbol = if (info.isSeasonTransition) TvSymbol.STAR else TvSymbol.NEXT,
                        symbolColor = if (info.isSeasonTransition) tvWarning else tvPrimaryLight,
                        textColor = tvText,
                        accent = info.isSeasonTransition,
                    )
                }
                TvLabel(
                    text = "${info.episodeCode} · ${info.title}",
                    size = 16,
                    color = tvText,
                    weight = FontWeight.Bold,
                    lines = 2,
                )
                when (info.preloadStatus) {
                    PreloadStatus.READY -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ArcticIcon(TvSymbol.CHECK, color = tvSuccess, size = 11)
                        TvLabel("Sofort bereit", 12, color = tvSuccess, weight = FontWeight.Bold)
                    }

                    PreloadStatus.RESOLVING -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ArcticIcon(TvSymbol.REFRESH, color = tvPrimaryLight, size = 11)
                        TvLabel("Wird vorbereitet …", 12, color = tvPrimaryLight, weight = FontWeight.Medium)
                    }

                    PreloadStatus.IDLE, PreloadStatus.FAILED -> Unit
                }
            }
        }

        if (countdownSec > 0) {
            val total = countdownTotalSec.coerceAtLeast(1)
            val targetProgress = (1f - countdownSec.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            val animatedProgress by animateFloatAsState(
                targetValue = targetProgress,
                animationSpec = tween(durationMillis = 450, easing = LinearEasing),
                label = "upnext_countdown_progress",
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvLabel(
                        text = if (countdownPaused) "Autoplay pausiert · $countdownSec s"
                        else "Startet automatisch in $countdownSec s",
                        size = 12,
                        color = if (countdownPaused) tvWarning else tvMuted,
                        weight = FontWeight.Medium,
                    )
                    TvLabel("$countdownSec s", 12, color = tvPrimaryLight, weight = FontWeight.Bold)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(animatedProgress.coerceAtLeast(0.04f))
                            .fillMaxHeight()
                            .background(tvProgressGradient)
                    )
                }
            }
        }

        if (interactive) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvButton(
                    text = "Jetzt abspielen",
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(playFocusRequester)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = dismissFocusRequester
                            up = FocusRequester.Cancel
                            down = downFocusRequester ?: FocusRequester.Cancel
                        },
                    primary = true,
                    pill = true,
                    symbol = TvSymbol.PLAY,
                    onFocus = { if (it) onFocusId("upnext_play") },
                    onClick = onPlayNow,
                )
                TvButton(
                    text = "Abbrechen",
                    modifier = Modifier
                        .focusRequester(dismissFocusRequester)
                        .focusProperties {
                            left = playFocusRequester
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = downFocusRequester ?: FocusRequester.Cancel
                        },
                    pill = true,
                    symbol = TvSymbol.CLOSE,
                    onFocus = { if (it) onFocusId("upnext_dismiss") },
                    onClick = onDismiss,
                )
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(tvPrimary.copy(alpha = 0.24f))
                        .border(1.dp, tvPrimaryLight.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onPlayNow)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KeyHint("OK")
                    ArcticIcon(TvSymbol.PLAY, color = tvPrimaryLight, size = 12)
                    TvLabel("Jetzt abspielen", 13, color = tvText, weight = FontWeight.Bold)
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(tvSurfaceGlass)
                        .border(1.dp, tvBorder, RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TvLabel("Abbrechen", 13, color = tvMuted, weight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun SeekStrip(
    position: Long,
    duration: Long,
    scrub: Long?,
    focusRequester: FocusRequester,
    down: FocusRequester,
    up: FocusRequester?,
    onInteraction: () -> Unit,
    onFocus: (Boolean) -> Unit,
    onSeekTo: (Long) -> Unit,
    onOk: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val fraction = (position.toDouble() / duration).toFloat().coerceIn(0f, 1f)
    val scrubFraction = scrub?.let { (it.toDouble() / duration).toFloat().coerceIn(0f, 1f) }
    val shown = scrubFraction ?: fraction
    val seekCallback by rememberUpdatedState(onSeekTo)
    val interactionCallback by rememberUpdatedState(onInteraction)
    val active = focused || scrub != null
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(62.dp)
            .focusRequester(focusRequester)
            .focusProperties { this.down = down; this.up = up ?: FocusRequester.Cancel }
            .onFocusChanged {
                focused = it.isFocused
                onFocus(focused)
                if (focused) onInteraction()
            }
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) false
                else when (it.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onOk(); onInteraction(); true }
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
        val trackCenter = 48.dp
        // Zeit-Blase über dem Regler: Zielposition beim Spulen inkl. Sprungweite.
        if (active) {
            val bubbleWidth = 150.dp
            val bubbleX = (maxWidth * shown - bubbleWidth / 2).coerceIn(0.dp, maxWidth - bubbleWidth)
            Box(Modifier.width(bubbleWidth).offset(x = bubbleX), contentAlignment = Alignment.Center) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (scrub != null) tvPlayFill else tvSurfaceGlass)
                        .border(1.dp, if (scrub != null) tvPrimaryLight else tvBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val fg = if (scrub != null) tvOnPlay else tvText
                    TvLabel(timestamp(scrub ?: position), 14, color = fg, weight = FontWeight.Bold)
                    if (scrub != null) {
                        val delta = scrub - position
                        val sign = if (delta >= 0) "+" else "−"
                        TvLabel(sign + timestamp(kotlin.math.abs(delta)), 12, color = tvPrimaryDeep, weight = FontWeight.Bold)
                    }
                }
            }
        }
        val diameter = if (active) 18.dp else 12.dp
        val track = if (active) 7.dp else 5.dp
        val trackWidth = maxWidth
        Box(
            Modifier
                .offset(y = trackCenter - track / 2)
                .fillMaxWidth()
                .height(track)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (active) 0.30f else 0.20f))
        ) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(tvProgressGradient))
            if (scrubFraction != null) {
                val start = minOf(fraction, scrubFraction)
                val width = kotlin.math.abs(scrubFraction - fraction)
                Box(
                    Modifier
                        .offset(x = trackWidth * start)
                        .width(trackWidth * width)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.55f))
                )
            }
        }
        Box(
            Modifier
                .offset(x = (maxWidth - diameter) * shown, y = trackCenter - diameter / 2)
                .size(diameter)
                .shadow(if (active) 12.dp else 0.dp, CircleShape, ambientColor = tvPrimary, spotColor = tvPrimaryLight)
                .clip(CircleShape)
                .background(if (active) tvPlayFill else tvPrimaryLight)
                .border(if (focused) 2.dp else 0.dp, tvPrimaryLight, CircleShape)
        )
    }
}

/** Icon-Button, der bei Fokus zur Pille mit Beschriftung aufklappt – so ist jede Funktion lesbar. */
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
        primary -> Color.White.copy(alpha = 0.16f)
        else -> Color.Transparent
    }
    val borderColor = when {
        focused -> tvPrimaryLight
        action.active -> tvPrimary.copy(alpha = 0.72f)
        else -> Color.Transparent
    }
    val height = if (primary) 50.dp else 44.dp
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier
            .height(height)
            .widthIn(min = height)
            .shadow(if (focused) 14.dp else 0.dp, shape, ambientColor = tvPrimary, spotColor = tvPrimaryLight)
            .onFocusChanged {
                focused = it.isFocused
                if (focused) onFocus()
            }
            .clip(shape)
            .background(fill)
            .border(if (focused || action.active) 1.5.dp else 0.dp, borderColor, shape)
            .semantics { contentDescription = action.label }
            .clickable(role = Role.Button, onClick = action.run)
            .animateContentSize(tween(160))
            .padding(horizontal = if (focused) 16.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(if (focused) 22.dp else height), contentAlignment = Alignment.Center) {
            ArcticIcon(action.symbol, iconColor, size = if (primary) 20 else 17)
        }
        if (focused) {
            TvLabel(
                action.label, 15,
                Modifier.padding(start = 8.dp),
                color = tvOnPlay,
                weight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun CenterPlayBadge() {
    Box(
        Modifier
            .size(104.dp)
            .shadow(36.dp, CircleShape, ambientColor = tvPrimary, spotColor = tvPrimaryLight)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        // Play-Glyphe optisch zentrieren (Dreieck wirkt sonst nach links versetzt).
        ArcticIcon(TvSymbol.PLAY, Color.White, Modifier.offset(x = 4.dp), size = 38)
    }
}

@Composable
private fun LoadingRing(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "loading")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1_000, easing = LinearEasing)),
        label = "angle"
    )
    Canvas(modifier.size(72.dp).semantics { contentDescription = "Stream wird geladen" }) {
        val stroke = 5.dp.toPx()
        drawArc(Color.White.copy(alpha = 0.14f), 0f, 360f, false, style = Stroke(stroke))
        drawArc(
            brush = Brush.sweepGradient(listOf(tvPrimary, tvPrimaryLight)),
            startAngle = angle,
            sweepAngle = 110f,
            useCenter = false,
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun KeyHint(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tvPlayFill)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        TvLabel(text, 12, color = tvOnPlay, weight = FontWeight.Bold)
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
                                if (option.dismiss) close()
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
