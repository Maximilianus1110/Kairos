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
import kotlinx.coroutines.launch
import java.util.Locale

private val tileShape = RoundedCornerShape(12.dp)
private val wideTileShape = RoundedCornerShape(14.dp)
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
    symbol: TvSymbol? = null,
    enabled: Boolean = true,
    onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit
) {
    var focus by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val bg = when {
        !enabled -> tvSurface.copy(alpha = 0.55f)
        focus -> tvPlayFill
        primary -> tvPlayFill.copy(alpha = 0.92f)
        selected -> tvPrimary.copy(alpha = 0.24f)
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
        selected -> tvPrimary.copy(alpha = 0.78f)
        primary -> Color.Transparent
        else -> tvBorder.copy(alpha = 0.90f)
    }
    val scale by animateFloatAsState(
        targetValue = if (focus) 1.045f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "btnScale"
    )
    val glowElevation by animateDpAsState(if (focus) 14.dp else 0.dp, tween(140), label = "btnGlow")

    Row(
        modifier
            .scale(scale)
            .shadow(
                elevation = glowElevation,
                shape = shape,
                ambientColor = tvPrimary,
                spotColor = tvPrimaryLight
            )
            .onFocusChanged {
                focus = it.isFocused
                onFocus(focus)
            }
            .clip(shape)
            .background(bg)
            .border(if (focus) 2.dp else 1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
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
 * Cineastischer Vollbild-Backdrop mit weichem 550ms-Crossfade, Ambient-Halo und mehrstufigen Scrims.
 */
@Composable
internal fun TvBackdrop(backdropUrl: String?) {
    Box(Modifier.fillMaxSize().background(tvBackground)) {
        Crossfade(
            targetState = backdropUrl,
            animationSpec = tween(550),
            label = "cinemaBackdrop"
        ) { targetUrl ->
            if (!targetUrl.isNullOrBlank()) {
                TvArtwork(targetUrl, Modifier.fillMaxSize(), wide = true)
            } else {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(Color(0xFF12233E), tvBackground)
                            )
                        )
                )
            }
        }
        // Dezenter Kairos-Ambient-Glow links oben
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to tvPrimaryDeep.copy(alpha = 0.20f),
                            0.45f to Color.Transparent
                        ),
                        radius = 780f
                    )
                )
        )
        // Horizontaler Scrim: links tiefdunkel für perfekte Lesbarkeit, rechts leuchtendes Kino-Artwork
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0.0f to tvBackground,
                        0.28f to tvBackground.copy(alpha = 0.94f),
                        0.56f to tvBackground.copy(alpha = 0.46f),
                        0.82f to tvBackground.copy(alpha = 0.14f),
                        1.0f to tvBackground.copy(alpha = 0.08f)
                    )
                )
            )
        )
        // Vertikaler Scrim: sanfte Vignette oben + sattes Fundament für die Posterreihen unten
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to tvBackground.copy(alpha = 0.32f),
                        0.22f to tvBackground.copy(alpha = 0.12f),
                        0.50f to tvBackground.copy(alpha = 0.44f),
                        0.76f to tvBackground.copy(alpha = 0.92f),
                        1.0f to tvBackground
                    )
                )
            )
        )
    }
}

