@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.kairos.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TvUiStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val tileShape = RoundedCornerShape(10.dp)
private val wideTileShape = RoundedCornerShape(12.dp)
private val pillShape = RoundedCornerShape(999.dp)

internal enum class TvSection(val label: String, val symbol: TvSymbol) {
    HOME("Start", TvSymbol.HOME),
    MOVIES("Filme", TvSymbol.MOVIE),
    SERIES("Serien", TvSymbol.SERIES),
    SEARCH("Suche", TvSymbol.SEARCH),
    LIBRARY("Bibliothek", TvSymbol.BOOKMARK),
    SETTINGS("Einstellungen", TvSymbol.SETTINGS),
}

internal data class TvShelf(
    val id: String,
    val title: String,
    val entries: List<TvCardItem>,
    val wide: Boolean = false
)

@Composable
internal fun TvLabel(
    text: String,
    size: Int,
    modifier: Modifier = Modifier,
    color: Color = tvText,
    weight: FontWeight = FontWeight.Normal,
    lines: Int = 1
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontFamily = ArcticTypeface,
            fontWeight = weight,
            lineHeight = (size + 7).sp
        ),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun TvButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    primary: Boolean = false,
    pill: Boolean = false,
    symbol: TvSymbol? = null,
    enabled: Boolean = true,
    onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit
) {
    var focus by remember { mutableStateOf(false) }
    val shape = if (pill) pillShape else RoundedCornerShape(10.dp)
    val bg = when {
        !enabled -> tvSurface.copy(alpha = 0.55f)
        focus -> tvPlayFill
        primary -> tvPlayFill.copy(alpha = 0.92f)
        selected -> tvPrimary.copy(alpha = 0.22f)
        else -> tvPanelGlass
    }
    val fg = when {
        !enabled -> tvSubtle
        focus || primary -> tvOnPlay
        selected -> tvPrimaryLight
        else -> tvText
    }
    val borderColor = when {
        focus -> tvPrimaryLight
        selected -> tvPrimary.copy(alpha = 0.72f)
        primary -> Color.Transparent
        else -> tvBorder.copy(alpha = 0.85f)
    }
    val scale by animateFloatAsState(if (focus) 1.035f else 1f, tween(120), label = "btnScale")

    Row(
        modifier
            .scale(scale)
            .onFocusChanged {
                focus = it.isFocused
                onFocus(focus)
            }
            .clip(shape)
            .background(bg)
            .border(if (focus) 2.dp else 1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (pill) 20.dp else 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (symbol != null) {
            ArcticIcon(symbol, color = fg, size = 14)
        }
        TvLabel(
            text = text,
            size = 15,
            color = fg,
            weight = if (primary || focus || selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/**
 * Vollbild-Backdrop mit weichem 500ms-Crossfade und ausgewogenen Scrims.
 */
@Composable
internal fun TvBackdrop(backdropUrl: String?) {
    Box(Modifier.fillMaxSize().background(tvBackground)) {
        Crossfade(
            targetState = backdropUrl,
            animationSpec = tween(500),
            label = "cinemaBackdrop"
        ) { targetUrl ->
            if (!targetUrl.isNullOrBlank()) {
                TvArtwork(targetUrl, Modifier.fillMaxSize(), wide = true)
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.radialGradient(listOf(Color(0xFF12233E), tvBackground)))
                )
            }
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to tvBackground,
                        0.32f to tvBackground.copy(alpha = 0.92f),
                        0.64f to tvBackground.copy(alpha = 0.40f),
                        1.0f to tvBackground.copy(alpha = 0.12f)
                    )
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to tvBackground.copy(alpha = 0.22f),
                        0.38f to tvBackground.copy(alpha = 0.30f),
                        0.76f to tvBackground.copy(alpha = 0.94f),
                        1.0f to tvBackground
                    )
                )
            )
        )
    }
}

/**
 * Zentraler Router für die 4 wählbaren TV-Oberflächenstile.
 */
