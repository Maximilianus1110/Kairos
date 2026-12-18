@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package de.kairos.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TvUiStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
 * mit klaren Fokusgrenzen (kein versehentliches Wegspringen) und direktem Einstieg per Down/OK.
 */
@Composable
internal fun TvTopNavigationBar(
    section: TvSection,
    style: TvUiStyle,
    topNavFocus: FocusRequester,
    onFocusStateChanged: (Boolean) -> Unit,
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
            .onFocusChanged { onFocusStateChanged(it.hasFocus) }
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (!isHorizon) {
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

        Row(
            horizontalArrangement = Arrangement.spacedBy(if (isHorizon) 6.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            order.forEachIndexed { idx, destination ->
                val selected = section == destination
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(999.dp)
                val iconOnly = !isHorizon && destination == TvSection.SEARCH
                val bg = when {
                    focused -> tvPlayFill
                    selected -> Color.White.copy(alpha = 0.18f)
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
                        .focusProperties {
                            up = FocusRequester.Cancel
                            if (idx == 0) left = FocusRequester.Cancel
                            if (idx == order.lastIndex) right = FocusRequester.Cancel
                        }
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused && section != destination) {
                                onSection(destination)
                            }
                        }
                        .onPreviewKeyEvent {
                            if (it.key == Key.DirectionDown && it.type == KeyEventType.KeyDown) {
                                if (section != destination) onSection(destination)
                                focusContent()
                                true
                            } else {
                                false
                            }
                        }
                        .clip(shape)
                        .background(bg)
                        .border(
                            width = if (focused) 1.5.dp else if (selected && isHorizon) 1.dp else 0.dp,
                            color = if (focused) tvPrimaryLight else Color.White.copy(alpha = 0.22f),
                            shape = shape
                        )
                        .semantics { contentDescription = destination.label }
                        .clickable(role = Role.Button) {
                            if (section != destination) onSection(destination)
                            focusContent()
                        }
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
 * Layout 2: „Spotlight Expand“ — Top-Bar + dynamisch aufklappende 16:9-Fokuskachel mit Auto-Scroll-Framing.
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
    settings: @Composable (Modifier, FocusRequester, FocusRequester, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val topNav = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var focusedRowIdx by remember { mutableIntStateOf(0) }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    var navHasFocus by remember { mutableStateOf(false) }
    var initialFocused by remember { mutableStateOf(false) }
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

    BackHandler(enabled = visible && !navHasFocus) {
        scope.launch {
            shelvesState.animateScrollToItem(0)
            topNav.tryFocus()
        }
    }

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        focusedRowIdx = 0
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) {
            withFrameNanos { }
            restoreFocus()
        }
    }
    LaunchedEffect(displayShelves.isNotEmpty(), visible) {
        if (visible && !initialFocused && displayShelves.isNotEmpty()) {
            withFrameNanos { }
            if (content.tryFocus()) initialFocused = true
        }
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
                onFocusStateChanged = { navHasFocus = it },
                focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
                onSection = onSection
            )

            if (section == TvSection.SETTINGS) {
                settings(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 42.dp, vertical = 6.dp),
                    content,
                    topNav,
                    true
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
                        contentPadding = PaddingValues(top = 4.dp, bottom = 42.dp)
                    ) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                            val rowKey = "${section.name}/${shelf.id}"
                            val rowRequester = remember { FocusRequester() }
                            DisposableEffect(rowKey) {
                                activeRequesters[rowKey] = rowRequester
                                onDispose { activeRequesters.remove(rowKey, rowRequester) }
                            }
                            val firstRow = row == 0 && section != TvSection.SEARCH
                            val isActiveRow = focusedRowIdx == row
                            val rowSpotlight = spotlight?.takeIf { isActiveRow }
                                ?: shelf.entries.firstOrNull()?.takeIf { isActiveRow }

                            SpotlightExpandRow(
                                shelf = shelf,
                                rowFocused = isActiveRow && !navHasFocus,
                                logoCache = logoCache,
                                modifier = Modifier
                                    .then(if (firstRow) Modifier.focusRequester(content) else Modifier)
                                    .focusRequester(rowRequester)
                                    .focusProperties {
                                        left = FocusRequester.Cancel
                                        right = FocusRequester.Cancel
                                        if (row == 0 && section != TvSection.SEARCH) up = topNav
                                        if (row == displayShelves.lastIndex) down = FocusRequester.Cancel
                                    },
                                onRowFocused = { entry ->
                                    focusedRowIdx = row
                                    spotlight = entry
                                    activeKey = rowKey
                                    scope.launch {
                                        shelvesState.animateScrollToItem(row)
                                    }
                                },
                                onSelectionChanged = { entry, index ->
                                    focusedRowIdx = row
                                    spotlight = entry
                                    activeKey = rowKey
                                    if (index >= shelf.entries.size - 4) onLoadMoreShelf(shelf.id)
                                },
                                onClickEntry = onEntry
                            )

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
                                    Modifier.padding(top = 8.dp, end = 48.dp),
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

/**
 * Fixiertes Netflix-TV-Karussell für „Spotlight Expand“:
 * - Position 0: großer 16:9-Slot an Stelle 1, normale Poster rechts daneben.
 * - Ab Position 1 (n >= 1): Fokus-Position bleibt fest an Stelle 2 verankert (1 Poster links sichtbar),
 *   und der Katalog gleitet sanft horizontal wie bei Netflix durch (ohne Zoom-/10%-Animation).
 * - Beim Wechsel in eine andere Kategorie/Reihe springt die Reihe immer auf Position 1 (Index 0).
 */
@Composable
private fun SpotlightExpandRow(
    shelf: TvShelf,
    rowFocused: Boolean,
    logoCache: Map<String, String?>,
    modifier: Modifier,
    onRowFocused: (TvCardItem) -> Unit,
    onSelectionChanged: (TvCardItem, Int) -> Unit,
    onClickEntry: (TvCardItem) -> Unit
) {
    val entries = shelf.entries
    if (entries.isEmpty()) return

    var selectedIndex by remember(shelf.id) { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }

    // Bei jedem Kategoriewechsel (Reihe verlässt Fokus) sauber auf Position 1 zurücksetzen
    LaunchedEffect(rowFocused) {
        if (!rowFocused) {
            selectedIndex = 0
        }
    }

    val safeIndex = selectedIndex.coerceIn(0, entries.lastIndex)
    val activeEntry = entries[safeIndex]
    val anchoredAtSecond = safeIndex >= 1

    // Sichtbares Fenster: bei Index 0 ab 0, ab Index 1 genau 1 Poster links (safeIndex - 1) + Fokus an Slot 2
    val windowStart = if (anchoredAtSecond) safeIndex - 1 else 0
    val visibleCount = 7

    val posterBaseWidth = if (shelf.wide) 220.dp else 144.dp
    val stepPx = with(LocalDensity.current) { (posterBaseWidth + 14.dp).toPx() }
    val slideOffset = remember(shelf.id) { Animatable(0f) }
    var prevWindowStart by remember(shelf.id) { mutableIntStateOf(0) }

    LaunchedEffect(windowStart) {
        val delta = windowStart - prevWindowStart
        prevWindowStart = windowStart
        if (delta == 1 || delta == -1) {
            slideOffset.snapTo(delta * stepPx)
            slideOffset.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
        } else {
            slideOffset.snapTo(0f)
        }
    }

    val slot0Width by animateDpAsState(
        targetValue = if (hasFocus && !anchoredAtSecond) 374.dp else posterBaseWidth,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "spotlightSlot0Width"
    )
    val slot1Width by animateDpAsState(
        targetValue = if (hasFocus && anchoredAtSecond) 374.dp else posterBaseWidth,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "spotlightSlot1Width"
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TvLabel(shelf.title, 20, weight = FontWeight.Bold)
            if (hasFocus) {
                TvLabel("${safeIndex + 1} / ${entries.size}", 12, color = tvPrimaryLight, weight = FontWeight.Bold)
            }
        }

        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 4.dp)
                .onFocusChanged { state ->
                    val nowFocused = state.isFocused
                    if (nowFocused && !hasFocus) {
                        hasFocus = true
                        onRowFocused(entries[selectedIndex.coerceIn(0, entries.lastIndex)])
                    } else if (!nowFocused && hasFocus) {
                        hasFocus = false
                    }
                }
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (ev.key) {
                        Key.DirectionRight -> {
                            if (selectedIndex < entries.lastIndex) {
                                selectedIndex++
                                onSelectionChanged(entries[selectedIndex], selectedIndex)
                            }
                            true
                        }
                        Key.DirectionLeft -> {
                            if (selectedIndex > 0) {
                                selectedIndex--
                                onSelectionChanged(entries[selectedIndex], selectedIndex)
                            }
                            true
                        }
                        else -> false
                    }
                }
                .clickable(role = Role.Button) { onClickEntry(activeEntry) }
                .focusable(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (slot in 0 until visibleCount) {
                val entryIndex = windowStart + slot
                if (entryIndex > entries.lastIndex) break
                val item = entries[entryIndex]
                val isSpotlightSlot = hasFocus && (
                    (!anchoredAtSecond && slot == 0) ||
                        (anchoredAtSecond && slot == 1)
                    )
                val slotWidth = when (slot) {
                    0 -> slot0Width
                    1 -> slot1Width
                    else -> posterBaseWidth
                }

                if (isSpotlightSlot) {
                    val entryLogo = item.tmdbId?.let { logoCache["${item.kind.routeValue}:$it"] }
                    AnchoredSpotlightCard(
                        entry = item,
                        logoUrl = entryLogo,
                        width = slotWidth,
                        focused = true
                    )
                } else {
                    CompactPosterCard(
                        entry = item,
                        width = slotWidth,
                        wide = shelf.wide,
                        dimmed = hasFocus && slot == 0 && anchoredAtSecond,
                        slideOffsetPx = slideOffset.value
                    )
                }
            }
        }
    }
}

