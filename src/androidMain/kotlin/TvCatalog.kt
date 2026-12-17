package de.kairos.tv

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val tvBackground = Color(0xff101116)
internal val tvPanel = Color(0xff252830)
internal val tvText = Color(0xfff0f1f3)
internal val tvMuted = Color(0xffb5bac5)
private val tileShape = RoundedCornerShape(6.dp)

internal enum class TvSection(val label: String, val symbol: TvSymbol) {
    HOME("Entdecken", TvSymbol.HOME), MOVIES("Filme", TvSymbol.MOVIE), SERIES("Serien", TvSymbol.SERIES),
    SEARCH("Suche", TvSymbol.SEARCH), WATCHLIST("Watchlist", TvSymbol.BOOKMARK), SETTINGS("Einstellungen", TvSymbol.SETTINGS)
}

internal data class TvShelf(val title: String, val entries: List<TvEntry>, val wide: Boolean = false)

@Composable
internal fun TvLabel(text: String, size: Int, modifier: Modifier = Modifier,
                     color: Color = tvText, weight: FontWeight = FontWeight.Normal, lines: Int = 1) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size.sp,
        fontFamily = ArcticTypeface, fontWeight = weight, lineHeight = (size + 5).sp), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun TvButton(text: String, modifier: Modifier = Modifier, selected: Boolean = false,
                      onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(7.dp)
    Box(modifier.onFocusChanged {
        focus = it.isFocused
        onFocus(focus)
    }.clip(shape)
        .background(if (focus) tvText else if (selected) Color(0xff353941) else tvPanel)
        .border(1.dp, if (focus) tvText else Color.Transparent, shape)
        .clickable(onClick = onClick).padding(horizontal = 15.dp, vertical = 10.dp)) {
        TvLabel(text, 16, color = if (focus) tvBackground else tvText, weight = FontWeight.Medium)
    }
}

@Composable
private fun Backdrop(entry: TvEntry?) {
    Box(Modifier.fillMaxSize().background(tvBackground)) {
        // Use the wide artwork only. Stretching a poster across the TV blurs it and hides useful composition.
        TvArtwork(entry?.backdrop, Modifier.fillMaxSize(), wide = true)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(
            tvBackground, tvBackground.copy(alpha = 0.89f), tvBackground.copy(alpha = 0.12f)
        ), endX = Float.POSITIVE_INFINITY)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = arrayOf(
            0f to tvBackground.copy(alpha = 0.10f), 0.38f to tvBackground.copy(alpha = 0.28f),
            0.78f to tvBackground.copy(alpha = 0.94f), 1f to tvBackground
        ))))
    }
}