@Composable
internal fun TvBrowse(
    uiStyle: TvUiStyle,
    section: TvSection,
    shelves: List<TvShelf>,
    status: String,
    visible: Boolean,
    recentSearches: List<String>,
    resolveLogo: suspend (MediaKind, Int) -> String?,
    onSection: (TvSection) -> Unit,
    onSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onEntry: (TvCardItem) -> Unit,
    onQuickPlay: (TvCardItem) -> Unit,
    onLoadMoreShelf: (String) -> Unit = {},
    settings: @Composable (Modifier, FocusRequester, FocusRequester, Boolean) -> Unit
) {
    when (uiStyle) {
        TvUiStyle.CLASSIC -> TvClassicBrowse(
            section = section,
            shelves = shelves,
            status = status,
            visible = visible,
            recentSearches = recentSearches,
            resolveLogo = resolveLogo,
            onSection = onSection,
            onSearch = onSearch,
            onClearRecentSearches = onClearRecentSearches,
            onEntry = onEntry,
            onLoadMoreShelf = onLoadMoreShelf,
            settings = settings
        )
        TvUiStyle.SPOTLIGHT_EXPAND -> TvSpotlightExpandBrowse(
            section = section,
            shelves = shelves,
            status = status,
            visible = visible,
            recentSearches = recentSearches,
            resolveLogo = resolveLogo,
            onSection = onSection,
            onSearch = onSearch,
            onClearRecentSearches = onClearRecentSearches,
            onEntry = onEntry,
            onLoadMoreShelf = onLoadMoreShelf,
            settings = settings
        )
        TvUiStyle.CINEMA_CARD -> TvCinemaCardBrowse(
            section = section,
            shelves = shelves,
            status = status,
            visible = visible,
            recentSearches = recentSearches,
            resolveLogo = resolveLogo,
            onSection = onSection,
            onSearch = onSearch,
            onClearRecentSearches = onClearRecentSearches,
            onEntry = onEntry,
            onQuickPlay = onQuickPlay,
            onLoadMoreShelf = onLoadMoreShelf,
            settings = settings
        )
        TvUiStyle.HORIZON -> TvHorizonBrowse(
            section = section,
            shelves = shelves,
            status = status,
            visible = visible,
            recentSearches = recentSearches,
            resolveLogo = resolveLogo,
            onSection = onSection,
            onSearch = onSearch,
            onClearRecentSearches = onClearRecentSearches,
            onEntry = onEntry,
            onLoadMoreShelf = onLoadMoreShelf,
            settings = settings
        )
    }
}

/**
 * Layout 1: „Kairos Klassik“ — intuitive Arctic-Fuse-D-Pad-Navigation + ClearLogo-Titelbanner.
 */
