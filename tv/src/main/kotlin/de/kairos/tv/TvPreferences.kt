package de.kairos.tv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kairos.shared.catalog.TmdbClient
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.storage.KairosPreferences
import de.kairos.shared.storage.KairosSettingsSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val DEFAULT_TV_SPEEDS = listOf(0.95f, 1.0f, 1.25f, 1.5f)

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
    var updateInProgress by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var showCategoriesEditor by remember { mutableStateOf(false) }
    var showProvidersEditor by remember { mutableStateOf(false) }

    val enabledProvidersCount = providers.count { it.id !in settings.disabledProviderIds }
    val visibleCategoriesCount = settings.homeSectionOrder.count { it !in settings.hiddenHomeSections }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item("header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TvLabel("Einstellungen", 32, weight = FontWeight.Bold)
                TvLabel(
                    "Kairos TV v${BuildConfig.VERSION_NAME} · Client-seitige xStream-Engine & TMDB",
                    14,
                    color = tvSubtle
                )
            }
        }

        if (notice.isNotBlank()) {
            item("notice") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tvPrimary.copy(alpha = 0.14f))
                        .border(1.dp, tvPrimary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    TvLabel(notice, 14, color = tvPrimaryLight, lines = 3)
                }
            }
        }

        // 1. Wiedergabe
        item("playback") {
            SettingsCard("WIEDERGABE", "Player-Verhalten, Quellenauswahl und Standard-Geschwindigkeit") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(
                        text = if (settings.autoPlayNext) "Nächste Folge · Ein" else "Nächste Folge · Aus",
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
                    TvButton(
                        text = if (settings.sourceSelectionMode == SourceSelectionMode.AUTO_PLAY)
                            "Quellen · Direkt starten" else "Quellen · Immer wählen",
                        selected = settings.sourceSelectionMode == SourceSelectionMode.ALWAYS_ASK,
                        symbol = TvSymbol.SOURCES
                    ) {
                        val next = if (settings.sourceSelectionMode == SourceSelectionMode.AUTO_PLAY) {
                            SourceSelectionMode.ALWAYS_ASK
                        } else {
                            SourceSelectionMode.AUTO_PLAY
                        }
                        prefs.setSourceSelectionMode(next)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TvLabel("Standard-Tempo:", 14, color = tvMuted, modifier = Modifier.padding(end = 4.dp))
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

        // 2. Netzwerk & DNS (DoH)
        item("dns") {
            SettingsCard(
                "NETZWERK & DNS (DNS-OVER-HTTPS)",
                "Umgeht ISP-DNS-Sperren direkt in der App für xStream-Anbieter und Video-CDNs."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KairosDnsMode.entries.forEach { mode ->
                        val active = settings.dnsMode == mode
                        TvButton(
                            text = mode.label,
                            selected = active,
                            symbol = if (active) TvSymbol.SHIELD else null
                        ) {
                            prefs.setDnsMode(mode)
                            notice = "DNS umgestellt auf ${mode.label}."
                        }
                    }
                }
            }
        }

        // 3. Startseite-Kategorien
        item("home-categories-header") {
            SettingsCard(
                "STARTSEITE-KATEGORIEN",
                "$visibleCategoriesCount von ${settings.homeSectionOrder.size} Kategorien aktiv · Sichtbarkeit & Reihenfolge anpassen"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(
                        text = if (showCategoriesEditor) "Kategorien zuklappen" else "Kategorien bearbeiten",
                        selected = showCategoriesEditor,
                        symbol = TvSymbol.EPISODES
                    ) {
                        showCategoriesEditor = !showCategoriesEditor
                    }
                    TvButton(
                        text = "Standard wiederherstellen",
                        symbol = TvSymbol.REPLAY
                    ) {
                        prefs.resetHomeSections()
                        notice = "Startseite-Kategorien zurückgesetzt."
                    }
                }
            }
        }

        if (showCategoriesEditor) {
            itemsIndexed(settings.homeSectionOrder, key = { _, id -> "cat:${id.name}" }) { index, sectionId ->
                val isVisible = sectionId !in settings.hiddenHomeSections
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tvSurface)
                        .border(1.dp, tvBorder, RoundedCornerShape(10.dp))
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
                        text = if (isVisible) "Sichtbar" else "Ausgeblendet",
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

        // 4. Trakt & TMDB
        item("accounts") {
            SettingsCard(
                "KONTEN & KATALOG (TRAKT / TMDB)",
                "Trakt synchronisiert Merkliste & Verlauf. TMDB liefert deutsche Katalogdaten & Bilder."
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(
                        text = if (connected) "Trakt aktualisieren" else "Trakt verbinden",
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

        // 5. xStream-Anbieter
        item("providers-header") {
            SettingsCard(
                "XSTREAM-ANBIETER",
                "$enabledProvidersCount von ${providers.size} clientseitigen Anbietern aktiv"
            ) {
                TvButton(
                    text = if (showProvidersEditor) "Anbieter zuklappen" else "Anbieter verwalten",
                    selected = showProvidersEditor,
                    symbol = TvSymbol.SOURCES
                ) {
                    showProvidersEditor = !showProvidersEditor
                }
            }
        }

        if (showProvidersEditor) {
            itemsIndexed(providers, key = { _, p -> "prov:${p.id}" }) { _, provider ->
                val enabled = provider.id !in settings.disabledProviderIds
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tvSurface)
                        .border(1.dp, tvBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        TvLabel(provider.name, 15, color = if (enabled) tvText else tvSubtle, weight = FontWeight.Bold)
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

        // 6. Kairos TV Updater
        item("updater") {
            SettingsCard(
                "KAIROS TV AKTUALISIEREN",
                "Direkte Updates aus dem privaten GitHub-Repository (Maximilianus1110/Kairos)"
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(
                        text = if (updateInProgress) "Prüfe …" else "Update prüfen",
                        symbol = TvSymbol.REFRESH,
                        enabled = !updateInProgress
                    ) {
                        if (!updateInProgress) scope.launch {
                            updateInProgress = true
                            try {
                                notice = checkUpdate()
                            } finally {
                                updateInProgress = false
                            }
                        }
                    }
                    TvButton("GitHub-Token", symbol = TvSymbol.SHIELD) {
                        editUpdateToken()
                    }
                }
            }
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
            .clip(RoundedCornerShape(14.dp))
            .background(tvSurface)
            .border(1.dp, tvBorder, RoundedCornerShape(14.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            TvLabel(title, 12, color = tvPrimaryLight, weight = FontWeight.Bold)
            TvLabel(subtitle, 13, color = tvMuted, lines = 2)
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
