package de.kairos.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

internal enum class PlayerMenu(val title: String) {
    SOURCES("Quelle wählen"),
    EPISODES("Episode wählen"),
    AUDIO("Tonspur"),
    SUBTITLES("Untertitel"),
}

internal data class PlayerOption(val label: String, val selected: Boolean, val apply: () -> Unit)

private val accent = Color(0xFFFFCC80)
private val surface = Color(0xFF152333)
private val muted = Color(0xFFD4DCE9)

@OptIn(ExperimentalLayoutApi::class)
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
    hasNext: Boolean,
    hasEpisodes: Boolean,
    countdown: Int,
    segment: PlaybackSegment?,
    nightMode: NightModeStatus,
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
    val primary = remember { FocusRequester() }
    val showCallback by rememberUpdatedState(onShowControls)
    val seekCallback by rememberUpdatedState(onSeekTo)
    LaunchedEffect(visible, menu, ended) {
        if (visible && menu == null) primary.requestFocus()
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { showCallback() } })
        if (!visible && segment != null) {
            PlayerButton(segment.label, Modifier.align(Alignment.BottomEnd).padding(24.dp), onClick = onSkip)
        }
        if (visible) {
            Column(
                Modifier.align(Alignment.TopStart).fillMaxWidth().background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.9f), Color.Transparent))
                ).padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PlayerText(title, 24, Color.White, FontWeight.SemiBold)
                source?.let { PlayerText(it, 14, muted) }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.94f)))
                ).padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    error != null -> PlayerText(error, 16, accent)
                    !notice.isNullOrBlank() -> PlayerText(notice, 16, accent)
                    ended -> PlayerText(
                        if (countdown > 0) "Nächste Folge in " + countdown + " s" else "Wiedergabe beendet",
                        16, accent,
                    )
                    loading -> PlayerText("Stream wird geladen …", 16, muted)
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    PlayerText(timestamp(positionMs), 14, muted)
                    if (durationMs > 0L) PlayerText(timestamp(durationMs), 14, muted)
                }
                if (durationMs > 0L) {
                    val progress = (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f)
                    Box(
                        Modifier.fillMaxWidth().height(16.dp).pointerInput(durationMs) {
                            detectTapGestures { point ->
                                if (size.width > 0) {
                                    val fraction = (point.x / size.width).coerceIn(0f, 1f)
                                    seekCallback((durationMs.toDouble() * fraction).toLong())
                                    showCallback()
                                }
                            }
                        },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.22f))) {
                            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(accent))
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerButton(
                        when {
                            ended -> "Von Anfang an"
                            error != null -> "Erneut versuchen"
                            playing -> "Pause"
                            else -> "Wiedergabe"
                        },
                        modifier = Modifier.focusRequester(primary),
                        onClick = onPlayPause,
                    )
                    if (!ended && error == null) {
                        PlayerButton("−10 s") { onSeek(-10_000L) }
                        PlayerButton("+30 s") { onSeek(30_000L) }
                    }
                    if (segment != null) PlayerButton(segment.label, onClick = onSkip)
                    if (hasNext) PlayerButton("Nächste Folge", onClick = onNext)
                    if (countdown > 0) PlayerButton("Autoplay abbrechen", onClick = onCancelNext)
                    if (hasEpisodes) PlayerButton("Episoden") { onMenu(PlayerMenu.EPISODES) }
                    PlayerButton("Quellen") { onMenu(PlayerMenu.SOURCES) }
                    PlayerButton("Tonspur") { onMenu(PlayerMenu.AUDIO) }
                    PlayerButton("Untertitel") { onMenu(PlayerMenu.SUBTITLES) }
                    PlayerButton(
                        when (nightMode) {
                            NightModeStatus.OFF -> "Nachtmodus aus"
                            NightModeStatus.ACTIVE -> "Nachtmodus an"
                            NightModeStatus.UNAVAILABLE -> "Nachtmodus nicht verfügbar"
                        },
                        selected = nightMode == NightModeStatus.ACTIVE,
                        onClick = onNightMode,
                    )
                    PlayerButton("Schließen", onClick = onClose)
                }
            }
        }
    }
}

@Composable
internal fun PlayerPicker(title: String, options: List<PlayerOption>, close: () -> Unit) {
    Dialog(onDismissRequest = close) {
        val firstFocus = remember { FocusRequester() }
        val firstIndex = remember { options.indexOfFirst { it.selected }.coerceAtLeast(0) }
        val listState = rememberLazyListState(firstIndex)
        LaunchedEffect(Unit) { firstFocus.requestFocus() }
        Column(
            Modifier.widthIn(min = 260.dp, max = 560.dp).clip(RoundedCornerShape(14.dp))
                .background(surface).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlayerText(title, 21, Color.White, FontWeight.SemiBold)
            if (options.isNotEmpty()) {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(options) { index, option ->
                        val modifier = Modifier.fillMaxWidth()
                        PlayerButton(
                            option.label,
                            if (index == firstIndex) modifier.focusRequester(firstFocus) else modifier,
                            option.selected,
                        ) {
                            option.apply()
                            close()
                        }
                    }
                }
            } else PlayerText("Keine Auswahl verfügbar.", 16, muted)
            PlayerButton("Zurück", if (options.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier, onClick = close)
        }
    }
}

@Composable
private fun PlayerButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.onFocusChanged { focused = it.isFocused }.clip(shape)
            .background(if (focused) accent else surface)
            .border(1.dp, if (focused || selected) accent else Color.White.copy(alpha = 0.2f), shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        PlayerText(if (selected) "✓  " + text else text, 15, if (focused) Color.Black else Color.White)
    }
}

@Composable
private fun PlayerText(text: String, size: Int, color: Color, weight: FontWeight = FontWeight.Normal) {
    BasicText(
        text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight),
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

private fun timestamp(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    val minutes = seconds / 60
    val clock = (minutes % 60).toString().padStart(2, '0') + ":" + (seconds % 60).toString().padStart(2, '0')
    return if (minutes >= 60) (minutes / 60).toString() + ":" + clock else clock
}