@Composable
private fun TvClassicBrowse(
    section: TvSection,
    shelves: List<TvShelf>,
    status: String,
    visible: Boolean,
    recentSearches: List<String>,
    resolveLogo: suspend (MediaKind, Int) -> String?,
    onSection: (TvSection) -> Unit,
    onSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onEntry: (TvCardItem) -> Unit,
    onLoadMoreShelf: (String) -> Unit,
    settings: @Composable (Modifier, FocusRequester, FocusRequester, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val rail = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    var navHasFocus by remember { mutableStateOf(false) }
    var initialFocused by remember { mutableStateOf(false) }
    val activeRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val displayShelves = shelves.filter { it.entries.isNotEmpty() }
    val hero = spotlight ?: displayShelves.firstOrNull()?.entries?.firstOrNull()
    val hasHero = section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && hero != null
    val shelvesState = rememberLazyListState()

    val logoCache = remember { mutableStateMapOf<String, String?>() }
    val heroLogoKey = hero?.takeIf { it.tmdbId != null }?.let { "${it.kind.routeValue}:${it.tmdbId}" }
    LaunchedEffect(heroLogoKey) {
        val target = hero ?: return@LaunchedEffect
        val id = target.tmdbId ?: return@LaunchedEffect
        val key = "${target.kind.routeValue}:$id"
        if (key !in logoCache) {
            logoCache[key] = resolveLogo(target.kind, id)
        }
    }
    val activeHeroLogo = heroLogoKey?.let(logoCache::get)

    fun restoreFocus(): Boolean =
        activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() || rail.tryFocus()

    // Zurück-Taste im Inhalt springt intuitiv in die linke Navigation statt die App zu beenden
    BackHandler(enabled = visible && !navHasFocus) {
        scope.launch {
            shelvesState.animateScrollToItem(0)
            rail.tryFocus()
        }
    }

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) {
            withFrameNanos { }
            restoreFocus()
        }
    }
    // Beim allerersten Laden automatisch den Fokus sauber auf das erste Poster legen
    LaunchedEffect(displayShelves.isNotEmpty(), visible) {
        if (visible && !initialFocused && displayShelves.isNotEmpty()) {
            withFrameNanos { }
            if (content.tryFocus()) initialFocused = true
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        val heroHeight = (maxHeight * 0.43f).coerceIn(160.dp, 256.dp)
        TvBackdrop(if (hasHero) (hero?.backdropUrl ?: hero?.posterUrl) else null)

        Row(Modifier.fillMaxSize().padding(start = 76.dp)) {
            val body = Modifier.fillMaxHeight().weight(1f)
            if (section == TvSection.SETTINGS) {
                settings(body.padding(start = 26.dp, end = 34.dp, top = 28.dp), content, rail, false)
            } else {
                Column(body.padding(top = 22.dp, start = 24.dp)) {
                    if (section == TvSection.SEARCH) {
                        SearchHeader(
                            query = query,
                            recentSearches = recentSearches,
                            leftFocus = rail,
                            content = content,
                            onQueryChange = { query = it },
                            onSubmit = { term ->
                                query = term
                                if (term.isNotBlank()) onSearch(term.trim())
                            },
                            onClearRecent = onClearRecentSearches
                        )
                    } else if (hasHero) {
                        ClassicHeroSpotlight(hero!!, activeHeroLogo, heroHeight)
                    } else {
                        Row(
                            Modifier.padding(bottom = 14.dp, end = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TvLabel(section.label, 32, weight = FontWeight.Bold)
                            if (section == TvSection.LIBRARY) {
                                TvLabel(
                                    "Merkliste & Verlauf · OK für Details · Zurück für Menü",
                                    14,
                                    color = tvSubtle
                                )
                            }
                        }
                    }

                    if (status.isNotBlank()) {
                        TvLabel(status, 15, Modifier.padding(bottom = 10.dp), color = tvMuted, lines = 2)
                    }

                    LazyColumn(
                        state = shelvesState,
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(bottom = 34.dp)
                    ) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                            val rowState = rememberLazyListState()
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TvLabel(shelf.title, 20, weight = FontWeight.Bold)
                                    TvLabel("${shelf.entries.size}", 13, color = tvSubtle)
                                }
                                LazyRow(
                                    state = rowState,
                                    modifier = Modifier.focusGroup(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(start = 4.dp, end = 42.dp, top = 6.dp, bottom = 6.dp)
                                ) {
                                    itemsIndexed(shelf.entries, key = { _, entry -> "${shelf.id}:${entry.key}" }) { index, entry ->
                                        val key = "${section.name}/${shelf.id}/${entry.key}"
                                        val request = remember { FocusRequester() }
                                        DisposableEffect(key) {
                                            activeRequesters[key] = request
                                            onDispose { activeRequesters.remove(key, request) }
                                        }
                                        val first = row == 0 && index == 0 && section != TvSection.SEARCH
                                        EntryTile(
                                            entry = entry,
                                            wide = shelf.wide,
                                            minimalArtworkOnly = false,
                                            classicCalm = true,
                                            modifier = Modifier
                                                .then(if (first) Modifier.focusRequester(content) else Modifier)
                                                .focusRequester(request)
                                                .focusProperties {
                                                    if (index == 0) left = rail
                                                    if (index == shelf.entries.lastIndex) right = FocusRequester.Cancel
                                                    if (row == 0 && section != TvSection.SEARCH) up = FocusRequester.Cancel
                                                    if (row == displayShelves.lastIndex) down = FocusRequester.Cancel
                                                },
                                            onFocused = {
                                                spotlight = entry
                                                activeKey = key
                                                if (index >= shelf.entries.size - 4) {
                                                    onLoadMoreShelf(shelf.id)
                                                }
                                            },
                                            onClick = { onEntry(entry) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        ArcticRail(
            section = section,
            rail = rail,
            modifier = Modifier.align(Alignment.CenterStart),
            onFocusStateChanged = { navHasFocus = it },
            focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
            onSection = onSection
        )
    }
}

@Composable
private fun ClassicHeroSpotlight(hero: TvCardItem, logoUrl: String?, heroHeight: Dp) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .padding(end = 36.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        Crossfade(
            targetState = Triple(hero.key, hero.title, logoUrl),
            animationSpec = tween(300),
            label = "classicLogoCrossfade"
        ) { (_, title, logo) ->
            TvTitleOrLogo(
                title = title,
                logoUrl = logo,
                maxLogoWidth = 360.dp,
                maxLogoHeight = 84.dp,
                fallbackSize = 40,
                maxTitleWidth = 580.dp
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .clip(pillShape)
                    .background(tvPrimary.copy(alpha = 0.22f))
                    .border(1.dp, tvPrimary.copy(alpha = 0.55f), pillShape)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                TvLabel(
                    text = if (hero.kind == MediaKind.SERIES) "SERIE" else "FILM",
                    size = 11,
                    color = tvPrimaryLight,
                    weight = FontWeight.Bold
                )
            }
            if (hero.voteAverage >= 0.5) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ArcticIcon(TvSymbol.STAR, color = tvWarning, size = 12)
                    TvLabel(
                        String.format(Locale.GERMAN, "%.1f", hero.voteAverage),
                        size = 13,
                        color = tvText,
                        weight = FontWeight.Bold
                    )
                }
            }
            val meta = listOfNotNull(
                hero.year.takeIf(String::isNotBlank),
                hero.genres.take(2).joinToString(", ").takeIf(String::isNotBlank),
                hero.subtitle?.takeIf { it.isNotBlank() && it != hero.year }
            ).joinToString("  ·  ")
            if (meta.isNotBlank()) {
                TvLabel(meta, 14, color = tvMuted)
            }
        }
        if (hero.overview.isNotBlank()) {
            TvLabel(
                text = hero.overview,
                size = 15,
                modifier = Modifier.widthIn(max = 540.dp).padding(top = 8.dp),
                color = tvMuted,
                lines = 3
            )
        }
    }
}

@Composable
internal fun SearchHeader(
    query: String,
    recentSearches: List<String>,
    content: FocusRequester,
    leftFocus: FocusRequester? = null,
    upFocus: FocusRequester? = null,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onClearRecent: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().padding(end = 32.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        var focus by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(10.dp)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(content)
                    .focusProperties {
                        if (leftFocus != null) left = leftFocus
                        if (upFocus != null) up = upFocus
                    }
                    .onFocusChanged { focus = it.isFocused }
                    .clip(shape)
                    .background(tvSurface)
                    .border(if (focus) 2.dp else 1.dp, if (focus) tvPrimaryLight else tvBorder, shape)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                singleLine = true,
                textStyle = TextStyle(color = tvText, fontSize = 17.sp, fontFamily = ArcticTypeface),
                cursorBrush = SolidColor(tvPrimaryLight),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(query) }),
                decorationBox = { input ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ArcticIcon(TvSymbol.SEARCH, color = if (focus) tvPrimaryLight else tvSubtle, size = 15)
                        Box(Modifier.weight(1f)) {
                            if (query.isBlank()) {
                                TvLabel("Filme, Serien oder Anime suchen …", 16, color = tvSubtle)
                            }
                            input()
                        }
                    }
                }
            )
            TvButton("Suchen", primary = true, symbol = TvSymbol.SEARCH) { onSubmit(query) }
            if (query.isNotBlank()) {
                TvButton("Leeren", symbol = TvSymbol.CLOSE) { onQueryChange("") }
            }
        }
        if (recentSearches.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    TvLabel("Letzte Suchen:", 13, color = tvSubtle, modifier = Modifier.padding(end = 4.dp))
                }
                itemsIndexed(recentSearches) { idx, term ->
                    TvButton(
                        text = term,
                        modifier = Modifier.focusProperties {
                            if (idx == 0 && leftFocus != null) left = leftFocus
                        },
                        onClick = { onSubmit(term) }
                    )
                }
                item {
                    TvButton("Verlauf löschen", symbol = TvSymbol.TRASH, onClick = onClearRecent)
                }
            }
        }
    }
}