/**
 * Verankerte 16:9-Spotlight-Kachel mit ruhigem Crossfade ohne Zoom-/Skalierungs-Animation.
 */
@Composable
private fun AnchoredSpotlightCard(
    entry: TvCardItem,
    logoUrl: String?,
    width: androidx.compose.ui.unit.Dp,
    focused: Boolean
) {
    val height = 210.dp
    val shape = RoundedCornerShape(12.dp)

    Box(
        Modifier
            .width(width)
            .height(height)
            .shadow(18.dp, shape, ambientColor = tvPrimary.copy(alpha = 0.4f), spotColor = Color.Black)
            .clip(shape)
            .background(tvSurface)
    ) {
        Crossfade(
            targetState = entry,
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "spotlightCrossfade"
        ) { current ->
            val image = current.backdropUrl ?: current.posterUrl
            Box(Modifier.fillMaxSize()) {
                TvArtwork(image, Modifier.fillMaxSize(), wide = true)

                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.42f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = 0.90f)
                                )
                            )
                        )
                )

                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, end = 108.dp, bottom = 14.dp)
                ) {
                    TvTitleOrLogo(
                        title = current.title,
                        logoUrl = if (current.key == entry.key) logoUrl else null,
                        maxLogoWidth = 210.dp,
                        maxLogoHeight = 58.dp,
                        fallbackSize = 24,
                        maxTitleWidth = 236.dp
                    )
                }

                if (current.voteAverage >= 0.5) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp)
                    ) {
                        TvGlassPill(
                            text = String.format(Locale.GERMAN, "%.1f", current.voteAverage),
                            symbol = TvSymbol.STAR,
                            symbolColor = tvWarning
                        )
                    }
                }

                if (current.seen) {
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

                current.progress?.takeIf { it > 0.01f }?.let { prog ->
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color.Black.copy(alpha = 0.75f))
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(prog.coerceIn(0f, 1f)).background(tvProgressGradient))
                    }
                }
            }
        }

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

