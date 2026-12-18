package de.kairos.tv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kairos.shared.catalog.TmdbClient
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.storage.KairosPreferences
import de.kairos.shared.storage.KairosSettingsSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val DEFAULT_TV_SPEEDS = listOf(0.75f, 0.95f, 1.0f, 1.25f, 1.5f)

private enum class SettingsTab(val title: String, val symbol: TvSymbol) {
    PLAYBACK("Wiedergabe", TvSymbol.PLAY),
    HOME("Startseite", TvSymbol.HOME),
    NETWORK("Netzwerk & DNS", TvSymbol.SHIELD),
    ACCOUNTS("Konten & Katalog", TvSymbol.USER),
    PROVIDERS("xStream-Anbieter", TvSymbol.SOURCES),
    UPDATES("Updates & Info", TvSymbol.DOWNLOAD),
}

/**
 * Premium Deluxe 2-Spalten-Einstellungen (Apple TV / Arctic Fuse 2 Split-Pane) für D-Pad-Fernbedienung.
 */
@Composable
internal fun MainActivity.TvPreferences(
    modifier: Modifier,
    sync: AndroidSyncRepository,
    prefs: KairosPreferences,
    settings: KairosSettingsSnapshot,
    tmdb: TmdbClient,
    providers: List<ProviderDescriptor>,
    onCatalogInvalidated: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val connected by sync.traktConnected.collectAsState()
    var activeTab by remember { mutableStateOf(SettingsTab.PLAYBACK) }
    var updateInProgress by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var hasGhToken by remember { mutableStateOf(hasUpdateToken()) }

    val enabledProvidersCount = providers.count { it.id !in settings.disabledProviderIds }
    val visibleCategoriesCount = settings.homeSectionOrder.count { it !in settings.hiddenHomeSections }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                TvLabel("Einstellungen", 34, weight = FontWeight.Bold)
                TvLabel(
                    "Kairos TV v${BuildConfig.VERSION_NAME} · Premium Deluxe Edition",
                    14,
                    color = tvPrimaryLight,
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
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    TvLabel(notice, 13, color = tvPrimaryLight, lines = 2, weight = FontWeight.Medium)
                }
            }
        }

        Row(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            // Linke Kategorie-Spalte
            Column(
                Modifier
                    .width(260.dp)
                    .fillMaxHeight()
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsTab.entries.forEach { tab ->
                    val subtitle = when (tab) {
                        SettingsTab.PLAYBACK -> "Tempo ${formatSpeedLabel(settings.playbackSpeed)}"
                        SettingsTab.HOME -> "$visibleCategoriesCount / ${settings.homeSectionOrder.size} sichtbar"
                        SettingsTab.NETWORK -> settings.dnsMode.label.substringBefore(" (")
                        SettingsTab.ACCOUNTS -> if (connected) "Trakt aktiv · TMDB" else "Nur lokal · TMDB"
                        SettingsTab.PROVIDERS -> "$enabledProvidersCount / ${providers.size} aktiv"
                        SettingsTab.UPDATES -> "v${BuildConfig.VERSION_NAME}"
                    }
                    SettingsCategoryTile(
                        tab = tab,
                        subtitle = subtitle,
                        selected = activeTab == tab,
                        onSelect = { activeTab = tab }
                    )
                }
            }

            // Rechte Detail-Spalte
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusGroup(),
                contentPadding = PaddingValues(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (activeTab) {
                    SettingsTab.PLAYBACK -> {
                        item("pb_behavior") {
                            SettingsCard(
                                "WIEDERGABE-VERHALTEN",
                                "Steuere Autoplay, Nachtmodus und ob vor dem Start automatisch gespielt oder die Quellenliste geöffnet wird."
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvButton(
                                        text = if (settings.autoPlayNext) "Autoplay nächste Folge · Ein" else "Autoplay nächste Folge · Aus",
                                        selected = settings.autoPlayNext,
                                        symbol = TvSymbol.NEXT
                                    ) {
                                        prefs.setAutoPlayNext(!settings.autoPlayNext)
                                    }
                                    TvButton(
                                        text = if (settings.nightMode) "Nachtmodus · Ein" else "Nachtmodus · Aus",
                                        selected = settings.nightMode,
                                        symbol = TvSymbol.MOON
                                    ) {
                                        prefs.setNightMode(!settings.nightMode)
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvButton(
                                        text = "Direkt starten (empfohlen)",
                                        selected = settings.sourceSelectionMode == SourceSelectionMode.AUTO_PLAY,
                                        symbol = TvSymbol.PLAY
                                    ) {
                                        prefs.setSourceSelectionMode(SourceSelectionMode.AUTO_PLAY)
                                    }
                                    TvButton(
                                        text = "Immer zuerst Quelle wählen",
                                        selected = settings.sourceSelectionMode == SourceSelectionMode.ALWAYS_ASK,
                                        symbol = TvSymbol.SOURCES
                                    ) {
                                        prefs.setSourceSelectionMode(SourceSelectionMode.ALWAYS_ASK)
                                    }
                                }
                            }
                        }
                        item("pb_speed") {
                            SettingsCard(
                                "STANDARD-GESCHWINDIGKEIT",
                                "Legt das Standard-Wiedergabetempo fest (jederzeit auch live im Player-OSD über das Tempo-Symbol änderbar)."
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DEFAULT_TV_SPEEDS.forEach { speed ->
                                        val active = kotlin.math.abs(settings.playbackSpeed - speed) < 0.01f
                                        TvButton(
                                            text = formatSpeedLabel(speed),
                                            selected = active,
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
                                "$visibleCategoriesCount von ${settings.homeSectionOrder.size} Kategorien aktiv. Blende Reihen ein/aus oder ändere ihre Reihenfolge."
                            ) {
                                TvButton(
                                    text = "Standard-Reihenfolge wiederherstellen",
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
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(tvSurfaceGlass)
                                    .border(1.dp, tvBorder, RoundedCornerShape(12.dp))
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
                                    selected = isVisible,
                                    symbol = if (isVisible) TvSymbol.EYE else TvSymbol.EYE_SLASH
                                ) {
                                    prefs.setHomeSectionVisible(sectionId, !isVisible)
                                }
                                TvButton(
                                    text = "Hoch",
                                    symbol = TvSymbol.ARROW_UP,
                                    enabled = index > 0
                                ) {
                                    prefs.moveHomeSection(sectionId, -1)
                                }
                                TvButton(
                                    text = "Runter",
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
                                "Löst xStream-Anbieter und Video-CDNs über verschlüsseltes DoH direkt in der App auf – umgeht typische Provider-DNS-Sperren ohne Router-Eingriff."
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KairosDnsMode.entries.forEach { mode ->
                                        val active = settings.dnsMode == mode
                                        TvButton(
                                            text = if (active) "${mode.label} · Aktiv" else mode.label,
                                            modifier = Modifier.fillMaxWidth(),
                                            selected = active,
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
                        item("acc_trakt") {
                            SettingsCard(
                                "TRAKT-SYNCHRONISATION",
                                if (connected) "Verbunden · Merkliste und Wiedergabefortschritt werden mit deinem Trakt-Konto abgeglichen."
                                else "Verbinde deine eigene Trakt-Anwendung (Client-ID & Client-Secret), um Merkliste & Verlauf zwischen Handy und TV zu synchronisieren."
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvButton(
                                        text = if (connected) "Jetzt synchronisieren" else "Trakt verbinden",
                                        primary = !connected,
                                        selected = connected,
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
                                        TvButton("Trakt trennen", symbol = TvSymbol.CLOSE) {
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
                                else "TMDB liefert deutsche Titel, Beschreibungen, Filmlogos, Staffeln & Empfehlungen."
                            ) {
                                TvButton(
                                    text = if (settings.hasCustomTmdbToken) "TMDB-Token ändern" else "TMDB-Token eintragen",
                                    selected = settings.hasEffectiveTmdbToken,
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
                    }

                    SettingsTab.PROVIDERS -> {
                        item("prov_head") {
                            SettingsCard(
                                "CLIENTSEITIGE XSTREAM-ANBIETER",
                                "$enabledProvidersCount von ${providers.size} Anbietern aktiv. Deaktiviere langsame oder unerwünschte Quellen."
                            ) {}
                        }
                        itemsIndexed(providers, key = { _, p -> "prov:${p.id}" }) { _, provider ->
                            val enabled = provider.id !in settings.disabledProviderIds
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(tvSurfaceGlass)
                                    .border(1.dp, tvBorder, RoundedCornerShape(12.dp))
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
                                    selected = enabled,
                                    symbol = if (enabled) TvSymbol.CHECK else TvSymbol.CLOSE
                                ) {
                                    prefs.toggleProvider(provider.id, !enabled)
                                }
                            }
                        }
                    }

                    SettingsTab.UPDATES -> {
                        item("upd_card") {
                            SettingsCard(
                                "KAIROS TV IN-APP-UPDATER",
                                "Prüft GitHub-Releases und den dev-apks-Branch von Maximilianus1110/Kairos automatisch auf neuere TV-Versionen inkl. Signaturprüfung."
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TvGlassPill(
                                        text = "Installiert: v${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})",
                                        accent = true
                                    )
                                    TvGlassPill(
                                        text = if (hasGhToken) "GitHub-Token hinterlegt" else "GitHub-Token fehlt",
                                        symbol = if (hasGhToken) TvSymbol.CHECK else TvSymbol.CLOSE,
                                        symbolColor = if (hasGhToken) tvSuccess else tvWarning
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    TvButton(
                                        text = if (updateInProgress) "Prüfe GitHub …" else "Nach Updates suchen",
                                        primary = true,
                                        symbol = TvSymbol.DOWNLOAD,
                                        enabled = !updateInProgress
                                    ) {
                                        if (!updateInProgress) scope.launch {
                                            updateInProgress = true
                                            try {
                                                notice = checkUpdate()
                                                hasGhToken = hasUpdateToken()
                                            } finally {
                                                updateInProgress = false
                                            }
                                        }
                                    }
                                    TvButton("GitHub-Token", symbol = TvSymbol.SHIELD) {
                                        editUpdateToken {
                                            hasGhToken = hasUpdateToken()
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
private fun SettingsCategoryTile(
    tab: SettingsTab,
    subtitle: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val bg = when {
        focused -> tvPlayFill
        selected -> tvPrimary.copy(alpha = 0.22f)
        else -> tvSurfaceGlass
    }
    val titleColor = when {
        focused -> tvOnPlay
        selected -> tvPrimaryLight
        else -> tvText
    }
    val subColor = when {
        focused -> tvOnPlay.copy(alpha = 0.72f)
        else -> tvSubtle
    }
    Row(
        Modifier
            .fillMaxWidth()
            .onFocusChanged {
                focused = it.isFocused
                if (focused) onSelect()
            }
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused || selected) 1.5.dp else 1.dp,
                color = when {
                    focused -> tvPrimaryLight
                    selected -> tvPrimary.copy(alpha = 0.65f)
                    else -> tvBorder.copy(alpha = 0.75f)
                },
                shape = shape
            )
            .clickable(role = Role.Button, onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 13.dp),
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
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(tvSurfaceGlass)
            .border(1.dp, tvBorder, RoundedCornerShape(16.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TvLabel(title, 12, color = tvPrimaryLight, weight = FontWeight.Bold)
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
