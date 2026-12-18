package de.kairos.tv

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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TvUiStyle
import java.util.Locale

internal fun TvUiStyle.displayTitle(): String = when (this) {
    TvUiStyle.CLASSIC -> "Kairos Klassik"
    TvUiStyle.SPOTLIGHT_EXPAND -> "Spotlight Expand"
    TvUiStyle.CINEMA_CARD -> "Cinema Banner"
    TvUiStyle.HORIZON -> "Horizon Minimal"
}

internal fun TvUiStyle.displayDescription(): String = when (this) {
    TvUiStyle.CLASSIC -> "Schlanke linke Seitenleiste, ruhige Karten & neue ClearLogo-Titelbanner."
    TvUiStyle.SPOTLIGHT_EXPAND -> "Top-Navigation & dynamisch aufklappende 16:9-Fokuskachel mit ClearLogo."
    TvUiStyle.CINEMA_CARD -> "Top-Navigation & großes abgerundetes Kino-Banner mit Direkt-Abspielen."
    TvUiStyle.HORIZON -> "Randloses Vollbild-Kino, minimale Top-Leiste, Uhrzeit & reine Artwork-Poster."
}

private val navOrderTop = listOf(
    TvSection.SEARCH,
    TvSection.HOME,
    TvSection.SERIES,
    TvSection.MOVIES,
    TvSection.LIBRARY,
    TvSection.SETTINGS
)

private val navOrderHorizon = listOf(
    TvSection.HOME,
    TvSection.MOVIES,
    TvSection.SERIES,
    TvSection.SEARCH,
    TvSection.LIBRARY,
    TvSection.SETTINGS
)

/**
 * Gemeinsame obere Navigationsleiste für die modernen Top-Bar-Layouts
 * (SPOTLIGHT_EXPAND, CINEMA_CARD und HORIZON).
 */
@Composable
internal fun TvTopNavigationBar(
    section: TvSection,
    style: TvUiStyle,
    topNavFocus: FocusRequester,
    focusContent: () -> Boolean,
    onSection: (TvSection) -> Unit
) {
    val isHorizon = style == TvUiStyle.HORIZON
    val order = if (isHorizon) navOrderHorizon else navOrderTop
    val clock = rememberLiveClock()

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 42.dp, vertical = 18.dp)
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (!isHorizon) {
            // Links: dezentes Kairos-Icon-Badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_kairos_logo),
                    contentDescription = "Kairos",
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Navigations-Tabs (zentriert bei Spotlight/Cinema, linksbündig bei Horizon)
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (isHorizon) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            order.forEach { destination ->
                val selected = section == destination
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(999.dp)
                val iconOnly = !isHorizon && destination == TvSection.SEARCH
                val bg = when {
                    focused -> tvPlayFill
                    selected -> if (isHorizon) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.18f)
                    else -> Color.Transparent
                }
                val fg = when {
                    focused -> tvOnPlay
                    selected -> tvText
                    else -> tvMuted.copy(alpha = 0.84f)
                }
                Row(
                    Modifier
                        .then(if (selected) Modifier.focusRequester(topNavFocus) else Modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .onPreviewKeyEvent {
                            if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) focusContent()
                            else false
                        }
                        .clip(shape)
                        .background(bg)
                        .border(
                            width = if (focused) 1.5.dp else if (selected && isHorizon) 1.dp else 0.dp,
                            color = if (focused) tvPrimaryLight else Color.White.copy(alpha = 0.22f),
                            shape = shape
                        )
                        .semantics { contentDescription = destination.label }
                        .clickable(role = Role.Button) { onSection(destination) }
                        .padding(
                            horizontal = if (iconOnly) 13.dp else 16.dp,
                            vertical = 8.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    if (iconOnly || destination == TvSection.SETTINGS) {
                        ArcticIcon(destination.symbol, color = fg, size = 14)
                    }
                    if (!iconOnly) {
                        TvLabel(
                            text = destination.label,
                            size = 15,
                            color = fg,
                            weight = if (selected || focused) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Rechts: Kairos-Wortmarke oder dezente Uhrzeit (bei Horizon)
        if (isHorizon) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_kairos_logo),
                    contentDescription = "Kairos",
                    modifier = Modifier.size(22.dp)
                )
                TvLabel(clock, 16, color = tvText, weight = FontWeight.Bold)
            }
        } else {
            TvLabel("KAIROS", 19, color = tvPrimaryLight, weight = FontWeight.Bold)
        }
    }
}