@Composable
private fun ArcticRail(
    section: TvSection,
    rail: FocusRequester,
    modifier: Modifier,
    onFocusStateChanged: (Boolean) -> Unit,
    focusContent: () -> Boolean,
    onSection: (TvSection) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(if (expanded) 212.dp else 76.dp, tween(170), label = "rail")
    Column(
        modifier
            .width(railWidth)
            .fillMaxHeight()
            .onFocusChanged {
                expanded = it.hasFocus
                onFocusStateChanged(it.hasFocus)
            }
            .focusGroup()
            .background(
                Brush.horizontalGradient(
                    listOf(
                        tvBackground,
                        tvBackground.copy(alpha = 0.96f),
                        tvBackground.copy(alpha = if (expanded) 0.92f else 0.18f)
                    )
                )
            )
            .padding(start = 14.dp, end = 12.dp, top = 22.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            Modifier
                .height(44.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.ic_kairos_logo),
                contentDescription = "Kairos",
                modifier = Modifier.size(30.dp)
            )
            if (expanded) {
                TvLabel("KAIROS", 22, weight = FontWeight.Bold, color = tvText)
            }
        }
        Spacer(Modifier.height(10.dp))
        TvSection.entries.forEachIndexed { idx, destination ->
            val selected = section == destination
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(10.dp)
            val color = when {
                focused -> tvOnPlay
                selected -> tvPrimaryLight
                else -> tvMuted
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .then(if (selected) Modifier.focusRequester(rail) else Modifier)
                    .focusProperties {
                        left = FocusRequester.Cancel
                        if (idx == 0) up = FocusRequester.Cancel
                        if (idx == TvSection.entries.lastIndex) down = FocusRequester.Cancel
                    }
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused && section != destination) {
                            onSection(destination)
                        }
                    }
                    .onPreviewKeyEvent {
                        if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) {
                            if (section != destination) onSection(destination)
                            focusContent()
                            true
                        } else {
                            false
                        }
                    }
                    .clip(shape)
                    .background(
                        when {
                            focused -> tvPlayFill
                            selected -> tvPrimary.copy(alpha = 0.18f)
                            else -> Color.Transparent
                        }
                    )
                    .border(
                        width = if (focused || selected) 1.dp else 0.dp,
                        color = when {
                            focused -> tvPrimaryLight
                            selected -> tvPrimary.copy(alpha = 0.45f)
                            else -> Color.Transparent
                        },
                        shape = shape
                    )
                    .semantics { contentDescription = destination.label }
                    .clickable(role = Role.Button) {
                        if (section != destination) onSection(destination)
                        focusContent()
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) {
                    ArcticIcon(destination.symbol, color = color, size = 17)
                }
                if (expanded) {
                    TvLabel(
                        text = destination.label,
                        size = 15,
                        color = color,
                        weight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
internal fun EntryTile(
    entry: TvCardItem,
    wide: Boolean,
    modifier: Modifier,
    minimalArtworkOnly: Boolean = false,
    classicCalm: Boolean = true,
    onFocused: () -> Unit = {},
    onClick: () -> Unit
) {
    var focus by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focus) (if (classicCalm) 1.05f else 1.07f) else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "tileScale"
    )
    val glow by animateDpAsState(if (focus && !classicCalm) 18.dp else 0.dp, tween(140), label = "tileGlow")
    val shape = if (minimalArtworkOnly) RoundedCornerShape(14.dp) else if (wide) wideTileShape else tileShape
    val image = if (wide) entry.backdropUrl ?: entry.posterUrl else entry.posterUrl ?: entry.backdropUrl
    val width = when {
        wide && classicCalm -> 228.dp
        wide -> 252.dp
        minimalArtworkOnly -> 136.dp
        else -> 124.dp
    }
    val height = when {
        wide && classicCalm -> 128.dp
        wide -> 142.dp
        minimalArtworkOnly -> 202.dp
        else -> 184.dp
    }

    Column(
        modifier
            .width(width)
            .onFocusChanged {
                focus = it.isFocused
                if (focus) onFocused()
            }
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .scale(scale)
                .shadow(
                    elevation = glow,
                    shape = shape,
                    ambientColor = tvPrimary,
                    spotColor = tvPrimaryLight
                )
                .clip(shape)
                .background(tvSurface)
        ) {
            if (image.isNullOrBlank()) {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tvSurface, tvPanel))))
                ArcticIcon(
                    if (entry.kind == MediaKind.MOVIE) TvSymbol.MOVIE else TvSymbol.SERIES,
                    tvSubtle,
                    Modifier.align(Alignment.Center),
                    size = 24
                )
            } else {
                TvArtwork(image, Modifier.fillMaxSize(), wide = wide)
            }

            if (!wide && !minimalArtworkOnly && entry.voteAverage >= 0.5) {
                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(tvBackground.copy(alpha = 0.80f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    ArcticIcon(TvSymbol.STAR, color = tvWarning, size = 10)
                    TvLabel(
                        String.format(Locale.GERMAN, "%.1f", entry.voteAverage),
                        size = 11,
                        color = tvText,
                        weight = FontWeight.Bold
                    )
                }
            }

            if (entry.seen) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(tvSuccess),
                    contentAlignment = Alignment.Center
                ) {
                    ArcticIcon(TvSymbol.CHECK, color = tvOnPlay, size = 11)
                }
            }

            entry.progress?.takeIf { it > 0.01f }?.let { progress ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(tvBackground.copy(alpha = 0.88f))
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .background(tvProgressGradient)
                    )
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .border(
                        width = if (focus) 2.5.dp else 1.dp,
                        color = if (focus) tvPlayFill else tvBorder.copy(alpha = 0.35f),
                        shape = shape
                    )
            )
        }

        if (!minimalArtworkOnly) {
            TvLabel(
                text = entry.title,
                size = 13,
                color = if (focus) tvText else tvMuted,
                weight = if (focus) FontWeight.Bold else FontWeight.Medium
            )
            entry.subtitle?.takeIf(String::isNotBlank)?.let {
                TvLabel(it, 11, color = tvSubtle)
            }
        }
    }
}