@Composable
private fun CompactPosterCard(
    entry: TvCardItem,
    width: androidx.compose.ui.unit.Dp,
    wide: Boolean,
    dimmed: Boolean,
    slideOffsetPx: Float = 0f
) {
    val height = 210.dp
    val shape = RoundedCornerShape(12.dp)
    val image = if (wide) entry.backdropUrl ?: entry.posterUrl else entry.posterUrl ?: entry.backdropUrl

    Box(
        Modifier
            .width(width)
            .height(height)
            .graphicsLayer {
                translationX = slideOffsetPx
                alpha = if (dimmed) 0.72f else 1f
            }
            .clip(shape)
            .background(tvSurface)
    ) {
        TvArtwork(image, Modifier.fillMaxSize(), wide = wide)
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.78f)
                        )
                    )
                )
        )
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
        if (entry.seen) {
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(tvSuccess),
                contentAlignment = Alignment.Center
            ) {
                ArcticIcon(TvSymbol.CHECK, color = tvOnPlay, size = 10)
            }
        }
        entry.progress?.takeIf { it > 0.01f }?.let { prog ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.Black.copy(alpha = 0.75f))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(prog.coerceIn(0f, 1f)).background(tvProgressGradient))
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .border(1.dp, tvBorder.copy(alpha = 0.35f), shape)
        )
    }
}