@Composable
internal fun TvBrowse(
    section: TvSection,
    shelves: List<TvShelf>,
    status: String,
    visible: Boolean,
    recentSearches: List<String>,
    dnsMode: KairosDnsMode,
    traktConnected: Boolean,
    resolveLogo: suspend (MediaKind, Int) -> String?,
    onSection: (TvSection) -> Unit,
    onSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onEntry: (TvCardItem) -> Unit,
    onLoadMoreShelf: (String) -> Unit = {},
    settings: @Composable (Modifier) -> Unit
) {
    val rail = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var query by rememberSaveable { mutableStateOf("") }
    var spotlight by remember { mutableStateOf<TvCardItem?>(null) }
    var activeKey by remember { mutableStateOf<String?>(null) }
    val activeRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val displayShelves = shelves.filter { it.entries.isNotEmpty() }
    val hero = spotlight ?: displayShelves.firstOrNull()?.entries?.firstOrNull()
    val hasHero = section in setOf(TvSection.HOME, TvSection.MOVIES, TvSection.SERIES) && hero != null
    val shelvesState = rememberLazyListState()

    // ClearLogo für den aktuell fokussierten Hero-Titel (gecached)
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

    LaunchedEffect(section) {
        spotlight = null
        activeKey = null
        shelvesState.scrollToItem(0)
    }
    LaunchedEffect(visible) {
        if (visible) restoreFocus()
    }

    BoxWithConstraints(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        val heroHeight = (maxHeight * 0.45f).coerceIn(176.dp, 268.dp)
        TvBackdrop(if (hasHero) (hero?.backdropUrl ?: hero?.posterUrl) else null)

        Row(Modifier.fillMaxSize().padding(start = 82.dp)) {
            val body = Modifier.fillMaxHeight().weight(1f)
            if (section == TvSection.SETTINGS) {
                settings(body.padding(start = 24.dp, end = 34.dp, top = 26.dp).focusRequester(content))
            } else {
                Column(body.padding(top = 20.dp, start = 26.dp)) {
                    if (section == TvSection.SEARCH) {
                        SearchHeader(
                            query = query,
                            recentSearches = recentSearches,
                            rail = rail,
                            content = content,
                            onQueryChange = { query = it },
                            onSubmit = { term ->
                                query = term
                                if (term.isNotBlank()) onSearch(term.trim())
                            },
                            onClearRecent = onClearRecentSearches
                        )
                    } else if (hasHero) {
                        HeroSpotlight(
                            hero = hero!!,
                            logoUrl = activeHeroLogo,
                            heroHeight = heroHeight
                        )
                    } else {
                        Column(
                            Modifier.padding(bottom = 16.dp, end = 34.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TvLabel(section.label, 34, weight = FontWeight.Bold)
                            if (section == TvSection.LIBRARY) {
                                TvLabel(
                                    "Merkliste, Weiterschauen & Verlauf · OK für Details oder direkte Fortsetzung",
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
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                        contentPadding = PaddingValues(bottom = 32.dp)
                    ) {
                        itemsIndexed(displayShelves, key = { _, shelf -> shelf.id }) { row, shelf ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Dezenter Marken-Akzentbalken vor dem Reihentitel
                                    Box(
                                        Modifier
                                            .width(3.dp)
                                            .height(17.dp)
                                            .clip(pillShape)
                                            .background(tvProgressGradient)
                                    )
                                    TvLabel(shelf.title, 20, weight = FontWeight.Bold)
                                    TvLabel("${shelf.entries.size}", 12, color = tvSubtle)
                                }
                                LazyRow(
                                    Modifier.focusGroup(),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                    contentPadding = PaddingValues(start = 6.dp, end = 42.dp, top = 8.dp, bottom = 10.dp)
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
                                            modifier = Modifier
                                                .then(if (first) Modifier.focusRequester(content) else Modifier)
                                                .focusRequester(request)
                                                .focusProperties { if (index == 0) left = rail },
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

        // Ambient Statusleiste oben rechts (Uhrzeit, DoH-Schutz & Trakt-Status)
        if (section != TvSection.SEARCH) {
            AmbientStatusBar(
                dnsMode = dnsMode,
                traktConnected = traktConnected,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 20.dp, end = 34.dp)
            )
        }

        // Schwebende Frosted-Obsidian-Seitenleiste
        ArcticRail(
            section = section,
            rail = rail,
            modifier = Modifier.align(Alignment.CenterStart),
            focusContent = { activeRequesters[activeKey]?.tryFocus() == true || content.tryFocus() },
            onSection = onSection
        )
    }
}

@Composable
private fun AmbientStatusBar(
    dnsMode: KairosDnsMode,
    traktConnected: Boolean,
    modifier: Modifier = Modifier
) {
    val clock = rememberLiveClock()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (traktConnected) {
            TvGlassPill(
                text = "Trakt",
                symbol = TvSymbol.CHECK,
                symbolColor = tvSuccess,
                textColor = tvMuted
            )
        }
        if (dnsMode != KairosDnsMode.SYSTEM) {
            val shortDns = when (dnsMode) {
                KairosDnsMode.CLOUDFLARE -> "DoH 1.1.1.1"
                KairosDnsMode.QUAD9 -> "DoH 9.9.9.9"
                KairosDnsMode.GOOGLE -> "DoH 8.8.8.8"
                KairosDnsMode.SYSTEM -> "System"
            }
            TvGlassPill(
                text = shortDns,
                symbol = TvSymbol.SHIELD,
                symbolColor = tvPrimaryLight,
                textColor = tvMuted
            )
        }
        TvGlassPill(
            text = clock,
            symbol = TvSymbol.CLOCK,
            symbolColor = tvSubtle,
            textColor = tvText
        )
    }
}

@Composable
private fun HeroSpotlight(
    hero: TvCardItem,
    logoUrl: String?,
    heroHeight: Dp
) {
    Column(
        Modifier
            .fillMaxWidth()
            .height(heroHeight)
            .padding(end = 180.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        // Filmlogo oder Display-Titel mit sanftem Übergang
        Crossfade(
            targetState = Triple(hero.key, hero.title, logoUrl),
            animationSpec = tween(320),
            label = "heroTitleCrossfade"
        ) { (_, title, logo) ->
            TvTitleOrLogo(
                title = title,
                logoUrl = logo,
                maxLogoWidth = 370.dp,
                maxLogoHeight = 88.dp,
                fallbackSize = 42,
                maxTitleWidth = 600.dp
            )
        }

        Spacer(Modifier.height(10.dp))

        // Metadaten-Pill-Leiste
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TvGlassPill(
                text = if (hero.kind == MediaKind.SERIES) "SERIE" else "FILM",
                accent = true,
                textColor = tvPrimaryLight
            )
            if (hero.voteAverage >= 0.5) {
                TvGlassPill(
                    text = String.format(Locale.GERMAN, "%.1f", hero.voteAverage),
                    symbol = TvSymbol.STAR,
                    symbolColor = tvWarning,
                    textColor = tvText
                )
            }
            if (hero.year.isNotBlank()) {
                TvGlassPill(text = hero.year, textColor = tvMuted)
            }
            hero.genres.take(2).forEach { genre ->
                TvGlassPill(text = genre, textColor = tvMuted)
            }
            if (hero.progress != null && hero.progress > 0.02f) {
                val pct = (hero.progress * 100).toInt().coerceIn(1, 99)
                TvGlassPill(
                    text = "Fortsetzen · $pct %",
                    symbol = TvSymbol.PLAY,
                    symbolColor = tvPrimaryLight,
                    accent = true
                )
            } else if (hero.subtitle != null && hero.subtitle.isNotBlank() && hero.subtitle != hero.year) {
                TvLabel(hero.subtitle, 13, color = tvMuted, modifier = Modifier.padding(start = 4.dp))
            }
        }

        if (hero.overview.isNotBlank()) {
            TvLabel(
                text = hero.overview,
                size = 15,
                modifier = Modifier.widthIn(max = 570.dp).padding(top = 10.dp),
                color = tvMuted,
                lines = 2
            )
        }
    }
}

@Composable
private fun SearchHeader(
    query: String,
    recentSearches: List<String>,
    rail: FocusRequester,
    content: FocusRequester,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onClearRecent: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().padding(end = 34.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TvLabel("Suche", 32, weight = FontWeight.Bold)
        var focus by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(12.dp)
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
                    .focusProperties { left = rail }
                    .onFocusChanged { focus = it.isFocused }
                    .clip(shape)
                    .background(tvSurfaceGlass)
                    .border(if (focus) 2.dp else 1.dp, if (focus) tvPrimaryLight else tvBorder, shape)
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                singleLine = true,
                textStyle = TextStyle(color = tvText, fontSize = 17.sp, fontFamily = ArcticTypeface),
                cursorBrush = SolidColor(tvPrimaryLight),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit(query) }),
                decorationBox = { input ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ArcticIcon(TvSymbol.SEARCH, color = if (focus) tvPrimaryLight else tvSubtle, size = 16)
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
                        modifier = Modifier.focusProperties { if (idx == 0) left = rail },
                        symbol = TvSymbol.HISTORY,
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
    focusContent: () -> Boolean,
    onSection: (TvSection) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val railWidth by animateDpAsState(
        targetValue = if (expanded) 226.dp else 82.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "railWidth"
    )
    Row(
        modifier
            .width(railWidth)
            .fillMaxHeight()
            .onFocusChanged { expanded = it.hasFocus }
            .focusGroup()
            .background(
                Brush.horizontalGradient(
                    listOf(
                        tvBackground,
                        tvBackground.copy(alpha = 0.97f),
                        if (expanded) tvSurface.copy(alpha = 0.94f) else tvBackground.copy(alpha = 0.28f)
                    )
                )
            )
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 15.dp, end = 12.dp, top = 24.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Marken-Header mit facettiertem Play-Logo
            Row(
                Modifier
                    .height(48.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(tvPrimary.copy(alpha = 0.14f))
                        .border(1.dp, tvPrimary.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_kairos_logo),
                        contentDescription = "Kairos",
                        modifier = Modifier.size(24.dp)
                    )
                }
                if (expanded) {
                    Column {
                        TvLabel("KAIROS", 21, weight = FontWeight.Bold, color = tvText)
                        TvLabel("PREMIUM TV", 10, color = tvPrimaryLight, weight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            TvSection.entries.forEach { destination ->
                val selected = section == destination
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(12.dp)
                val color = when {
                    focused -> tvOnPlay
                    selected -> tvPrimaryLight
                    else -> tvMuted
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .then(if (selected) Modifier.focusRequester(rail) else Modifier)
                        .onFocusChanged { focused = it.isFocused }
                        .onPreviewKeyEvent {
                            if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) focusContent()
                            else false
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
                                selected -> tvPrimary.copy(alpha = 0.50f)
                                else -> Color.Transparent
                            },
                            shape = shape
                        )
                        .semantics { contentDescription = destination.label }
                        .clickable(role = Role.Button) { onSection(destination) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Aktiver vertikaler Leuchtindikator links
                    Box(
                        Modifier
                            .padding(start = 3.dp)
                            .width(3.dp)
                            .height(if (selected || focused) 22.dp else 0.dp)
                            .clip(pillShape)
                            .background(if (focused) tvPrimaryDeep else tvPrimaryLight)
                    )
                    Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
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

            Spacer(Modifier.weight(1f))
            if (expanded) {
                TvLabel(
                    text = "v${BuildConfig.VERSION_NAME}",
                    size = 11,
                    color = tvSubtle,
                    modifier = Modifier.padding(start = 12.dp)
                )
            }
        }
        // Feine Glaskante rechts bei geöffneter Seitenleiste
        if (expanded) {
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(tvBorder.copy(alpha = 0.65f))
            )
        }
    }
}

@Composable
internal fun EntryTile(
    entry: TvCardItem,
    wide: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit = {},
    onClick: () -> Unit
) {
    var focus by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focus) 1.07f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "tileScale"
    )
    val glow by animateDpAsState(if (focus) 18.dp else 0.dp, tween(150), label = "tileGlow")
    val shape = if (wide) wideTileShape else tileShape
    val image = if (wide) entry.backdropUrl ?: entry.posterUrl else entry.posterUrl ?: entry.backdropUrl
    val width = if (wide) 256.dp else 132.dp
    val height = if (wide) 144.dp else 198.dp

    Column(
        modifier
            .width(width)
            .onFocusChanged {
                focus = it.isFocused
                if (focus) onFocused()
            }
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(7.dp)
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
                    size = 26
                )
            } else {
                TvArtwork(image, Modifier.fillMaxSize(), wide = wide)
            }

            if (wide) {
                // Kino-Scrim + Play-Badge + In-Card-Metadaten auf 16:9-Karten (Weiterschauen / Episoden)
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.42f to Color.Transparent,
                                    1.0f to tvBackground.copy(alpha = 0.94f)
                                )
                            )
                        )
                )
                // Gläserner Play-Kreis oben rechts
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (focus) tvPlayFill else tvSurfaceGlass)
                        .border(1.dp, if (focus) tvPrimaryLight else tvBorderLight, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    ArcticIcon(
                        TvSymbol.PLAY,
                        color = if (focus) tvOnPlay else tvText,
                        size = 11
                    )
                }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    TvLabel(
                        text = entry.title,
                        size = 14,
                        color = tvText,
                        weight = FontWeight.Bold
                    )
                    entry.subtitle?.takeIf(String::isNotBlank)?.let {
                        TvLabel(it, 11, color = tvPrimaryLight, weight = FontWeight.Medium)
                    }
                }
            } else {
                // Dezente untere Schattenkante + Rating-Pill oben rechts auf 2:3-Postern
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, tvBackground.copy(alpha = 0.58f))
                            )
                        )
                )
                if (entry.voteAverage >= 0.5) {
                    Row(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(tvBackground.copy(alpha = 0.82f))
                            .border(0.8.dp, tvBorder, RoundedCornerShape(7.dp))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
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
            }

            // Gesehen-Haken oben links
            if (entry.seen) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(tvSuccess),
                    contentAlignment = Alignment.Center
                ) {
                    ArcticIcon(TvSymbol.CHECK, color = tvOnPlay, size = 11)
                }
            }

            // Leuchtender Fortschrittsbalken am unteren Rand
            entry.progress?.takeIf { it > 0.01f }?.let { progress ->
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(tvBackground.copy(alpha = 0.85f))
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .background(tvProgressGradient)
                    )
                }
            }

            // Doppel-Fokusrahmen (weißer Innenrahmen bei Fokus, feine Glaskontur sonst)
            Box(
                Modifier
                    .fillMaxSize()
                    .border(
                        width = if (focus) 2.5.dp else 1.dp,
                        color = if (focus) tvPlayFill else tvBorder.copy(alpha = 0.42f),
                        shape = shape
                    )
            )
        }

        // Bei 2:3-Postern stehen Titel + Jahr unter der Karte (bei 16:9 bereits im Artwork integriert)
        if (!wide) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                TvLabel(
                    text = entry.title,
                    size = 13,
                    color = if (focus) tvText else tvMuted,
                    weight = if (focus) FontWeight.Bold else FontWeight.Medium
                )
                entry.subtitle?.takeIf(String::isNotBlank)?.let {
                    TvLabel(it, 11, color = if (focus) tvPrimaryLight else tvSubtle)
                }
            }
        }
    }
}