@Composable
internal fun TvSetupScreen(
    onOpenQrSetup: () -> Unit,
    onValidateAndSave: suspend (String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    val qrFocus = remember { FocusRequester() }
    var token by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var inputFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        qrFocus.tryFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF142848), tvBackground))),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth(0.80f)
                .clip(RoundedCornerShape(20.dp))
                .background(tvSurface.copy(alpha = 0.96f))
                .border(1.dp, tvBorder, RoundedCornerShape(20.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_kairos_logo),
                    contentDescription = "Kairos",
                    modifier = Modifier.size(44.dp)
                )
                Column {
                    TvLabel("Willkommen bei Kairos TV", 28, weight = FontWeight.Bold)
                    TvLabel("Einmalige Einrichtung · bequem per Handy-QR-Code oder Fernbedienung", 14, color = tvMuted)
                }
            }

            // Schnellster Weg: QR-Code mit dem Smartphone scannen
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tvPrimary.copy(alpha = 0.14f))
                    .border(1.dp, tvPrimary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f).padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    TvLabel("Empfohlen: Mit dem Handy einrichten", 16, color = tvPrimaryLight, weight = FontWeight.Bold)
                    TvLabel(
                        "Scanne den QR-Code im WLAN und sende TMDB-Token, Trakt & GitHub-Token ohne Tippen ans TV.",
                        13,
                        color = tvMuted,
                        lines = 2
                    )
                }
                TvButton(
                    text = "QR-Code öffnen",
                    modifier = Modifier.focusRequester(qrFocus),
                    primary = true,
                    symbol = TvSymbol.SLIDERS,
                    onClick = onOpenQrSetup
                )
            }

            TvLabel("Oder TMDB-Token direkt eingeben:", 13, color = tvSubtle, weight = FontWeight.Bold)

            val fieldShape = RoundedCornerShape(10.dp)
            BasicTextField(
                value = token,
                onValueChange = {
                    token = it
                    error = ""
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { inputFocused = it.isFocused }
                    .clip(fieldShape)
                    .background(tvBackground)
                    .border(if (inputFocused) 2.dp else 1.dp, if (inputFocused) tvPrimaryLight else tvBorder, fieldShape)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                singleLine = true,
                textStyle = TextStyle(color = tvText, fontSize = 16.sp, fontFamily = ArcticTypeface),
                cursorBrush = SolidColor(tvPrimaryLight),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                decorationBox = { inner ->
                    Box {
                        if (token.isBlank()) {
                            TvLabel("eyJhbGciOiJIUzI1NiJ9… oder 32-stelliger API-Key", 15, color = tvSubtle)
                        }
                        inner()
                    }
                }
            )

            if (error.isNotBlank()) {
                TvLabel(error, 14, color = tvError, lines = 2)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvButton(
                    text = if (checking) "Token wird geprüft …" else "Token prüfen & starten",
                    symbol = TvSymbol.CHECK,
                    enabled = !checking
                ) {
                    val cleaned = token.trim()
                    if (cleaned.isBlank()) {
                        error = "Bitte gib deinen TMDB-Token ein oder nutze den QR-Code oben."
                        return@TvButton
                    }
                    checking = true
                    error = ""
                    scope.launch {
                        val valid = onValidateAndSave(cleaned)
                        checking = false
                        if (!valid) {
                            error = "Der TMDB-Token wurde abgelehnt oder es besteht keine Verbindung."
                        }
                    }
                }
                TvLabel("themoviedb.org/settings/api", 13, color = tvSubtle)
            }
        }
    }
}

internal fun FocusRequester.tryFocus(): Boolean = try {
    requestFocus()
    true
} catch (_: IllegalStateException) {
    false
}