/**
 * Layout 3: „Cinema Banner“ — Top-Bar + großes gerahmtes Hero-Banner + klare Up/Down-Fokusführung.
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
    settings: @Composable (Modifier, FocusRequester, FocusRequester, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val topNav = remember { FocusRequester() }
    val heroPlay = remember { FocusRequester() }
    val firstShelfItem = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    var navHasFocus by remember { mutableStateOf(false) }
    var initialFocused by remember { mutableStateOf(false) }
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
            firstShelfItem.tryFocus() ||
            (if (hasHeroBanner) heroPlay.tryFocus() else false) ||
            topNav.tryFocus()

    BackHandler(enabled = visible && !navHasFocus) {
        scope.launch {
            shelvesState.animateScrollToItem(0)
            topNav.tryFocus()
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
    LaunchedEffect(displayShelves.isNotEmpty(), visible) {
        if (visible && !initialFocused && displayShelves.isNotEmpty()) {
            withFrameNanos { }
            if (firstShelfItem.tryFocus() || heroPlay.tryFocus()) initialFocused = true
        }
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
                onFocusStateChanged = { navHasFocus = it },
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
                        .padding(horizontal = 42.dp, vertical = 6.dp),
                    firstShelfItem,
                    topNav,
                    true
                )
            } else {
                LazyColumn(
                    state = shelvesState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 36.dp),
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
                                    .height(276.dp)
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
                                        .padding(horizontal = 32.dp, vertical = 24.dp)
                                        .widthIn(max = 520.dp),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    TvTitleOrLogo(
                                        title = currentHero.title,
                                        logoUrl = heroLogo,
                                        maxLogoWidth = 320.dp,
                                        maxLogoHeight = 72.dp,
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
                                                .focusProperties {
                                                    left = FocusRequester.Cancel
                                                    up = topNav
                                                },
                                            primary = true,
                                            pill = true,
                                            symbol = TvSymbol.PLAY
                                        ) {
                                            onQuickPlay(currentHero)
                                        }
                                        TvButton(
                                            text = "Mehr Infos",
                                            modifier = Modifier.focusProperties {
                                                right = FocusRequester.Cancel
                                                up = topNav
                                            },
                                            pill = true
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
                        val rowState = rememberLazyListState()
                        Column(
                            Modifier.padding(start = 42.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TvLabel(shelf.title, 19, weight = FontWeight.Bold)
                            LazyRow(
                                state = rowState,
                                modifier = Modifier.focusGroup(),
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
                                                if (index == 0) left = FocusRequester.Cancel
                                                if (index == shelf.entries.lastIndex) right = FocusRequester.Cancel
                                                if (row == 0 && section != TvSection.SEARCH && !hasHeroBanner) up = topNav
                                                if (row == displayShelves.lastIndex) down = FocusRequester.Cancel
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
 * Layout 4: „Horizon Minimal“ — Edge-to-Edge-Kino, Top-Left-Navigation, Uhrzeit & reine Artwork-Poster.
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
    settings: @Composable (Modifier, FocusRequester, FocusRequester, Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val topNav = remember { FocusRequester() }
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
    val heroLogo = heroLogoKey?.let(logoCache::get)

    fun restoreFocus(): Boolean =
        activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() || topNav.tryFocus()

    BackHandler(enabled = visible && !navHasFocus) {
        scope.launch {
            shelvesState.animateScrollToItem(0)
            topNav.tryFocus()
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
    LaunchedEffect(displayShelves.isNotEmpty(), visible) {
        if (visible && !initialFocused && displayShelves.isNotEmpty()) {
            withFrameNanos { }
            if (content.tryFocus()) initialFocused = true
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        val heroHeight = (maxHeight * 0.42f).coerceIn(170.dp, 248.dp)
        TvBackdrop(if (hasHero) (hero?.backdropUrl ?: hero?.posterUrl) else null)

        Column(Modifier.fillMaxSize()) {
            TvTopNavigationBar(
                section = section,
                style = TvUiStyle.HORIZON,
                topNavFocus = topNav,
                onFocusStateChanged = { navHasFocus = it },
                focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
                onSection = onSection
            )

            if (section == TvSection.SETTINGS) {
                settings(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 42.dp, vertical = 6.dp),
                    content,
                    topNav,
                    true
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
                        contentPadding = PaddingValues(bottom = 36.dp)
                    ) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                            val rowState = rememberLazyListState()
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvLabel(shelf.title, 18, color = tvMuted, weight = FontWeight.Medium)
                                LazyRow(
                                    state = rowState,
                                    modifier = Modifier.focusGroup(),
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
                                                .focusProperties {
                                                    if (index == 0) left = FocusRequester.Cancel
                                                    if (index == shelf.entries.lastIndex) right = FocusRequester.Cancel
                                                    if (row == 0 && section != TvSection.SEARCH) up = topNav
                                                    if (row == displayShelves.lastIndex) down = FocusRequester.Cancel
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
}
