@file:OptIn(
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package de.kairos.tv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.kairos.shared.catalog.TmdbClient
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.model.TvUiStyle
import de.kairos.shared.storage.KairosPreferences
import de.kairos.shared.storage.KairosSettingsSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val DEFAULT_TV_SPEEDS = listOf(0.75f, 0.95f, 1.0f, 1.25f, 1.5f)

private data class SettingsThemePalette(
    val cardBg: Color,
    val cardBorder: Color,
    val cardRadius: Dp,
    val tileBg: Color,
    val tileSelectedBg: Color,
    val tileSelectedBorder: Color,
    val tileFocusBorder: Color,
    val accentText: Color,
    val pillButtons: Boolean
)

private fun settingsPaletteFor(style: TvUiStyle): SettingsThemePalette = when (style) {
    TvUiStyle.CLASSIC -> SettingsThemePalette(
        cardBg = tvSurfaceGlass,
        cardBorder = tvBorder,
        cardRadius = 16.dp,
        tileBg = tvSurfaceGlass,
        tileSelectedBg = tvPrimary.copy(alpha = 0.22f),
        tileSelectedBorder = tvPrimary.copy(alpha = 0.65f),
        tileFocusBorder = tvPrimaryLight,
        accentText = tvPrimaryLight,
        pillButtons = false
    )
    TvUiStyle.SPOTLIGHT_EXPAND -> SettingsThemePalette(
        cardBg = Color(0xFF111824).copy(alpha = 0.90f),
        cardBorder = Color.White.copy(alpha = 0.11f),
        cardRadius = 14.dp,
        tileBg = Color.White.copy(alpha = 0.04f),
        tileSelectedBg = Color.White.copy(alpha = 0.15f),
        tileSelectedBorder = Color.White.copy(alpha = 0.40f),
        tileFocusBorder = Color.White,
        accentText = Color.White,
        pillButtons = true
    )
    TvUiStyle.CINEMA_CARD -> SettingsThemePalette(
        cardBg = Color(0xFF141C2B).copy(alpha = 0.92f),
        cardBorder = tvPrimary.copy(alpha = 0.26f),
        cardRadius = 20.dp,
        tileBg = Color(0xFF121A28).copy(alpha = 0.85f),
        tileSelectedBg = tvPrimary.copy(alpha = 0.20f),
        tileSelectedBorder = tvPrimaryLight.copy(alpha = 0.55f),
        tileFocusBorder = Color.White,
        accentText = tvPrimaryLight,
        pillButtons = true
    )
    TvUiStyle.HORIZON -> SettingsThemePalette(
        cardBg = Color.White.copy(alpha = 0.055f),
        cardBorder = Color.White.copy(alpha = 0.12f),
        cardRadius = 16.dp,
        tileBg = Color.Transparent,
        tileSelectedBg = Color.White.copy(alpha = 0.12f),
        tileSelectedBorder = tvPrimaryLight.copy(alpha = 0.55f),
        tileFocusBorder = tvPrimaryLight,
        accentText = tvPrimaryLight,
        pillButtons = true
    )
}

private enum class SettingsTab(val title: String, val symbol: TvSymbol) {
    DESIGN("Design & Layout", TvSymbol.SLIDERS),
    PLAYBACK("Wiedergabe", TvSymbol.PLAY),
    HOME("Startseite", TvSymbol.HOME),
    NETWORK("Netzwerk & DNS", TvSymbol.SHIELD),
    ACCOUNTS("Konten & Katalog", TvSymbol.USER),
    PROVIDERS("xStream-Anbieter", TvSymbol.SOURCES),
    UPDATES("Updates & Info", TvSymbol.DOWNLOAD),
}

/**
 * Stil-adaptive 2-Spalten-Einstellungen (vollständig scrollbar & D-Pad-erreichbar).
 */
@Composable
internal fun MainActivity.TvPreferences(
    modifier: Modifier,
    entryFocus: FocusRequester,
    navBackFocus: FocusRequester,
    isTopNav: Boolean,
    sync: AndroidSyncRepository,
    prefs: KairosPreferences,
    settings: KairosSettingsSnapshot,
    tmdb: TmdbClient,
    providers: List<ProviderDescriptor>,
    tokenRefreshKey: Int = 0,
    onOpenQrSetup: () -> Unit,
    onCatalogInvalidated: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val connected by sync.traktConnected.collectAsState()
    var activeTab by remember { mutableStateOf(SettingsTab.DESIGN) }
    var updateInProgress by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var hasGhToken by remember { mutableStateOf(hasUpdateToken()) }
    var rightPaneHasFocus by remember { mutableStateOf(false) }

    val palette = remember(settings.tvUiStyle) { settingsPaletteFor(settings.tvUiStyle) }
    val tabFocusRequesters = remember { SettingsTab.entries.associateWith { FocusRequester() } }
    val rightPaneFocus = remember { FocusRequester() }
    val categoryListState = rememberLazyListState()
    val detailListState = rememberLazyListState()
    val activeTabFocus = tabFocusRequesters.getValue(activeTab)

    LaunchedEffect(activeTab) {
        detailListState.scrollToItem(0)
        categoryListState.animateScrollToItem(SettingsTab.entries.indexOf(activeTab).coerceAtLeast(0))
    }

    LaunchedEffect(tokenRefreshKey) {
        hasGhToken = hasUpdateToken()
    }

    // Zurück in den Untereinstellungen springt nahtlos zurück auf die aktive Kategorie links
    BackHandler(enabled = rightPaneHasFocus) {
        activeTabFocus.tryFocus()
    }

    fun Modifier.detailEntry(isFirst: Boolean = false, isLeftEdge: Boolean = true): Modifier = this
        .then(if (isFirst) Modifier.focusRequester(rightPaneFocus) else Modifier)
        .focusProperties {
            if (isLeftEdge) left = activeTabFocus
            if (isFirst) up = if (isTopNav) navBackFocus else FocusRequester.Cancel
        }

    val enabledProvidersCount = providers.count { it.id !in settings.disabledProviderIds }
    val visibleCategoriesCount = settings.homeSectionOrder.count { it !in settings.hiddenHomeSections }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TvLabel("Einstellungen", 30, weight = FontWeight.Bold)
                TvLabel(
                    "Kairos TV v${BuildConfig.VERSION_NAME} · ${settings.tvUiStyle.displayTitle()}",
                    13,
                    color = palette.accentText,
                    weight = FontWeight.Medium
                )
            }
            if (notice.isNotBlank()) {
                Box(
                    Modifier
                        .widthIn(max = 520.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(tvPrimary.copy(alpha = 0.18f))
                        .border(1.dp, tvPrimary.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                ) {
                    TvLabel(notice, 13, color = tvPrimaryLight, lines = 2, weight = FontWeight.Medium)
                }
            }
        }

        Row(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Linke Kategorie-Spalte: scrollbar (LazyColumn), damit alle 7 Kategorien jederzeit anwählbar sind
            val tabs = SettingsTab.entries
            LazyColumn(
                state = categoryListState,
                modifier = Modifier
                    .width(264.dp)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                itemsIndexed(tabs, key = { _, t -> t.name }) { idx, tab ->
                    val subtitle = when (tab) {
                        SettingsTab.DESIGN -> settings.tvUiStyle.displayTitle()
                        SettingsTab.PLAYBACK -> buildList {
                            add("Tempo ${formatSpeedLabel(settings.playbackSpeed)}")
                            if (settings.nightMode) add("Nachtmodus")
                        }.joinToString(" · ")
                        SettingsTab.HOME -> "$visibleCategoriesCount / ${settings.homeSectionOrder.size} sichtbar"
                        SettingsTab.NETWORK -> settings.dnsMode.label.substringBefore(" (")
                        SettingsTab.ACCOUNTS -> if (connected) "Trakt aktiv · TMDB" else "Nur lokal · TMDB"
                        SettingsTab.PROVIDERS -> "$enabledProvidersCount / ${providers.size} aktiv"
                        SettingsTab.UPDATES -> "v${BuildConfig.VERSION_NAME}"
                    }
                    val tabRequester = tabFocusRequesters.getValue(tab)
                    SettingsCategoryTile(
                        tab = tab,
                        subtitle = subtitle,
                        selected = activeTab == tab,
                        palette = palette,
                        modifier = Modifier
                            .then(if (activeTab == tab) Modifier.focusRequester(entryFocus) else Modifier)
                            .focusRequester(tabRequester)
                            .focusProperties {
                                left = if (!isTopNav) navBackFocus else FocusRequester.Cancel
                                right = rightPaneFocus
                                if (idx == 0) {
                                    up = if (isTopNav) navBackFocus else FocusRequester.Cancel
                                }
                                if (idx == tabs.lastIndex) {
                                    down = FocusRequester.Cancel
                                }
                            },
                        onSelect = { activeTab = tab },
                        onEnterDetail = {
                            activeTab = tab
                            rightPaneFocus.tryFocus()
                        }
                    )
                }
            }

            // Rechte Detail-Spalte
            LazyColumn(
                state = detailListState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { rightPaneHasFocus = it.hasFocus },
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (activeTab) {
                    SettingsTab.DESIGN -> {
                        item("design_head") {
                            SettingsCard(
                                "TV-OBERFLÄCHENSTIL WÄHLEN",
                                "Wechsle jederzeit live zwischen 4 kompletten TV-Layouts – inkl. passendem Einstellungs-Look & ClearLogo-Bannern.",
                                palette = palette
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    TvUiStyle.entries.chunked(2).forEachIndexed { rowIdx, pair ->
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            pair.forEachIndexed { colIdx, style ->
                                                ThemeStylePreviewCard(
                                                    style = style,
                                                    selected = settings.tvUiStyle == style,
                                                    palette = palette,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .detailEntry(
                                                            isFirst = rowIdx == 0 && colIdx == 0,
                                                            isLeftEdge = colIdx == 0
                                                        ),
                                                    onClick = {
                                                        prefs.setTvUiStyle(style)
                                                        notice = "TV-Design auf „${style.displayTitle()}“ umgestellt."
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsTab.PLAYBACK -> {
                        item("pb_behavior") {
                            SettingsCard(
                                "WIEDERGABE-VERHALTEN",
                                "Steuere Autoplay für die nächste Folge (inkl. automatischem Staffelwechsel) und ob vor dem Start direkt gespielt oder die Quellenliste geöffnet wird.",
                                palette = palette
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TvButton(
                                        text = if (settings.autoPlayNext) "Autoplay nächste Folge · Ein" else "Autoplay nächste Folge · Aus",
                                        modifier = Modifier.detailEntry(isFirst = true, isLeftEdge = true),
                                        selected = settings.autoPlayNext,
                                        pill = palette.pillButtons,
                                        symbol = TvSymbol.NEXT
                                    ) {
                                        prefs.setAutoPlayNext(!settings.autoPlayNext)
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TvButton(
                                        text = "Direkt starten (empfohlen)",
                                        modifier = Modifier.detailEntry(isLeftEdge = true),
                                        selected = settings.sourceSelectionMode == SourceSelectionMode.AUTO_PLAY,
                                        pill = palette.pillButtons,
                                        symbol = TvSymbol.PLAY
                                    ) {
                                        prefs.setSourceSelectionMode(SourceSelectionMode.AUTO_PLAY)
                                    }
                                    TvButton(
                                        text = "Immer zuerst Quelle wählen",
                                        selected = settings.sourceSelectionMode == SourceSelectionMode.ALWAYS_ASK,
                                        pill = palette.pillButtons,
                                        symbol = TvSymbol.SOURCES
                                    ) {
                                        prefs.setSourceSelectionMode(SourceSelectionMode.ALWAYS_ASK)
                                    }
                                }
                            }
                        }
                        item("pb_nightmode") {
                            SettingsCard(
                                "NACHTMODUS",
                                "Hebt leise Dialoge gezielt an und dämpft laute Effekte, Explosionen sowie tiefe Bässe für entspanntes Schauen am Abend – jederzeit auch direkt im Player über das Mond-Symbol umschaltbar.",
                                palette = palette
                            ) {
                                TvButton(
                                    text = if (settings.nightMode) "Nachtmodus · Ein" else "Nachtmodus · Aus",
                                    modifier = Modifier.detailEntry(isLeftEdge = true),
                                    selected = settings.nightMode,
                                    pill = palette.pillButtons,
                                    symbol = TvSymbol.MOON
                                ) {
                                    val next = !settings.nightMode
                                    prefs.setNightMode(next)
                                    notice = if (next) "Nachtmodus aktiviert." else "Nachtmodus deaktiviert."
                                }
                            }
                        }
                        item("pb_speed") {
                            SettingsCard(
                                "STANDARD-GESCHWINDIGKEIT",
                                "Legt das Standard-Wiedergabetempo fest (jederzeit auch live im Player-OSD über das Tempo-Symbol änderbar).",
                                palette = palette
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DEFAULT_TV_SPEEDS.forEachIndexed { idx, speed ->
                                        val active = kotlin.math.abs(settings.playbackSpeed - speed) < 0.01f
                                        TvButton(
                                            text = formatSpeedLabel(speed),
                                            modifier = if (idx == 0) Modifier.detailEntry(isLeftEdge = true) else Modifier,
                                            selected = active,
                                            pill = palette.pillButtons,
                                            onClick = { prefs.setPlaybackSpeed(speed) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SettingsTab.HOME -> {
                        item("home_head") {
                            SettingsCard(
                                "STARTSEITE-KATEGORIEN",
                                "$visibleCategoriesCount von ${settings.homeSectionOrder.size} Kategorien aktiv. Blende Reihen ein/aus oder ändere ihre Reihenfolge.",
                                palette = palette
                            ) {
                                TvButton(
                                    text = "Standard-Reihenfolge wiederherstellen",
                                    modifier = Modifier.detailEntry(isFirst = true, isLeftEdge = true),
                                    pill = palette.pillButtons,
                                    symbol = TvSymbol.REPLAY
                                ) {
                                    prefs.resetHomeSections()
                                    notice = "Startseite-Kategorien zurückgesetzt."
                                }
                            }
                        }
                        itemsIndexed(settings.homeSectionOrder, key = { _, id -> "cat:${id.name}" }) { index, sectionId ->
                            val isVisible = sectionId !in settings.hiddenHomeSections
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(palette.cardRadius))
                                    .background(palette.cardBg)
                                    .border(1.dp, palette.cardBorder, RoundedCornerShape(palette.cardRadius))
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                TvLabel(
                                    text = "${index + 1}. ${sectionId.tvLabel()}",
                                    size = 15,
                                    modifier = Modifier.weight(1f),
                                    color = if (isVisible) tvText else tvSubtle,
                                    weight = if (isVisible) FontWeight.Bold else FontWeight.Normal
                                )
                                TvButton(
                                    text = if (isVisible) "Sichtbar" else "Aus",
                                    modifier = Modifier.detailEntry(isLeftEdge = true),
                                    selected = isVisible,
                                    pill = palette.pillButtons,
                                    symbol = if (isVisible) TvSymbol.EYE else TvSymbol.EYE_SLASH
                                ) {
                                    prefs.setHomeSectionVisible(sectionId, !isVisible)
                                }
                                TvButton(
                                    text = "Hoch",
                                    pill = palette.pillButtons,
                                    symbol = TvSymbol.ARROW_UP,
                                    enabled = index > 0
                                ) {
                                    prefs.moveHomeSection(sectionId, -1)
                                }
                                TvButton(
                                    text = "Runter",
                                    pill = palette.pillButtons,
                                    symbol = TvSymbol.ARROW_DOWN,
                                    enabled = index < settings.homeSectionOrder.lastIndex
                                ) {
                                    prefs.moveHomeSection(sectionId, +1)
                                }
                            }
                        }
                    }

                    SettingsTab.NETWORK -> {
                        item("net_dns") {
                            SettingsCard(
                                "VERSCHLÜSSELTES DNS (DNS-OVER-HTTPS)",
                                "Löst xStream-Anbieter und Video-CDNs über verschlüsseltes DoH direkt in der App auf – umgeht typische Provider-DNS-Sperren ohne Router-Eingriff.",
                                palette = palette
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KairosDnsMode.entries.forEachIndexed { idx, mode ->
                                        val active = settings.dnsMode == mode
                                        TvButton(
                                            text = if (active) "${mode.label} · Aktiv" else mode.label,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .detailEntry(isFirst = idx == 0, isLeftEdge = true),
                                            selected = active,
                                            pill = palette.pillButtons,
                                            symbol = if (active) TvSymbol.SHIELD else TvSymbol.SLIDERS
                                        ) {
                                            prefs.setDnsMode(mode)
                                            notice = "DNS-Resolver umgestellt auf ${mode.label}."
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SettingsTab.ACCOUNTS -> {
                        item("acc_qr_setup") {
                            SettingsCard(
                                "PER SMARTPHONE EINRICHTEN (QR-CODE / WLAN)",
                                "Sende TMDB-Token, Trakt Client-ID/Secret, GitHub-Token, Update-Branch und DNS bequem über den Smartphone-Browser im selben WLAN direkt ans TV.",
                                palette = palette
                            ) {
                                TvButton(
                                    text = "QR-Code öffnen",
                                    modifier = Modifier.detailEntry(isFirst = true, isLeftEdge = true),
                                    primary = true,
                                    pill = palette.pillButtons,
                                    symbol = TvSymbol.SLIDERS,
                                    onClick = onOpenQrSetup
                                )
                            }
                        }
                        item("acc_trakt") {
                            SettingsCard(
                                "TRAKT-SYNCHRONISATION",
                                if (connected) "Verbunden · Merkliste und Wiedergabefortschritt werden mit deinem Trakt-Konto abgeglichen."
                                else "Verbinde deine eigene Trakt-Anwendung (Client-ID & Client-Secret), um Merkliste & Verlauf zwischen Handy und TV zu synchronisieren.",
                                palette = palette
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TvButton(
                                        text = if (connected) "Jetzt synchronisieren" else "Trakt verbinden",
                                        modifier = Modifier.detailEntry(isLeftEdge = true),
                                        primary = !connected,
                                        selected = connected,
                                        pill = palette.pillButtons,
                                        symbol = TvSymbol.REFRESH
                                    ) {
                                        if (connecting) return@TvButton
                                        if (connected) {
                                            scope.launch {
                                                connecting = true
                                                try {
                                                    sync.refreshTrakt()
                                                    notice = "Trakt erfolgreich aktualisiert."
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    notice = e.message?.takeIf(String::isNotBlank)
                                                        ?: "Trakt ist derzeit nicht erreichbar."
                                                } finally {
                                                    connecting = false
                                                }
                                            }
                                        } else {
                                            promptForTraktCredentials { clientId, clientSecret ->
                                                if (clientId.isNotBlank()) scope.launch {
                                                    connecting = true
                                                    try {
                                                        val code = sync.beginTrakt(clientId, clientSecret)
                                                        val dialog = AlertDialog.Builder(this@TvPreferences)
                                                            .setTitle("Trakt verbinden")
                                                            .setMessage(
                                                                "1. Öffne am Handy oder PC:\n${code.verificationUrl}\n\n" +
                                                                    "2. Gib diesen Code ein:\n${code.userCode}\n\n" +
                                                                    "Dieser Dialog schließt sich automatisch nach Bestätigung."
                                                            )
                                                            .setNegativeButton("Abbrechen", null)
                                                            .create()
                                                        val job = coroutineContext[kotlinx.coroutines.Job]
                                                        dialog.setOnCancelListener { job?.cancel() }
                                                        dialog.setOnDismissListener { job?.cancel() }
                                                        dialog.show()
                                                        try {
                                                            sync.connectTrakt(clientId, code)
                                                            sync.refreshTrakt()
                                                            notice = "Trakt erfolgreich verbunden und synchronisiert."
                                                        } finally {
                                                            dialog.setOnDismissListener(null)
                                                            dialog.dismiss()
                                                        }
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (e: Exception) {
                                                        notice = e.message?.takeIf(String::isNotBlank)
                                                            ?: "Trakt konnte nicht verbunden werden. Client-ID, Client-Secret und Netzwerk prüfen."
                                                    } finally {
                                                        connecting = false
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (connected) {
                                        TvButton("Trakt trennen", pill = palette.pillButtons, symbol = TvSymbol.CLOSE) {
                                            scope.launch {
                                                sync.disconnectTrakt()
                                                notice = "Trakt-Verbindung getrennt."
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item("acc_tmdb") {
                            SettingsCard(
                                "THE MOVIE DATABASE (TMDB)",
                                if (settings.hasCustomTmdbToken) "Eigener TMDB-Token verschlüsselt gespeichert."
                                else if (settings.hasEffectiveTmdbToken) "Mitgelieferter TMDB-Token aktiv."
                                else "TMDB liefert deutsche Titel, Beschreibungen, Filmlogos, Staffeln & Empfehlungen.",
                                palette = palette
                            ) {
                                TvButton(
                                    text = if (settings.hasCustomTmdbToken) "TMDB-Token ändern" else "TMDB-Token eintragen",
                                    modifier = Modifier.detailEntry(isLeftEdge = true),
                                    selected = settings.hasEffectiveTmdbToken,
                                    pill = palette.pillButtons,
                                    symbol = TvSymbol.CHECK
                                ) {
                                    promptForValue(
                                        title = "TMDB API-Token",
                                        message = "TMDB API Read Access Token (v4) oder 32-stelligen v3 API-Key eingeben. Leeres Feld entfernt den eigenen Token.",
                                        secret = true
                                    ) { candidate ->
                                        scope.launch {
                                            if (candidate.isBlank()) {
                                                prefs.clearTmdbToken()
                                                tmdb.clearCache()
                                                onCatalogInvalidated()
                                                notice = "Eigener TMDB-Token entfernt."
                                            } else {
                                                notice = "TMDB-Token wird geprüft …"
                                                val valid = tmdb.validateToken(candidate)
                                                if (valid) {
                                                    prefs.saveTmdbToken(candidate)
                                                    tmdb.clearCache()
                                                    onCatalogInvalidated()
                                                    notice = "TMDB-Token geprüft und verschlüsselt gespeichert."
                                                } else {
                                                    notice = "TMDB-Token ungültig oder TMDB nicht erreichbar."
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val loginProviders = providers.filter { it.supportsAccountLogin }
                        if (loginProviders.isNotEmpty()) {
                            item("acc_provider_logins") {
                                SettingsCard(
                                    "ANBIETER-LOGINS",
                                    "Hinterlege Zugangsdaten für Anbieter, die geschützte Links oder einen Account-Login erfordern (verschlüsselt gespeichert).",
                                    palette = palette
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        loginProviders.forEach { provider ->
                                            val savedEmail = settings.providerAccountEmails[provider.id]
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(tvBackground.copy(alpha = 0.55f))
                                                    .border(1.dp, palette.cardBorder, RoundedCornerShape(12.dp))
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(
                                                    Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    TvLabel(provider.name, 15, weight = FontWeight.Bold)
                                                    TvLabel(
                                                        savedEmail ?: "Kein Konto hinterlegt",
                                                        12,
                                                        color = if (savedEmail != null) tvSuccess else tvSubtle
                                                    )
                                                }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    TvButton(
                                                        text = if (savedEmail != null) "Ändern" else "Anmelden",
                                                        modifier = Modifier.detailEntry(isLeftEdge = true),
                                                        selected = savedEmail != null,
                                                        pill = palette.pillButtons,
                                                        symbol = TvSymbol.USER
                                                    ) {
                                                        promptForProviderAccount(
                                                            providerName = provider.name,
                                                            initialEmail = savedEmail.orEmpty()
                                                        ) { email, password ->
                                                            if (email.isBlank() || password.isBlank()) {
                                                                notice = "Bitte E-Mail und Passwort für ${provider.name} eingeben."
                                                                return@promptForProviderAccount
                                                            }
                                                            scope.launch {
                                                                notice = "${provider.name}-Login wird geprüft …"
                                                                prefs.saveProviderAccount(provider.id, email, password)
                                                                val res = KairosProviderAccounts.verifyLogin(
                                                                    provider.id,
                                                                    ProviderCredentials(email, password)
                                                                )
                                                                notice = res.fold(
                                                                    onSuccess = { "${provider.name}-Login geprüft und verschlüsselt gespeichert." },
                                                                    onFailure = { err ->
                                                                        "${provider.name}-Zugangsdaten gespeichert (${err.message ?: "Prüfung fehlgeschlagen"})."
                                                                    }
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (savedEmail != null) {
                                                        TvButton("Entfernen", pill = palette.pillButtons, symbol = TvSymbol.CLOSE) {
                                                            prefs.clearProviderAccount(provider.id)
                                                            notice = "${provider.name}-Zugangsdaten entfernt."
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

                    SettingsTab.PROVIDERS -> {
                        item("prov_head") {
                            SettingsCard(
                                "CLIENTSEITIGE XSTREAM-ANBIETER",
                                "$enabledProvidersCount von ${providers.size} Anbietern aktiv. Deaktiviere langsame oder unerwünschte Quellen.",
                                palette = palette
                            ) {}
                        }
                        itemsIndexed(providers, key = { _, p -> "prov:${p.id}" }) { index, provider ->
                            val enabled = provider.id !in settings.disabledProviderIds
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(palette.cardRadius))
                                    .background(palette.cardBg)
                                    .border(1.dp, palette.cardBorder, RoundedCornerShape(palette.cardRadius))
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    TvLabel(
                                        provider.name,
                                        15,
                                        color = if (enabled) tvText else tvSubtle,
                                        weight = FontWeight.Bold
                                    )
                                    TvLabel(
                                        if (provider.hasSeries) "Filme & Serien" else "Nur Filme",
                                        12,
                                        color = tvSubtle
                                    )
                                }
                                TvButton(
                                    text = if (enabled) "Aktiv" else "Deaktiviert",
                                    modifier = Modifier.detailEntry(isFirst = index == 0, isLeftEdge = true),
                                    selected = enabled,
                                    pill = palette.pillButtons,
                                    symbol = if (enabled) TvSymbol.CHECK else TvSymbol.CLOSE
                                ) {
                                    prefs.toggleProvider(provider.id, !enabled)
                                }
                            }
                        }
                    }

                    SettingsTab.UPDATES -> {
                        item("upd_card") {
                            var availableBranches by remember { mutableStateOf(listOf("main", "dev")) }
                            var loadingBranches by remember { mutableStateOf(false) }

                            LaunchedEffect(hasGhToken) {
                                if (hasGhToken) {
                                    availableBranches = listUpdateBranches()
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                SettingsCard(
                                    "UPDATE-KANAL (GIT-BRANCH)",
                                    "Wähle, von welchem GitHub-Branch Kairos TV automatische Builds aus GitHub Actions bezieht (main = Stabil, dev = Vorschau).",
                                    palette = palette
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        availableBranches.forEachIndexed { idx, branch ->
                                            val label = when (branch) {
                                                "main" -> "main · Stabil"
                                                "dev" -> "dev · Vorschau"
                                                else -> branch
                                            }
                                            val active = settings.updateBranch.equals(branch, ignoreCase = true)
                                            TvButton(
                                                text = label,
                                                modifier = if (idx == 0) Modifier.detailEntry(isFirst = true, isLeftEdge = true) else Modifier,
                                                selected = active,
                                                pill = palette.pillButtons,
                                                symbol = if (active) TvSymbol.CHECK else TvSymbol.SLIDERS
                                            ) {
                                                prefs.setUpdateBranch(branch)
                                                notice = "Update-Kanal auf Branch „$branch“ umgestellt."
                                            }
                                        }
                                        TvButton(
                                            text = if (loadingBranches) "Lade …" else "Branches laden",
                                            pill = palette.pillButtons,
                                            symbol = TvSymbol.REFRESH,
                                            enabled = !loadingBranches
                                        ) {
                                            scope.launch {
                                                loadingBranches = true
                                                try {
                                                    availableBranches = listUpdateBranches()
                                                    notice = "Verfügbare Branches: ${availableBranches.joinToString(", ")}"
                                                } finally {
                                                    loadingBranches = false
                                                }
                                            }
                                        }
                                    }
                                }

                                SettingsCard(
                                    "KAIROS TV IN-APP-UPDATER",
                                    "Lädt signierte Builds direkt aus GitHub Actions für den gewählten Branch „${settings.updateBranch}“ inkl. Signaturprüfung.",
                                    palette = palette
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        TvGlassPill(
                                            text = "Installiert: v${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                                            accent = true
                                        )
                                        TvGlassPill(
                                            text = "Branch: ${settings.updateBranch}",
                                            symbol = TvSymbol.SLIDERS
                                        )
                                        TvGlassPill(
                                            text = if (hasGhToken) "GitHub-Token ok" else "GitHub-Token fehlt",
                                            symbol = if (hasGhToken) TvSymbol.CHECK else TvSymbol.CLOSE,
                                            symbolColor = if (hasGhToken) tvSuccess else tvWarning
                                        )
                                    }
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        TvButton(
                                            text = if (updateInProgress) "Prüfe ${settings.updateBranch} …" else "Update suchen (${settings.updateBranch})",
                                            modifier = Modifier.detailEntry(isLeftEdge = true),
                                            primary = true,
                                            pill = palette.pillButtons,
                                            symbol = TvSymbol.DOWNLOAD,
                                            enabled = !updateInProgress
                                        ) {
                                            if (!updateInProgress) scope.launch {
                                                updateInProgress = true
                                                try {
                                                    notice = checkUpdate(settings.updateBranch)
                                                    hasGhToken = hasUpdateToken()
                                                } finally {
                                                    updateInProgress = false
                                                }
                                            }
                                        }
                                        TvButton("GitHub-Token", pill = palette.pillButtons, symbol = TvSymbol.SHIELD) {
                                            editUpdateToken {
                                                hasGhToken = hasUpdateToken()
                                            }
                                        }
                                        TvButton("Per QR-Code senden", pill = palette.pillButtons, symbol = TvSymbol.SLIDERS) {
                                            onOpenQrSetup()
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
}

@Composable
private fun ThemeStylePreviewCard(
    style: TvUiStyle,
    selected: Boolean,
    palette: SettingsThemePalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(palette.cardRadius)
    val bg = when {
        focused -> tvPlayFill
        selected -> palette.tileSelectedBg
        else -> tvBackground.copy(alpha = 0.62f)
    }
    val titleColor = if (focused) tvOnPlay else if (selected) palette.accentText else tvText
    val descColor = if (focused) tvOnPlay.copy(alpha = 0.76f) else tvMuted

    Column(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 2.2.dp else if (selected) 1.5.dp else 1.dp,
                color = if (focused) palette.tileFocusBorder else if (selected) palette.tileSelectedBorder else palette.cardBorder,
                shape = shape
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Miniatur-Layoutvorschau (16:9-Schema)
        Box(
            Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(tvBackground)
                .border(1.dp, tvBorder.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                .padding(6.dp)
        ) {
            when (style) {
                TvUiStyle.CLASSIC -> {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // Linke Seitenleiste
                        Column(
                            Modifier.width(14.dp).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(tvPanel).padding(3.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(2.dp)).background(tvPrimaryLight))
                            repeat(3) {
                                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(tvSubtle.copy(alpha = 0.45f)))
                            }
                        }
                        // Hero + Posterreihe
                        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(4.dp))
                                    .background(tvPrimaryDeep.copy(alpha = 0.35f)).padding(6.dp)
                            ) {
                                Box(Modifier.align(Alignment.BottomStart).width(44.dp).height(7.dp).clip(RoundedCornerShape(2.dp)).background(tvText))
                            }
                            Row(Modifier.fillMaxWidth().height(26.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                repeat(5) { idx ->
                                    Box(
                                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp))
                                            .background(if (idx == 0) tvPrimary.copy(alpha = 0.5f) else tvPanel)
                                            .border(if (idx == 0) 1.dp else 0.dp, Color.White, RoundedCornerShape(3.dp))
                                    )
                                }
                            }
                        }
                    }
                }
                TvUiStyle.SPOTLIGHT_EXPAND -> {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        // Zentrierte Top-Bar
                        Row(Modifier.fillMaxWidth().height(9.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(18.dp).height(6.dp).clip(RoundedCornerShape(99.dp)).background(tvText))
                            Spacer(Modifier.width(5.dp))
                            repeat(3) {
                                Box(Modifier.width(14.dp).height(4.dp).clip(RoundedCornerShape(99.dp)).background(tvSubtle.copy(alpha = 0.5f)))
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                        // Aufgeklappte 16:9-Fokuskachel + normale Poster daneben
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(
                                Modifier.weight(2.2f).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                                    .background(tvPrimary.copy(alpha = 0.38f))
                                    .border(1.2.dp, Color.White, RoundedCornerShape(4.dp)).padding(5.dp)
                            ) {
                                Box(Modifier.align(Alignment.BottomStart).width(36.dp).height(6.dp).clip(RoundedCornerShape(2.dp)).background(tvText))
                            }
                            repeat(2) {
                                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(tvPanel))
                            }
                        }
                        // Inline Metadaten-Linie darunter
                        Box(Modifier.width(74.dp).height(5.dp).clip(RoundedCornerShape(2.dp)).background(tvMuted.copy(alpha = 0.6f)))
                    }
                }
                TvUiStyle.CINEMA_CARD -> {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        // Top-Bar
                        Row(Modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.Center) {
                            Box(Modifier.width(18.dp).height(6.dp).clip(RoundedCornerShape(99.dp)).background(tvText))
                            Spacer(Modifier.width(5.dp))
                            repeat(3) {
                                Box(Modifier.width(14.dp).height(4.dp).clip(RoundedCornerShape(99.dp)).background(tvSubtle.copy(alpha = 0.5f)))
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                        // Großes abgerundetes Kino-Banner mit Pill-Buttons
                        Box(
                            Modifier.fillMaxWidth().weight(1.4f).clip(RoundedCornerShape(6.dp))
                                .background(tvPrimaryDeep.copy(alpha = 0.45f))
                                .border(1.dp, tvBorder, RoundedCornerShape(6.dp)).padding(6.dp)
                        ) {
                            Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(Modifier.width(46.dp).height(6.dp).clip(RoundedCornerShape(2.dp)).background(tvText))
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.width(24.dp).height(7.dp).clip(RoundedCornerShape(99.dp)).background(tvPlayFill))
                                    Box(Modifier.width(20.dp).height(7.dp).clip(RoundedCornerShape(99.dp)).background(tvPanel))
                                }
                            }
                        }
                        // Untere Posterreihe
                        Row(Modifier.fillMaxWidth().height(14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(5) {
                                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(tvPanel))
                            }
                        }
                    }
                }
                TvUiStyle.HORIZON -> {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        // Top-Left Nav + Uhrzeit rechts
                        Row(Modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(Modifier.width(18.dp).height(6.dp).clip(RoundedCornerShape(99.dp)).background(tvText.copy(alpha = 0.85f)))
                                Box(Modifier.width(12.dp).height(4.dp).clip(RoundedCornerShape(99.dp)).background(tvSubtle.copy(alpha = 0.5f)))
                                Box(Modifier.width(12.dp).height(4.dp).clip(RoundedCornerShape(99.dp)).background(tvSubtle.copy(alpha = 0.5f)))
                            }
                            Box(Modifier.width(18.dp).height(5.dp).clip(RoundedCornerShape(2.dp)).background(tvText.copy(alpha = 0.8f)))
                        }
                        // Randloses ClearLogo
                        Box(Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)) {
                            Box(Modifier.align(Alignment.BottomStart).width(54.dp).height(8.dp).clip(RoundedCornerShape(2.dp)).background(tvText))
                        }
                        // Reine Artwork-Poster mit Glow-Fokus
                        Row(Modifier.fillMaxWidth().height(28.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(5) { idx ->
                                Box(
                                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                                        .background(if (idx == 0) tvPrimaryLight.copy(alpha = 0.35f) else tvPanel)
                                        .border(if (idx == 0) 1.3.dp else 0.dp, tvPrimaryLight, RoundedCornerShape(4.dp))
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvLabel(style.displayTitle(), 15, color = titleColor, weight = FontWeight.Bold)
            if (selected) {
                TvLabel(
                    "AKTIV",
                    10,
                    color = if (focused) tvPrimaryDeep else tvPrimaryLight,
                    weight = FontWeight.Bold
                )
            }
        }
        TvLabel(style.displayDescription(), 12, color = descColor, lines = 2)
    }
}

@Composable
private fun SettingsCategoryTile(
    tab: SettingsTab,
    subtitle: String,
    selected: Boolean,
    palette: SettingsThemePalette,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    onEnterDetail: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (palette.pillButtons) 14.dp else 12.dp)
    val bg = when {
        focused -> tvPlayFill
        selected -> palette.tileSelectedBg
        else -> palette.tileBg
    }
    val titleColor = when {
        focused -> tvOnPlay
        selected -> palette.accentText
        else -> tvText
    }
    val subColor = when {
        focused -> tvOnPlay.copy(alpha = 0.72f)
        else -> tvSubtle
    }
    Row(
        modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (focused) onSelect()
            }
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 2.dp else if (selected) 1.5.dp else 1.dp,
                color = when {
                    focused -> palette.tileFocusBorder
                    selected -> palette.tileSelectedBorder
                    else -> palette.cardBorder
                },
                shape = shape
            )
            .clickable(role = Role.Button, onClick = onEnterDetail)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArcticIcon(tab.symbol, color = titleColor, size = 16)
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            TvLabel(tab.title, 15, color = titleColor, weight = FontWeight.Bold)
            TvLabel(subtitle, 11, color = subColor)
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    palette: SettingsThemePalette,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(palette.cardRadius)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.cardBg)
            .border(1.dp, palette.cardBorder, shape)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TvLabel(title, 12, color = palette.accentText, weight = FontWeight.Bold)
            TvLabel(subtitle, 14, color = tvMuted, lines = 3)
        }
        content()
    }
}

private fun Context.promptForValue(
    title: String,
    message: String,
    secret: Boolean,
    onSave: (String) -> Unit
) {
    val input = EditText(this).apply {
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or if (secret) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
    }
    AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(message)
        .setView(input)
        .setNegativeButton("Abbrechen", null)
        .setPositiveButton("Speichern") { _, _ ->
            val value = input.text.toString().trim()
            input.text.clear()
            onSave(value)
        }
        .show()
}

private fun Context.promptForTraktCredentials(onSave: (clientId: String, clientSecret: String) -> Unit) {
    val padding = (20 * resources.displayMetrics.density).toInt()
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding / 2, padding, 0)
    }
    val idLabel = TextView(this).apply { text = "Client-ID (erforderlich)" }
    val idInput = EditText(this).apply {
        isSingleLine = true
        hint = "Client-ID aus trakt.tv/oauth/applications"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    val secretLabel = TextView(this).apply {
        text = "Client-Secret (erforderlich für Standard-Apps)"
        setPadding(0, padding / 2, 0, 0)
    }
    val secretInput = EditText(this).apply {
        isSingleLine = true
        hint = "Client-Secret aus trakt.tv/oauth/applications"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    container.addView(idLabel)
    container.addView(idInput)
    container.addView(secretLabel)
    container.addView(secretInput)

    AlertDialog.Builder(this)
        .setTitle("Trakt verbinden")
        .setMessage("Trage Client-ID und Client-Secret deiner eigenen Trakt-Anwendung ein.")
        .setView(container)
        .setNegativeButton("Abbrechen", null)
        .setPositiveButton("Weiter") { _, _ ->
            val id = idInput.text.toString().trim()
            val secret = secretInput.text.toString().trim()
            idInput.text.clear()
            secretInput.text.clear()
            onSave(id, secret)
        }
        .show()
}

private fun Context.promptForProviderAccount(
    providerName: String,
    initialEmail: String = "",
    onSave: (email: String, password: String) -> Unit
) {
    val padding = (20 * resources.displayMetrics.density).toInt()
    val container = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding / 2, padding, 0)
    }
    val emailLabel = TextView(this).apply { text = "E-Mail-Adresse" }
    val emailInput = EditText(this).apply {
        isSingleLine = true
        setText(initialEmail)
        hint = "name@beispiel.de"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
    }
    val passLabel = TextView(this).apply {
        text = "Passwort"
        setPadding(0, padding / 2, 0, 0)
    }
    val passInput = EditText(this).apply {
        isSingleLine = true
        hint = "Passwort eingeben"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }
    container.addView(emailLabel)
    container.addView(emailInput)
    container.addView(passLabel)
    container.addView(passInput)

    AlertDialog.Builder(this)
        .setTitle("$providerName – Account-Login")
        .setMessage("Zugangsdaten werden verschlüsselt auf diesem Gerät gespeichert.")
        .setView(container)
        .setNegativeButton("Abbrechen", null)
        .setPositiveButton("Speichern") { _, _ ->
            val email = emailInput.text.toString().trim()
            val password = passInput.text.toString().trim()
            emailInput.text.clear()
            passInput.text.clear()
            onSave(email, password)
        }
        .show()
}