/**
 * Layout 2: „Spotlight Expand“ (inspiriert von den neuen Netflix-TV-Screenshots).
 * Top-Bar + dynamisch aufklappende 16:9-Fokuskachel mit ClearLogo + inline Metadaten & Handlung darunter.
 */
@Composable
internal fun TvSpotlightExpandBrowse(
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
    settings: @Composable (Modifier) -> Unit
) {
    val topNav = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var focusedRowIdx by remember { mutableIntStateOf(0) }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    val activeRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val displayShelves = shelves.filter { it.entries.isNotEmpty() }
    val shelvesState = rememberLazyListState()
    val logoCache = remember { mutableStateMapOf<String, String?>() }

    val focusedLogoKey = spotlight?.takeIf { it.tmdbId != null }?.let { "${it.kind.routeValue}:${it.tmdbId}" }
    LaunchedEffect(focusedLogoKey) {
        val target = spotlight ?: return@LaunchedEffect
        val id = target.tmdbId ?: return@LaunchedEffect
        val key = "${target.kind.routeValue}:$id"
        if (key !in logoCache) {
            logoCache[key] = resolveLogo(target.kind, id)
        }
    }

    fun restoreFocus(): Boolean =
        activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() || topNav.tryFocus()

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        focusedRowIdx = 0
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) restoreFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0C121D), tvBackground, Color(0xFF05080E))
                )
            )
            .focusProperties { canFocus = visible }
    ) {
        Column(Modifier.fillMaxSize()) {
            TvTopNavigationBar(
                section = section,
                style = TvUiStyle.SPOTLIGHT_EXPAND,
                topNavFocus = topNav,
                focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
                onSection = onSection
            )

            if (section == TvSection.SETTINGS) {
                settings(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 42.dp, vertical = 6.dp)
                        .focusRequester(content)
                )
            } else {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(start = 42.dp)
                ) {
                    if (section == TvSection.SEARCH) {
                        SearchHeader(
                            query = query,
                            recentSearches = recentSearches,
                            upFocus = topNav,
                            content = content,
                            onQueryChange = { query = it },
                            onSubmit = { term ->
                                query = term
                                if (term.isNotBlank()) onSearch(term.trim())
                            },
                            onClearRecent = onClearRecentSearches
                        )
                    }
                    if (status.isNotBlank()) {
                        TvLabel(status, 15, Modifier.padding(bottom = 10.dp), color = tvMuted, lines = 2)
                    }

                    LazyColumn(
                        state = shelvesState,
                        verticalArrangement = Arrangement.spacedBy(24.dp),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp)
                    ) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                            val rowSpotlight = spotlight?.takeIf { focusedRowIdx == row }
                                ?: shelf.entries.firstOrNull()?.takeIf { focusedRowIdx == row }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                TvLabel(shelf.title, 20, weight = FontWeight.Bold)
                                LazyRow(
                                    Modifier.focusGroup(),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    contentPadding = PaddingValues(end = 48.dp, top = 4.dp, bottom = 4.dp)
                                ) {
                                    itemsIndexed(shelf.entries, key = { _, e -> "${shelf.id}:${e.key}" }) { index, entry ->
                                        val key = "${section.name}/${shelf.id}/${entry.key}"
                                        val request = remember { FocusRequester() }
                                        DisposableEffect(key) {
                                            activeRequesters[key] = request
                                            onDispose { activeRequesters.remove(key, request) }
                                        }
                                        val first = row == 0 && index == 0 && section != TvSection.SEARCH
                                        val entryLogo = entry.tmdbId?.let { logoCache["${entry.kind.routeValue}:$it"] }
                                        ExpandingSpotlightCard(
                                            entry = entry,
                                            logoUrl = entryLogo,
                                            alwaysWide = shelf.wide,
                                            modifier = Modifier
                                                .then(if (first) Modifier.focusRequester(content) else Modifier)
                                                .focusRequester(request)
                                                .focusProperties { if (row == 0 && section != TvSection.SEARCH) up = topNav },
                                            onFocused = {
                                                focusedRowIdx = row
                                                spotlight = entry
                                                activeKey = key
                                                if (index >= shelf.entries.size - 4) onLoadMoreShelf(shelf.id)
                                            },
                                            onClick = { onEntry(entry) }
                                        )
                                    }
                                }

                                // Inline Metadaten & 2-Zeilen-Handlung direkt unter der aktiven Reihe
                                if (rowSpotlight != null) {
                                    val metaLine = buildList {
                                        rowSpotlight.genres.firstOrNull()?.let(::add)
                                        if (rowSpotlight.year.isNotBlank()) add(rowSpotlight.year)
                                        if (rowSpotlight.voteAverage >= 0.5) {
                                            add("★ " + String.format(Locale.GERMAN, "%.1f", rowSpotlight.voteAverage))
                                        }
                                        if (rowSpotlight.subtitle != null && rowSpotlight.subtitle != rowSpotlight.year) {
                                            add(rowSpotlight.subtitle)
                                        }
                                    }.joinToString("  •  ")
                                    Column(
                                        Modifier.padding(top = 2.dp, end = 48.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (metaLine.isNotBlank()) {
                                            TvLabel(metaLine, 14, color = tvText, weight = FontWeight.Bold)
                                        }
                                        val desc = rowSpotlight.overview.ifBlank { rowSpotlight.title }
                                        TvLabel(desc, 15, Modifier.widthIn(max = 660.dp), color = tvMuted, lines = 2)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandingSpotlightCard(
    entry: TvCardItem,
    logoUrl: String?,
    alwaysWide: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val expanded = focused || alwaysWide
    val width by animateDpAsState(
        targetValue = if (expanded) 374.dp else 144.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "expandCardWidth"
    )
    val height = 210.dp
    val shape = RoundedCornerShape(12.dp)
    val image = if (expanded) entry.backdropUrl ?: entry.posterUrl else entry.posterUrl ?: entry.backdropUrl

    Box(
        modifier
            .width(width)
            .height(height)
            .onFocusChanged {
                focused = it.isFocused
                if (focused) onFocused()
            }
            .clip(shape)
            .background(tvSurface)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        TvArtwork(image, Modifier.fillMaxSize(), wide = expanded)

        // Unterer Verlauf für klare Lesbarkeit von ClearLogo / Titel
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.45f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = if (expanded) 0.88f else 0.72f)
                        )
                    )
                )
        )

        if (expanded) {
            // ClearLogo oder fetter Titel unten links + Badge unten rechts
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, end = 120.dp, bottom = 14.dp)
            ) {
                TvTitleOrLogo(
                    title = entry.title,
                    logoUrl = logoUrl,
                    maxLogoWidth = 200.dp,
                    maxLogoHeight = 56.dp,
                    fallbackSize = 24,
                    maxTitleWidth = 230.dp
                )
            }
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (entry.voteAverage >= 0.5) {
                    TvGlassPill(
                        text = String.format(Locale.GERMAN, "%.1f", entry.voteAverage),
                        symbol = TvSymbol.STAR,
                        symbolColor = tvWarning
                    )
                }
            }
        } else {
            TvLabel(
                text = entry.title,
                size = 13,
                color = tvText,
                weight = FontWeight.Bold,
                lines = 2,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            )
        }

        // Gesehen-Haken
        if (entry.seen) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(tvSuccess),
                contentAlignment = Alignment.Center
            ) {
                ArcticIcon(TvSymbol.CHECK, color = tvOnPlay, size = 11)
            }
        }

        // Fortschrittsbalken
        entry.progress?.takeIf { it > 0.01f }?.let { progress ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.Black.copy(alpha = 0.75f))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(tvProgressGradient))
            }
        }

        // Fokusrahmen (knackiger weißer Rand wie im Screenshot)
        Box(
            Modifier
                .fillMaxSize()
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else tvBorder.copy(alpha = 0.35f),
                    shape = shape
                )
        )
    }
}