@Composable
internal fun TvBrowse(
    section: TvSection, shelves: List<TvShelf>, status: String, visible: Boolean,
    onSection: (TvSection) -> Unit, onSearch: (String) -> Unit, onEntry: (TvEntry) -> Unit,
    settings: @Composable (Modifier) -> Unit
) {
    val rail = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var spotlight by remember { mutableStateOf<TvEntry?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    val activeRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val displayShelves = shelves.filter { it.entries.isNotEmpty() }
    val hero = spotlight ?: displayShelves.firstOrNull()?.entries?.firstOrNull()
    val hasHero = section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && hero != null
    val shelvesState = rememberLazyListState()
    fun restoreFocus(): Boolean =
        activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() || rail.tryFocus()

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) restoreFocus()
    }

    BoxWithConstraints(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        val heroHeight = (maxHeight * 0.44f).coerceIn(156.dp, 252.dp)
        Backdrop(if (hasHero) hero else null)
        Row(Modifier.fillMaxSize().padding(start = 72.dp)) {
            val body = Modifier.fillMaxHeight().weight(1f)
            if (section == TvSection.SETTINGS) {
                settings(body.padding(start = 24.dp, end = 30.dp, top = 30.dp).focusRequester(content))
            } else {
                Column(body.padding(top = 22.dp, start = 22.dp)) {
                    if (section == TvSection.SEARCH) {
                        SearchBox(query, { query = it }, { if (query.isNotBlank()) onSearch(query.trim()) },
                            Modifier.padding(end = 28.dp, bottom = 14.dp).focusRequester(content))
                    } else if (hasHero) {
                        Column(Modifier.fillMaxWidth().height(heroHeight).padding(end = 32.dp, bottom = 15.dp),
                            verticalArrangement = Arrangement.Bottom) {
                            TvLabel(hero!!.item.title, 43, Modifier.widthIn(max = 535.dp), weight = FontWeight.Bold, lines = 2)
                            val info = listOfNotNull(
                                hero.item.year.takeIf(String::isNotBlank),
                                hero.detail ?: when (hero.item.mediaType) {
                                    "series" -> "Serie"
                                    "movie" -> "Film"
                                    else -> null
                                }
                            ).joinToString("  ·  ")
                            if (info.isNotBlank()) TvLabel(info, 15, Modifier.padding(top = 6.dp), color = tvMuted)
                            hero.overview?.takeIf(String::isNotBlank)?.let {
                                TvLabel(it, 16, Modifier.widthIn(max = 485.dp).padding(top = 7.dp), lines = 3)
                            }
                        }
                    } else {
                        TvLabel(section.label, 31, Modifier.padding(bottom = 14.dp), weight = FontWeight.SemiBold)
                    }

                    if (status.isNotBlank()) TvLabel(status, 15, Modifier.padding(bottom = 8.dp), color = tvMuted)
                    LazyColumn(state = shelvesState, verticalArrangement = Arrangement.spacedBy(17.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.title }) { row, shelf ->
                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                TvLabel(shelf.title, 21, weight = FontWeight.Bold)
                                LazyRow(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(15.dp),
                                    contentPadding = PaddingValues(start = 3.dp, end = 34.dp, top = 5.dp, bottom = 5.dp)) {
                                    itemsIndexed(shelf.entries, key = { _, entry -> entry.key }) { index, entry ->
                                        val key = "${section.name}/${shelf.title}/${entry.key}"
                                        val request = remember { FocusRequester() }
                                        DisposableEffect(key) {
                                            activeRequesters[key] = request
                                            onDispose { activeRequesters.remove(key, request) }
                                        }
                                        val first = row == 0 && index == 0 && section != TvSection.SEARCH
                                        EntryTile(entry, shelf.wide,
                                            Modifier.then(if (first) Modifier.focusRequester(content) else Modifier)
                                                .focusRequester(request)
                                                .focusProperties { if (index == 0) left = rail },
                                            onFocused = {
                                                spotlight = entry
                                                activeKey = key
                                            }) { onEntry(entry) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        ArcticRail(
            section, rail, modifier = Modifier.align(Alignment.CenterStart),
            focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
            onSection = onSection,
        )
    }
}

@Composable
private fun ArcticRail(
    section: TvSection, rail: FocusRequester, modifier: Modifier,
    focusContent: () -> Boolean, onSection: (TvSection) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(if (expanded) 198.dp else 72.dp, tween(170), label = "rail")
    Column(
        modifier.width(railWidth).fillMaxHeight().onFocusChanged { expanded = it.hasFocus }.focusGroup()
            .background(Brush.horizontalGradient(listOf(
                Color(0xFF0D0E12), Color(0xFF0D0E12).copy(alpha = 0.95f),
                Color(0xFF0D0E12).copy(alpha = if (expanded) 0.90f else 0.15f)
            ))).padding(start = 14.dp, end = 12.dp, top = 23.dp, bottom = 17.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.height(43.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            TvLabel(if (expanded) "KAIROS" else "K", 26, weight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        TvSection.entries.forEach { destination ->
            val selected = section == destination
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(6.dp)
            val color = if (focused) tvBackground else if (selected) tvText else tvMuted
            Row(
                Modifier.fillMaxWidth().height(43.dp)
                    .then(if (selected) Modifier.focusRequester(rail) else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .onPreviewKeyEvent {
                        if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) focusContent()
                        else false
                    }
                    .clip(shape).background(when {
                        focused -> tvText
                        selected -> Color.White.copy(alpha = 0.12f)
                        else -> Color.Transparent
                    })
                    .semantics { contentDescription = destination.label }
                    .clickable(role = Role.Button) { onSection(destination) }.padding(start = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(45.dp), contentAlignment = Alignment.Center) {
                    ArcticIcon(destination.symbol, color = color, size = 17)
                }
                if (expanded) TvLabel(destination.label, 16, color = color,
                    weight = if (selected || focused) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SearchBox(query: String, onChange: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier) {
    var focus by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(7.dp)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        BasicTextField(query, onChange, Modifier.weight(1f).onFocusChanged { focus = it.isFocused }
            .clip(shape).background(tvPanel).border(1.dp, if (focus) tvText else Color.Transparent, shape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
            singleLine = true, textStyle = TextStyle(color = tvText, fontSize = 17.sp),
            cursorBrush = SolidColor(tvText), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { input ->
                Box {
                    if (query.isBlank()) TvLabel("Filme und Serien suchen", 17, color = tvMuted)
                    input()
                }
            })
        TvButton("Suchen", onClick = onSearch)
    }
}

@Composable
private fun EntryTile(entry: TvEntry, wide: Boolean, modifier: Modifier,
                      onFocused: () -> Unit, onClick: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    val image = if (wide) entry.backdrop ?: entry.item.artwork else entry.item.artwork
    val width = if (wide) 214.dp else 119.dp
    val height = if (wide) 120.dp else 168.dp
    Column(modifier.width(width).onFocusChanged {
        focus = it.isFocused
        if (focus) onFocused()
    }.clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(height).scale(if (focus) 1.04f else 1f)
            .clip(tileShape).background(tvPanel)) {
            if (image == null) {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tvPanel, Color(0xff333741)))))
                ArcticIcon(if (entry.item.mediaType == "movie") TvSymbol.MOVIE else TvSymbol.SERIES,
                    tvMuted, Modifier.align(Alignment.Center), size = 23)
            } else {
                TvArtwork(image, Modifier.fillMaxSize())
            }
            if (focus) Box(Modifier.fillMaxSize().border(2.dp, tvText, tileShape))
            entry.progress?.let { progress ->
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp)
                    .background(tvBackground.copy(alpha = 0.90f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(tvText))
                }
            }
        }
        TvLabel(entry.item.title, 13, weight = if (focus) FontWeight.SemiBold else FontWeight.Normal)
        entry.detail?.let { TvLabel(it, 11, color = tvMuted) }
    }
}

@Composable
internal fun TvDetails(
    entry: TvEntry, episodes: List<TvEntry>, saved: Boolean, resume: Boolean, status: String,
    visible: Boolean, onPlay: (TvEntry, Boolean) -> Unit, onWatchlist: () -> Unit
) {
    val focus = remember { FocusRequester() }
    var episodeFocus by remember(entry.key) { mutableStateOf<FocusRequester?>(null) }
    var selectedSeason by remember(entry.key) { mutableStateOf<Int?>(null) }
    val seasons = episodes.mapNotNull { it.item.season }.distinct()
    val season = selectedSeason ?: seasons.firstOrNull()
    LaunchedEffect(visible) {
        if (visible && episodeFocus?.tryFocus() != true) focus.tryFocus()
    }
    Box(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        Backdrop(entry)
        Column(Modifier.fillMaxSize().padding(horizontal = 41.dp, vertical = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TvLabel(if (entry.item.mediaType == "series") "SERIE" else "FILM", 13, color = tvMuted)
            TvLabel(entry.item.title, 46, Modifier.widthIn(max = 680.dp), weight = FontWeight.Bold, lines = 2)
            if (entry.item.year.isNotBlank()) TvLabel(entry.item.year, 16, color = tvMuted)
            entry.overview?.takeIf(String::isNotBlank)?.let {
                TvLabel(it, 16, Modifier.widthIn(max = 560.dp), lines = 3)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (entry.item.mediaType != "series") {
                    TvButton(if (resume) "Fortsetzen" else "Abspielen", Modifier.focusRequester(focus)) { onPlay(entry, false) }
                    if (resume) TvButton("Von vorne") { onPlay(entry, true) }
                }
                TvButton(if (saved) "Von Watchlist entfernen" else "Auf Watchlist",
                    if (entry.item.mediaType == "series") Modifier.focusRequester(focus) else Modifier,
                    selected = saved, onClick = onWatchlist)
            }
            if (seasons.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(seasons) { _, value ->
                        TvButton("Staffel $value", selected = value == season) {
                            episodeFocus = null
                            selectedSeason = value
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    itemsIndexed(episodes.filter { it.item.season == season }, key = { _, it -> it.key }) { _, episode ->
                        val request = remember { FocusRequester() }
                        EntryTile(episode, wide = true, Modifier.focusRequester(request),
                            onFocused = { episodeFocus = request }) { onPlay(episode, false) }
                    }
                }
            }
            if (status.isNotBlank()) TvLabel(status, 15, color = tvMuted, lines = 2)
        }
    }
}

private fun FocusRequester.tryFocus(): Boolean = try {
    requestFocus()
    true
} catch (_: IllegalStateException) {
    false
}
