package de.kairos.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.kairos.shared.model.*
import de.kairos.shared.player.PlayerFormatters
import java.util.Locale

@Composable
internal fun TvDetailsScreen(
    fallbackCard: TvCardItem,
    details: TmdbDetails?,
    loadingDetails: Boolean,
    episodes: List<TmdbEpisode>,
    selectedSeason: Int,
    loadingSeason: Boolean,
    library: LocalLibrary,
    notice: String,
    visible: Boolean,
    onSelectSeason: (Int) -> Unit,
    onPlayMovie: (TmdbDetails, Boolean) -> Unit,
    onPickMovieSources: (TmdbDetails) -> Unit,
    onPlayEpisode: (TmdbDetails, TmdbEpisode, List<TmdbEpisode>, Boolean) -> Unit,
    onPickEpisodeSources: (TmdbDetails, TmdbEpisode, List<TmdbEpisode>) -> Unit,
    onToggleWatchlist: (LibraryItem) -> Unit,
    onRemoveProgress: (LibraryItem) -> Unit,
    onOpenSimilar: (TmdbItem) -> Unit,
    onBack: () -> Unit
) {
    val primaryFocus = remember { FocusRequester() }
    var focusedEpisode by remember(details?.id, selectedSeason) { mutableStateOf<TmdbEpisode?>(null) }

    val activeTitle = details?.title ?: fallbackCard.title
    val activeKind = details?.kind ?: fallbackCard.kind
    val activeBackdrop = details?.backdropUrl ?: fallbackCard.backdropUrl ?: details?.posterUrl ?: fallbackCard.posterUrl
    val activeYear = details?.year?.takeIf(String::isNotBlank) ?: fallbackCard.year
    val activeOverview = details?.overview?.takeIf(String::isNotBlank) ?: fallbackCard.overview
    val activeRating = (details?.voteAverage ?: fallbackCard.voteAverage).takeIf { it > 0.0 }

    val libItem = details?.toLibraryItem() ?: fallbackCard.libraryItem
    val savedInWatchlist = libItem != null && library.contains(libItem)

    // Für Filme: eigener Fortschritt; für Serien: zuletzt begonnene/nächste Episode in dieser Staffel
    val movieProgress = if (activeKind == MediaKind.MOVIE && libItem != null) library.progressFor(libItem) else null
    val hasMovieResume = movieProgress != null && !movieProgress.seen && movieProgress.progressPercent > 0.5

    val targetEpisode = remember(focusedEpisode, episodes, library, details?.id) {
        focusedEpisode ?: run {
            val d = details ?: return@run episodes.firstOrNull()
            episodes.firstOrNull { ep ->
                val p = library.progressFor(ep.toLibraryItem(d))
                p != null && !p.seen && p.progressPercent > 0.5
            } ?: episodes.firstOrNull { ep ->
                library.progressFor(ep.toLibraryItem(d))?.seen != true
            } ?: episodes.firstOrNull()
        }
    }
    val targetEpProgress = remember(targetEpisode, details?.id, library) {
        if (details != null && targetEpisode != null) library.progressFor(targetEpisode.toLibraryItem(details)) else null
    }
    val hasEpisodeResume = targetEpProgress != null && !targetEpProgress.seen && targetEpProgress.progressPercent > 0.5

    LaunchedEffect(visible, details?.id) {
        if (visible) {
            withFrameNanos { }
            primaryFocus.tryFocus()
        }
    }

    Box(Modifier.fillMaxSize().focusProperties { canFocus = visible }) {
        TvBackdrop(activeBackdrop)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 46.dp, end = 46.dp, top = 34.dp, bottom = 42.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Kopfzeile & Metadaten
            item("header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(tvPrimary.copy(alpha = 0.22f))
                                .border(1.dp, tvPrimary.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            TvLabel(
                                if (activeKind == MediaKind.SERIES) "SERIE" else "FILM",
                                size = 11,
                                color = tvPrimaryLight,
                                weight = FontWeight.Bold
                            )
                        }
                        details?.certification?.takeIf(String::isNotBlank)?.let { cert ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(tvPanel)
                                    .border(1.dp, tvBorder, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                TvLabel(cert, 11, color = tvMuted, weight = FontWeight.Bold)
                            }
                        }
                        if (activeRating != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                ArcticIcon(TvSymbol.STAR, color = tvWarning, size = 13)
                                TvLabel(
                                    String.format(Locale.GERMAN, "%.1f", activeRating),
                                    size = 14,
                                    weight = FontWeight.Bold
                                )
                            }
                        }
                        val meta = listOfNotNull(
                            activeYear.takeIf(String::isNotBlank),
                            PlayerFormatters.formatRuntimeMinutes(details?.runtimeMinutes),
                            details?.genres?.take(3)?.joinToString(", ")?.takeIf(String::isNotBlank)
                        ).joinToString("  ·  ")
                        if (meta.isNotBlank()) {
                            TvLabel(meta, 15, color = tvMuted)
                        }
                    }

                    TvLabel(
                        text = activeTitle,
                        size = 44,
                        modifier = Modifier.widthIn(max = 760.dp),
                        weight = FontWeight.Bold,
                        lines = 2
                    )

                    details?.tagline?.takeIf(String::isNotBlank)?.let { tagline ->
                        TvLabel("„$tagline“", 15, color = tvPrimaryLight, lines = 1)
                    }

                    if (activeOverview.isNotBlank()) {
                        TvLabel(
                            text = activeOverview,
                            size = 16,
                            modifier = Modifier.widthIn(max = 680.dp),
                            color = tvMuted,
                            lines = 4
                        )
                    }

                    details?.directors?.takeIf { it.isNotEmpty() }?.let { directors ->
                        TvLabel(
                            "Regie: ${directors.joinToString(", ")}",
                            size = 13,
                            color = tvSubtle
                        )
                    }
                }
            }

            // Aktionsleiste
            item("actions") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (activeKind == MediaKind.MOVIE) {
                            val playLabel = if (hasMovieResume) {
                                val rem = PlayerFormatters.remainingMinutes(
                                    movieProgress!!.positionMs,
                                    movieProgress.durationMs
                                )
                                if (rem != null) "Fortsetzen · noch $rem Min." else "Fortsetzen"
                            } else {
                                "Abspielen"
                            }
                            TvButton(
                                text = playLabel,
                                modifier = Modifier.focusRequester(primaryFocus),
                                primary = true,
                                symbol = TvSymbol.PLAY,
                                enabled = details != null
                            ) {
                                details?.let { onPlayMovie(it, false) }
                            }
                            if (hasMovieResume) {
                                TvButton(
                                    text = "Von vorne",
                                    symbol = TvSymbol.REPLAY,
                                    enabled = details != null
                                ) {
                                    details?.let { onPlayMovie(it, true) }
                                }
                            }
                            TvButton(
                                text = "Quellen",
                                symbol = TvSymbol.SOURCES,
                                enabled = details != null
                            ) {
                                details?.let(onPickMovieSources)
                            }
                        } else {
                            val epCode = targetEpisode?.let {
                                PlayerFormatters.episodeCode(it.seasonNumber, it.episodeNumber)
                            }
                            val playLabel = when {
                                epCode != null && hasEpisodeResume -> "$epCode fortsetzen"
                                epCode != null -> "$epCode abspielen"
                                loadingSeason || loadingDetails -> "Episoden werden geladen …"
                                else -> "Abspielen"
                            }
                            TvButton(
                                text = playLabel,
                                modifier = Modifier.focusRequester(primaryFocus),
                                primary = true,
                                symbol = TvSymbol.PLAY,
                                enabled = details != null && targetEpisode != null
                            ) {
                                if (details != null && targetEpisode != null) {
                                    onPlayEpisode(details, targetEpisode, episodes, false)
                                }
                            }
                            if (hasEpisodeResume && targetEpisode != null) {
                                TvButton(
                                    text = "Von vorne",
                                    symbol = TvSymbol.REPLAY,
                                    enabled = details != null
                                ) {
                                    details?.let { onPlayEpisode(it, targetEpisode, episodes, true) }
                                }
                            }
                            TvButton(
                                text = if (epCode != null) "Quellen ($epCode)" else "Quellen",
                                symbol = TvSymbol.SOURCES,
                                enabled = details != null && targetEpisode != null
                            ) {
                                if (details != null && targetEpisode != null) {
                                    onPickEpisodeSources(details, targetEpisode, episodes)
                                }
                            }
                        }

                        if (libItem != null) {
                            TvButton(
                                text = if (savedInWatchlist) "Auf Merkliste" else "Merken",
                                selected = savedInWatchlist,
                                symbol = if (savedInWatchlist) TvSymbol.CHECK else TvSymbol.BOOKMARK
                            ) {
                                onToggleWatchlist(libItem)
                            }
                        }

                        val removableProgressItem = when {
                            activeKind == MediaKind.MOVIE && movieProgress != null -> libItem
                            activeKind == MediaKind.SERIES && targetEpProgress != null && details != null && targetEpisode != null ->
                                targetEpisode.toLibraryItem(details)
                            else -> null
                        }
                        if (removableProgressItem != null) {
                            TvButton(
                                text = "Aus Verlauf",
                                symbol = TvSymbol.TRASH
                            ) {
                                onRemoveProgress(removableProgressItem)
                            }
                        }

                        TvButton(text = "Zurück", symbol = TvSymbol.CLOSE, onClick = onBack)
                    }

                    if (notice.isNotBlank()) {
                        TvLabel(notice, 15, color = tvPrimaryLight, lines = 2)
                    } else if (loadingDetails) {
                        TvLabel("Details werden geladen …", 14, color = tvSubtle)
                    }
                }
            }

            // Staffeln & Episoden (nur bei Serien)
            if (activeKind == MediaKind.SERIES && details != null && details.seasons.isNotEmpty()) {
                item("seasons") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TvLabel("Staffeln & Episoden", 20, weight = FontWeight.Bold)
                            if (loadingSeason) {
                                TvLabel("Lade Staffel $selectedSeason …", 13, color = tvSubtle)
                            }
                        }
                        LazyRow(
                            Modifier.focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(details.seasons, key = { _, s -> s.seasonNumber }) { _, season ->
                                TvButton(
                                    text = season.name.ifBlank { "Staffel ${season.seasonNumber}" },
                                    selected = season.seasonNumber == selectedSeason
                                ) {
                                    onSelectSeason(season.seasonNumber)
                                }
                            }
                        }
                        if (episodes.isNotEmpty()) {
                            LazyRow(
                                Modifier.focusGroup(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(vertical = 4.dp)
                            ) {
                                itemsIndexed(episodes, key = { _, ep -> "${ep.seasonNumber}:${ep.episodeNumber}" }) { _, episode ->
                                    val epLib = episode.toLibraryItem(details)
                                    val epProgress = library.progressFor(epLib)
                                    val code = PlayerFormatters.episodeCode(episode.seasonNumber, episode.episodeNumber) ?: ""
                                    val runtime = PlayerFormatters.formatRuntimeMinutes(episode.runtimeMinutes)
                                    val sub = listOfNotNull(
                                        code.takeIf(String::isNotBlank),
                                        runtime
                                    ).joinToString(" · ")
                                    val card = TvCardItem(
                                        key = "ep:${details.id}:${episode.seasonNumber}:${episode.episodeNumber}",
                                        tmdbId = details.id,
                                        kind = MediaKind.SERIES,
                                        title = episode.name.ifBlank { "Folge ${episode.episodeNumber}" },
                                        backdropUrl = episode.stillUrl ?: details.backdropUrl ?: details.posterUrl,
                                        posterUrl = details.posterUrl,
                                        subtitle = sub,
                                        progress = epProgress?.takeIf { !it.seen && it.progressPercent > 0.5 }
                                            ?.let { (it.progressPercent / 100.0).toFloat() },
                                        seen = epProgress?.seen == true,
                                        seasonNumber = episode.seasonNumber,
                                        episodeNumber = episode.episodeNumber
                                    )
                                    EntryTile(
                                        entry = card,
                                        wide = true,
                                        modifier = Modifier,
                                        onFocused = { focusedEpisode = episode },
                                        onClick = { onPlayEpisode(details, episode, episodes, false) }
                                    )
                                }
                            }
                        } else if (!loadingSeason) {
                            TvLabel("Für Staffel $selectedSeason liegen keine Episodendaten vor.", 14, color = tvSubtle)
                        }
                    }
                }
            }

            // Besetzung
            if (details != null && details.cast.isNotEmpty()) {
                item("cast") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvLabel("Besetzung", 20, weight = FontWeight.Bold)
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            itemsIndexed(details.cast.take(12), key = { _, c -> c.id }) { _, member ->
                                Column(
                                    Modifier.width(104.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(tvSurface)
                                            .border(1.dp, tvBorder, CircleShape)
                                    ) {
                                        TvArtwork(member.profileUrl, Modifier.fillMaxSize())
                                    }
                                    TvLabel(member.name, 12, color = tvText, weight = FontWeight.Medium)
                                    if (member.character.isNotBlank()) {
                                        TvLabel(member.character, 11, color = tvSubtle)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ähnliche Titel
            if (details != null && details.similar.isNotEmpty()) {
                item("similar") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvLabel("Ähnliche Titel", 20, weight = FontWeight.Bold)
                        LazyRow(
                            Modifier.focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(vertical = 6.dp)
                        ) {
                            itemsIndexed(details.similar.take(16), key = { _, item -> item.stableKey }) { _, item ->
                                EntryTile(
                                    entry = item.toTvCard(),
                                    wide = false,
                                    modifier = Modifier,
                                    onClick = { onOpenSimilar(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * D-Pad-optimierter Live-Quellen-Picker mit ehrlicher Anbieter-Status-Diagnose.
 */
@Composable
internal fun TvSourcePickerDialog(
    title: String,
    subtitle: String,
    update: SourceResolutionUpdate,
    onSelect: (ResolvedMediaSource) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(update.sources.isNotEmpty(), update.isLoading) {
            withFrameNanos { }
            firstFocus.tryFocus()
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f))
                .padding(horizontal = 40.dp, vertical = 28.dp)
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .widthIn(min = 440.dp, max = 580.dp)
                    .fillMaxWidth(0.62f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(tvSurface)
                    .border(1.dp, tvBorder, RoundedCornerShape(18.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TvLabel("Stream-Quellen", 24, weight = FontWeight.Bold)
                    TvLabel(
                        listOf(title, subtitle).filter(String::isNotBlank).joinToString(" · "),
                        size = 14,
                        color = tvMuted,
                        lines = 1
                    )
                    val progressText = when {
                        update.isLoading && update.totalProviders > 0 ->
                            "Prüfe xStream-Anbieter: ${update.checkedProviders} / ${update.totalProviders} · ${update.sources.size} gefunden …"
                        update.sources.isNotEmpty() ->
                            "${update.sources.size} abspielbare Quellen gefunden (${update.checkedProviders}/${update.totalProviders} Anbieter geprüft)"
                        else ->
                            "Keine abspielbaren Streams gefunden (${update.checkedProviders}/${update.totalProviders} Anbieter geprüft)"
                    }
                    TvLabel(
                        progressText,
                        size = 13,
                        color = if (update.sources.isNotEmpty()) tvPrimaryLight else if (update.isLoading) tvMuted else tvWarning
                    )
                }

                // Scrollbarer Bereich: Gefundene Quellen + Anbieter-Diagnose
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (update.sources.isNotEmpty()) {
                        itemsIndexed(update.sources, key = { _, s -> s.id }) { index, source ->
                            SourceRowItem(
                                source = source,
                                modifier = if (index == 0) Modifier.focusRequester(firstFocus) else Modifier,
                                onClick = { onSelect(source) }
                            )
                        }
                    } else if (!update.isLoading) {
                        item("empty-hint") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(tvBackground.copy(alpha = 0.7f))
                                    .border(1.dp, tvBorder, RoundedCornerShape(12.dp))
                                    .padding(14.dp)
                            ) {
                                TvLabel(
                                    "Tipp: Falls viele Anbieter als blockiert oder nicht erreichbar markiert sind, prüfe in den Einstellungen den DNS-over-HTTPS-Resolver (Cloudflare / Quad9).",
                                    size = 13,
                                    color = tvMuted,
                                    lines = 3
                                )
                            }
                        }
                    }

                    if (update.providerResults.isNotEmpty()) {
                        item("diag-header") {
                            TvLabel(
                                "ANBIETER-STATUS",
                                size = 12,
                                color = tvSubtle,
                                weight = FontWeight.Bold,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        itemsIndexed(update.providerResults, key = { _, r -> "diag:${r.providerId}" }) { _, res ->
                            ProviderDiagnosticRow(res)
                        }
                    }
                }

                // Fußzeile
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!update.isLoading) {
                        TvButton(
                            text = "Erneut suchen",
                            modifier = if (update.sources.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier,
                            symbol = TvSymbol.REFRESH,
                            onClick = onRetry
                        )
                    }
                    TvButton(
                        text = "Schließen",
                        modifier = if (update.sources.isEmpty() && update.isLoading) Modifier.focusRequester(firstFocus) else Modifier,
                        symbol = TvSymbol.CLOSE,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceRowItem(
    source: ResolvedMediaSource,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) tvPlayFill else tvPanel)
            .border(if (focused) 2.dp else 1.dp, if (focused) tvPrimaryLight else tvBorder, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ArcticIcon(
            TvSymbol.PLAY,
            color = if (focused) tvOnPlay else tvPrimaryLight,
            size = 15
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvLabel(
                    text = source.providerName,
                    size = 15,
                    color = if (focused) tvOnPlay else tvText,
                    weight = FontWeight.Bold
                )
                if (source.isPreferred) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (focused) tvPrimaryDeep else tvPrimary.copy(alpha = 0.25f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        TvLabel(
                            "EMPFOHLEN",
                            size = 10,
                            color = if (focused) tvText else tvPrimaryLight,
                            weight = FontWeight.Bold
                        )
                    }
                }
            }
            val meta = listOfNotNull(
                source.hosterLabel.takeIf { it.isNotBlank() && it != source.providerName },
                source.languageLabel,
                source.formatLabel
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                TvLabel(
                    text = meta,
                    size = 13,
                    color = if (focused) tvOnPlay.copy(alpha = 0.78f) else tvMuted
                )
            }
        }
    }
}

@Composable
private fun ProviderDiagnosticRow(result: ProviderCheckResult) {
    val (statusText, statusColor) = when (result.outcome) {
        ProviderCheckOutcome.FOUND -> "${result.streamCount} Streams" to tvSuccess
        ProviderCheckOutcome.MATCH_NO_STREAMS -> (result.detail ?: "Hoster nicht auflösbar") to tvWarning
        ProviderCheckOutcome.NO_MATCH -> (result.detail ?: "Kein Treffer") to tvSubtle
        ProviderCheckOutcome.UNREACHABLE -> (result.detail ?: "Nicht erreichbar") to tvError
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(tvBackground.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TvLabel(result.providerName, 13, color = tvMuted, weight = FontWeight.Medium)
        TvLabel(statusText, 12, color = statusColor, weight = FontWeight.Bold)
    }
}