/**
 * Layout 3: „Cinema Banner“ (inspiriert von Screenshot 3 – gerahmtes Hero-Banner + Top-Bar + Posterreihen).
 */
@Composable
internal fun TvCinemaCardBrowse(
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
    onLoadMoreShelf: (String) -> Unit,
    settings: @Composable (Modifier) -> Unit
) {
    val topNav = remember { FocusRequester() }
    val heroPlay = remember { FocusRequester() }
    val firstShelfItem = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    val activeRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val displayShelves = shelves.filter { it.entries.isNotEmpty() }
    val hero = spotlight ?: displayShelves.firstOrNull()?.entries?.firstOrNull()
    val hasHeroBanner = section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && hero != null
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
    val heroLogo = heroLogoKey?.let(logoCache::get)

    fun restoreFocus(): Boolean =
        activeRequesters[activeKey]?.tryFocus() == true ||
            (if (hasHeroBanner) heroPlay.tryFocus() else false) ||
            firstShelfItem.tryFocus() ||
            topNav.tryFocus()

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) restoreFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF101622), tvBackground)))
            .focusProperties { canFocus = visible }
    ) {
        Column(Modifier.fillMaxSize()) {
            TvTopNavigationBar(
                section = section,
                style = TvUiStyle.CINEMA_CARD,
                topNavFocus = topNav,
                focusContent = {
                    activeRequesters[activeKey]?.tryFocus() == true ||
                        (if (hasHeroBanner) heroPlay.tryFocus() else false) ||
                        firstShelfItem.tryFocus()
                },
                onSection = onSection
            )

            if (section == TvSection.SETTINGS) {
                settings(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 42.dp, vertical = 6.dp)
                        .focusRequester(firstShelfItem)
                )
            } else {
                LazyColumn(
                    state = shelvesState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (section == TvSection.SEARCH) {
                        item("search_box") {
                            Box(Modifier.padding(horizontal = 42.dp)) {
                                SearchHeader(
                                    query = query,
                                    recentSearches = recentSearches,
                                    upFocus = topNav,
                                    content = firstShelfItem,
                                    onQueryChange = { query = it },
                                    onSubmit = { term ->
                                        query = term
                                        if (term.isNotBlank()) onSearch(term.trim())
                                    },
                                    onClearRecent = onClearRecentSearches
                                )
                            }
                        }
                    } else if (hasHeroBanner) {
                        item("cinema_banner") {
                            val currentHero = hero!!
                            val bannerShape = RoundedCornerShape(20.dp)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 42.dp)
                                    .height(286.dp)
                                    .shadow(20.dp, bannerShape, ambientColor = Color.Black, spotColor = Color.Black)
                                    .clip(bannerShape)
                                    .background(tvSurface)
                                    .border(1.dp, tvBorder.copy(alpha = 0.85f), bannerShape)
                            ) {
                                Crossfade(
                                    targetState = currentHero.backdropUrl ?: currentHero.posterUrl,
                                    animationSpec = tween(480),
                                    label = "bannerImg"
                                ) { url ->
                                    TvArtwork(url, Modifier.fillMaxSize(), wide = true)
                                }
                                Box(
                                    Modifier.fillMaxSize().background(
                                        Brush.horizontalGradient(
                                            colorStops = arrayOf(
                                                0.0f to tvBackground.copy(alpha = 0.96f),
                                                0.44f to tvBackground.copy(alpha = 0.80f),
                                                0.74f to tvBackground.copy(alpha = 0.22f),
                                                1.0f to Color.Transparent
                                            )
                                        )
                                    )
                                )
                                Box(
                                    Modifier.fillMaxSize().background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, tvBackground.copy(alpha = 0.65f))
                                        )
                                    )
                                )
                                Column(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(horizontal = 32.dp, vertical = 26.dp)
                                        .widthIn(max = 520.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TvTitleOrLogo(
                                        title = currentHero.title,
                                        logoUrl = heroLogo,
                                        maxLogoWidth = 320.dp,
                                        maxLogoHeight = 76.dp,
                                        fallbackSize = 36,
                                        maxTitleWidth = 500.dp
                                    )
                                    val meta = buildList {
                                        add(if (currentHero.kind == MediaKind.SERIES) "Serie" else "Film")
                                        currentHero.genres.firstOrNull()?.let(::add)
                                        if (currentHero.year.isNotBlank()) add(currentHero.year)
                                        if (currentHero.voteAverage >= 0.5) {
                                            add("★ " + String.format(Locale.GERMAN, "%.1f", currentHero.voteAverage))
                                        }
                                    }.joinToString("  •  ")
                                    TvLabel(meta, 13, color = tvText, weight = FontWeight.Bold)
                                    if (currentHero.overview.isNotBlank()) {
                                        TvLabel(currentHero.overview, 14, color = tvMuted, lines = 2)
                                    }
                                    Row(
                                        Modifier.focusGroup().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        TvButton(
                                            text = if (currentHero.progress != null) "Fortsetzen" else "Abspielen",
                                            modifier = Modifier
                                                .focusRequester(heroPlay)
                                                .focusProperties { up = topNav; down = firstShelfItem },
                                            primary = true,
                                            symbol = TvSymbol.PLAY
                                        ) {
                                            onQuickPlay(currentHero)
                                        }
                                        TvButton(
                                            text = "Mehr Infos",
                                            modifier = Modifier.focusProperties { up = topNav; down = firstShelfItem }
                                        ) {
                                            onEntry(currentHero)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (status.isNotBlank()) {
                        item("status") {
                            TvLabel(status, 15, Modifier.padding(horizontal = 42.dp), color = tvMuted, lines = 2)
                        }
                    }

                    itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                        Column(
                            Modifier.padding(start = 42.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvLabel(shelf.title, 19, weight = FontWeight.Bold)
                            LazyRow(
                                Modifier.focusGroup(),
                                horizontalArrangement = Arrangement.spacedBy(15.dp),
                                contentPadding = PaddingValues(end = 42.dp, top = 5.dp, bottom = 5.dp)
                            ) {
                                itemsIndexed(shelf.entries, key = { _, e -> "${shelf.id}:${e.key}" }) { index, entry ->
                                    val key = "${section.name}/${shelf.id}/${entry.key}"
                                    val request = remember { FocusRequester() }
                                    DisposableEffect(key) {
                                        activeRequesters[key] = request
                                        onDispose { activeRequesters.remove(key, request) }
                                    }
                                    val isFirstTile = row == 0 && index == 0 && section != TvSection.SEARCH
                                    EntryTile(
                                        entry = entry,
                                        wide = shelf.wide,
                                        minimalArtworkOnly = false,
                                        classicCalm = true,
                                        modifier = Modifier
                                            .then(if (isFirstTile) Modifier.focusRequester(firstShelfItem) else Modifier)
                                            .focusRequester(request)
                                            .focusProperties {
                                                if (row == 0 && hasHeroBanner) up = heroPlay
                                                else if (row == 0 && section != TvSection.SEARCH) up = topNav
                                            },
                                        onFocused = {
                                            spotlight = entry
                                            activeKey = key
                                            if (index >= shelf.entries.size - 4) onLoadMoreShelf(shelf.id)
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
}

/**
 * Layout 4: „Horizon Minimal“ (inspiriert von Screenshot 5 – Apple TV+ / Low Tide Minimal-Kino).
 * Top-Left-Navigation, schlichte Uhrzeit oben rechts, randloser Vollbild-Backdrop & reine Artwork-Poster mit Glow-Halo.
 */
@Composable
internal fun TvHorizonBrowse(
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
    settings: @Composable (Modifier) -> Unit
) {
    val topNav = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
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
    val heroLogo = heroLogoKey?.let(logoCache::get)

    fun restoreFocus(): Boolean =
        activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() || topNav.tryFocus()

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) restoreFocus()
    }

    BoxWithConstraints(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        val heroHeight = (maxHeight * 0.42f).coerceIn(170.dp, 248.dp)
        TvBackdrop(if (hasHero) (hero?.backdropUrl ?: hero?.posterUrl) else null)

        Column(Modifier.fillMaxSize()) {
            TvTopNavigationBar(
                section = section,
                style = TvUiStyle.HORIZON,
                topNavFocus = topNav,
                focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
                onSection = onSection
            )

            if (section == TvSection.SETTINGS) {
                settings(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 42.dp, vertical = 6.dp)
                        .focusRequester(content)
                )
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().padding(start = 42.dp)) {
                    if (section == TvSection.SEARCH) {
                        SearchHeader(
                            query = query,
                            recentSearches = recentSearches,
                            upFocus = topNav,
                            content = content,
                            onQueryChange = { query = it },
                            onSubmit = { term ->
                                query = term
                                if (term.isNotBlank()) onSearch(term.trim())
                            },
                            onClearRecent = onClearRecentSearches
                        )
                    } else if (hasHero) {
                        val h = hero!!
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .height(heroHeight)
                                .padding(end = 160.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.Bottom
                        ) {
                            Crossfade(
                                targetState = Triple(h.key, h.title, heroLogo),
                                animationSpec = tween(320),
                                label = "horizonTitle"
                            ) { (_, title, logo) ->
                                TvTitleOrLogo(
                                    title = title,
                                    logoUrl = logo,
                                    maxLogoWidth = 370.dp,
                                    maxLogoHeight = 86.dp,
                                    fallbackSize = 46,
                                    maxTitleWidth = 600.dp
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvGlassPill(if (h.kind == MediaKind.SERIES) "Serie" else "Film", textColor = tvText)
                                h.genres.firstOrNull()?.let { TvGlassPill(it, textColor = tvMuted) }
                                if (h.year.isNotBlank()) TvGlassPill(h.year, textColor = tvMuted)
                                if (h.voteAverage >= 0.5) {
                                    TvGlassPill(
                                        String.format(Locale.GERMAN, "%.1f", h.voteAverage),
                                        symbol = TvSymbol.STAR,
                                        symbolColor = tvWarning
                                    )
                                }
                            }
                            if (h.overview.isNotBlank()) {
                                TvLabel(
                                    h.overview,
                                    15,
                                    Modifier.widthIn(max = 520.dp).padding(top = 10.dp),
                                    color = tvMuted,
                                    lines = 2
                                )
                            }
                        }
                    }

                    if (status.isNotBlank()) {
                        TvLabel(status, 15, Modifier.padding(bottom = 8.dp), color = tvMuted, lines = 2)
                    }

                    LazyColumn(
                        state = shelvesState,
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                        contentPadding = PaddingValues(bottom = 32.dp)
                    ) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvLabel(shelf.title, 18, color = tvMuted, weight = FontWeight.Medium)
                                LazyRow(
                                    Modifier.focusGroup(),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(start = 6.dp, end = 44.dp, top = 8.dp, bottom = 10.dp)
                                ) {
                                    itemsIndexed(shelf.entries, key = { _, e -> "${shelf.id}:${e.key}" }) { index, entry ->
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
                                            minimalArtworkOnly = !shelf.wide,
                                            classicCalm = false,
                                            modifier = Modifier
                                                .then(if (first) Modifier.focusRequester(content) else Modifier)
                                                .focusRequester(request)
                                                .focusProperties { if (row == 0 && section != TvSection.SEARCH) up = topNav },
                                            onFocused = {
                                                spotlight = entry
                                                activeKey = key
                                                if (index >= shelf.entries.size - 4) onLoadMoreShelf(shelf.id)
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
    }
}