@Composable
internal fun TvSetupScreen(
    onValidateAndSave: suspend (String) -> Boolean
) {
    val scope = rememberCoroutineScope()
    val inputFocus = remember { FocusRequester() }
    var token by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var inputFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        inputFocus.tryFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF142848), tvBackground)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 660.dp)
                .fillMaxWidth(0.78f)
                .shadow(24.dp, RoundedCornerShape(22.dp), ambientColor = tvPrimary, spotColor = tvPrimaryDeep)
                .clip(RoundedCornerShape(22.dp))
                .background(tvSurface.copy(alpha = 0.96f))
                .border(1.dp, tvBorder, RoundedCornerShape(22.dp))
                .padding(34.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(tvPrimary.copy(alpha = 0.16f))
                        .border(1.dp, tvPrimary.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_kairos_logo),
                        contentDescription = "Kairos",
                        modifier = Modifier.size(34.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    TvLabel("Willkommen bei Kairos TV", 30, weight = FontWeight.Bold)
                    TvLabel("Deine Streaming-Welt. Ohne Grenzen.", 14, color = tvPrimaryLight, weight = FontWeight.Medium)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvGlassPill("1. TMDB API-Token", accent = true)
                TvGlassPill("2. Lokal verschlüsselt")
                TvGlassPill("3. Direkt streamen")
            }

            TvLabel(
                "Gib einmalig deinen kostenlosen TMDB API Read Access Token (v4) oder v3 API-Key ein. Der Token verlässt dieses Gerät nie.",
                size = 15,
                color = tvMuted,
                lines = 3
            )

            val fieldShape = RoundedCornerShape(12.dp)
            BasicTextField(
                value = token,
                onValueChange = {
                    token = it
                    error = ""
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(inputFocus)
                    .onFocusChanged { inputFocused = it.isFocused }
                    .clip(fieldShape)
                    .background(tvBackground)
                    .border(if (inputFocused) 2.dp else 1.dp, if (inputFocused) tvPrimaryLight else tvBorder, fieldShape)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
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
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvButton(
                    text = if (checking) "Token wird geprüft …" else "Token prüfen & starten",
                    primary = true,
                    symbol = TvSymbol.CHECK,
                    enabled = !checking
                ) {
                    val cleaned = token.trim()
                    if (cleaned.isBlank()) {
                        error = "Bitte gib deinen TMDB-Token ein."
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
