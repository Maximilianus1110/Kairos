package de.kairos.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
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
    uiStyle: TvUiStyle,
    fallbackCard: TvCardItem,
    details: TmdbDetails?,
    logoUrl: String?,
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
    onWatchTrailer: (TrailerInfo) -> Unit,
    onToggleWatchlist: (LibraryItem) -> Unit,
    onRemoveProgress: (LibraryItem) -> Unit,
    onOpenSimilar: (TmdbItem) -> Unit,
    onBack: () -> Unit
) {
    val primaryFocus = remember { FocusRequester() }
    var focusedEpisode by remember(details?.id, selectedSeason) { mutableStateOf<TmdbEpisode?>(null) }

    val activeTitle = details?.title ?: fallbackCard.title
    val activeKind = details?.kind ?: fallbackCard.kind
    val activePoster = details?.posterUrl ?: fallbackCard.posterUrl
    val activeBackdrop = details?.backdropUrl ?: fallbackCard.backdropUrl ?: activePoster
    val activeYear = details?.year?.takeIf(String::isNotBlank) ?: fallbackCard.year
    val activeOverview = details?.overview?.takeIf(String::isNotBlank) ?: fallbackCard.overview
    val activeRating = (details?.voteAverage ?: fallbackCard.voteAverage).takeIf { it > 0.0 }
    val primaryTrailer = details?.trailers?.firstOrNull()
    val useModernPosterHeader = uiStyle != TvUiStyle.CLASSIC

    val libItem = details?.toLibraryItem() ?: fallbackCard.libraryItem
    val savedInWatchlist = libItem != null && library.contains(libItem)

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
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 34.dp, bottom = 46.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            if (useModernPosterHeader) {
                // Interstellar-inspirierter 3-Spalten-Kinoheader (Poster links · ClearLogo & Handlung Mitte · Rating & Cast rechts)
                item("modern_header") {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(26.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        // Linkes 2:3-Poster
                        Box(
                            Modifier
                                .width(164.dp)
                                .height(246.dp)
                                .shadow(20.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black, spotColor = Color.Black)
                                .clip(RoundedCornerShape(14.dp))
                                .background(tvSurface)
                                .border(1.dp, tvBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                        ) {
                            TvArtwork(activePoster, Modifier.fillMaxSize())
                        }

                        // Mitte: Genre-Pills, ClearLogo, Metadaten & Handlung
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvGlassPill(
                                    text = if (activeKind == MediaKind.SERIES) "Serie" else "Film",
                                    accent = true,
                                    textColor = tvPrimaryLight
                                )
                                details?.genres?.take(3)?.forEach { genre ->
                                    TvGlassPill(text = genre, textColor = tvText)
                                }
                            }
                            TvTitleOrLogo(
                                title = activeTitle,
                                logoUrl = logoUrl,
                                maxLogoWidth = 360.dp,
                                maxLogoHeight = 86.dp,
                                fallbackSize = 42,
                                maxTitleWidth = 520.dp
                            )
                            val metaLine = listOfNotNull(
                                activeYear.takeIf(String::isNotBlank),
                                details?.certification?.takeIf(String::isNotBlank),
                                PlayerFormatters.formatRuntimeMinutes(details?.runtimeMinutes)
                            ).joinToString("  •  ")
                            if (metaLine.isNotBlank()) {
                                TvLabel(metaLine, 14, color = tvMuted, weight = FontWeight.Medium)
                            }
                            details?.tagline?.takeIf(String::isNotBlank)?.let { tagline ->
                                TvLabel("„$tagline“", 14, color = tvPrimaryLight)
                            }
                            if (activeOverview.isNotBlank()) {
                                TvLabel(activeOverview, 15, color = tvMuted, lines = 4)
                            }
                        }

                        // Rechts: Große Bewertung (8,7 /10) + kompakte Regie- & Cast-Glasbox
                        Column(
                            Modifier.width(228.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (activeRating != null) {
                                Row(verticalAlignment = Alignment.Bottom) {
                                    TvLabel(
                                        String.format(Locale.GERMAN, "%.1f", activeRating),
                                        size = 38,
                                        color = if (activeRating >= 7.0) tvSuccess else tvWarning,
                                        weight = FontWeight.Bold
                                    )
                                    TvLabel(
                                        " / 10",
                                        size = 16,
                                        color = tvMuted,
                                        modifier = Modifier.padding(bottom = 5.dp)
                                    )
                                }
                            }
                            if (details != null && (details.directors.isNotEmpty() || details.cast.isNotEmpty())) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tvSurfaceGlass)
                                        .border(1.dp, tvBorder.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    details.directors.firstOrNull()?.let { director ->
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            TvLabel("REGIE", 10, color = tvSubtle, weight = FontWeight.Bold)
                                            TvLabel(director, 13, color = tvText, weight = FontWeight.Medium)
                                        }
                                    }
                                    if (details.cast.isNotEmpty()) {
                                        TvLabel("BESETZUNG", 10, color = tvSubtle, weight = FontWeight.Bold)
                                        details.cast.take(3).forEach { member ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Box(
                                                    Modifier
                                                        .size(26.dp)
                                                        .clip(CircleShape)
                                                        .background(tvPanel)
                                                ) {
                                                    TvArtwork(member.profileUrl, Modifier.fillMaxSize())
                                                }
                                                TvLabel(member.name, 12, color = tvText)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Klassischer, aufgeräumter Header mit neuem ClearLogo-Banner
                item("classic_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvTitleOrLogo(
                            title = activeTitle,
                            logoUrl = logoUrl,
                            maxLogoWidth = 380.dp,
                            maxLogoHeight = 96.dp,
                            fallbackSize = 44,
                            maxTitleWidth = 740.dp
                        )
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
                                TvLabel(cert, 13, color = tvText, weight = FontWeight.Bold)
                            }
                            if (activeRating != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    ArcticIcon(TvSymbol.STAR, color = tvWarning, size = 12)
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
                                TvLabel(meta, 14, color = tvMuted)
                            }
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
                            TvLabel("Regie: ${directors.joinToString(", ")}", size = 13, color = tvSubtle)
                        }
                    }
                }
            }

            // Aktionsleiste
            item("actions") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LazyRow(
                        Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        if (activeKind == MediaKind.MOVIE) {
                            item("play") {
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
                                    pill = useModernPosterHeader,
                                    symbol = TvSymbol.PLAY,
                                    enabled = details != null
                                ) {
                                    details?.let { onPlayMovie(it, false) }
                                }
                            }
                            if (hasMovieResume) {
                                item("restart") {
                                    TvButton(
                                        text = "Von vorne",
                                        pill = useModernPosterHeader,
                                        symbol = TvSymbol.REPLAY,
                                        enabled = details != null
                                    ) {
                                        details?.let { onPlayMovie(it, true) }
                                    }
                                }
                            }
                            item("sources") {
                                TvButton(
                                    text = "Quellen",
                                    pill = useModernPosterHeader,
                                    symbol = TvSymbol.SOURCES,
                                    enabled = details != null
                                ) {
                                    details?.let(onPickMovieSources)
                                }
                            }
                        } else {
                            val epCode = targetEpisode?.let {
                                PlayerFormatters.episodeCode(it.seasonNumber, it.episodeNumber)
                            }
                            item("play_ep") {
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
                                    pill = useModernPosterHeader,
                                    symbol = TvSymbol.PLAY,
                                    enabled = details != null && targetEpisode != null
                                ) {
                                    if (details != null && targetEpisode != null) {
                                        onPlayEpisode(details, targetEpisode, episodes, false)
                                    }
                                }
                            }
                            if (hasEpisodeResume && targetEpisode != null) {
                                item("restart_ep") {
                                    TvButton(
                                        text = "Von vorne",
                                        pill = useModernPosterHeader,
                                        symbol = TvSymbol.REPLAY,
                                        enabled = details != null
                                    ) {
                                        details?.let { onPlayEpisode(it, targetEpisode, episodes, true) }
                                    }
                                }
                            }
                            item("sources_ep") {
                                TvButton(
                                    text = if (epCode != null) "Quellen ($epCode)" else "Quellen",
                                    pill = useModernPosterHeader,
                                    symbol = TvSymbol.SOURCES,
                                    enabled = details != null && targetEpisode != null
                                ) {
                                    if (details != null && targetEpisode != null) {
                                        onPickEpisodeSources(details, targetEpisode, episodes)
                                    }
                                }
                            }
                        }

                        if (primaryTrailer != null) {
                            item("trailer") {
                                TvButton(
                                    text = "Trailer",
                                    pill = useModernPosterHeader,
                                    symbol = TvSymbol.TRAILER
                                ) {
                                    onWatchTrailer(primaryTrailer)
                                }
                            }
                        }

                        if (libItem != null) {
                            item("watchlist") {
                                TvButton(
                                    text = if (savedInWatchlist) "Auf Merkliste" else "Merken",
                                    selected = savedInWatchlist,
                                    pill = useModernPosterHeader,
                                    symbol = if (savedInWatchlist) TvSymbol.CHECK else TvSymbol.BOOKMARK
                                ) {
                                    onToggleWatchlist(libItem)
                                }
                            }
                        }

                        val removableProgressItem = when {
                            activeKind == MediaKind.MOVIE && movieProgress != null -> libItem
                            activeKind == MediaKind.SERIES && targetEpProgress != null && details != null && targetEpisode != null ->
                                targetEpisode.toLibraryItem(details)
                            else -> null
                        }
                        if (removableProgressItem != null) {
                            item("remove_prog") {
                                TvButton(
                                    text = "Aus Verlauf",
                                    pill = useModernPosterHeader,
                                    symbol = TvSymbol.TRASH
                                ) {
                                    onRemoveProgress(removableProgressItem)
                                }
                            }
                        }

                        item("back") {
                            TvButton(
                                text = "Zurück",
                                pill = useModernPosterHeader,
                                symbol = TvSymbol.CLOSE,
                                onClick = onBack
                            )
                        }
                    }

                    if (notice.isNotBlank()) {
                        TvGlassPill(text = notice, accent = true, textColor = tvPrimaryLight)
                    } else if (loadingDetails) {
                        TvLabel("Details werden geladen …", 14, color = tvSubtle)
                    }
                }
            }

            // Staffeln, interaktive Episoden-Vorschau & 16:9-Episodenleiste
            if (activeKind == MediaKind.SERIES && details != null && details.seasons.isNotEmpty()) {
                item("seasons") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(17.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(tvProgressGradient)
                            )
                            TvLabel("Staffeln & Episoden", 21, weight = FontWeight.Bold)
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

                        // Gläserne Episoden-Vorschau für die aktuell fokussierte Folge
                        targetEpisode?.let { previewEp ->
                            val epCode = PlayerFormatters.episodeCode(previewEp.seasonNumber, previewEp.episodeNumber).orEmpty()
                            val epRuntime = PlayerFormatters.formatRuntimeMinutes(previewEp.runtimeMinutes)
                            val epMeta = listOfNotNull(
                                epCode.takeIf(String::isNotBlank),
                                epRuntime,
                                previewEp.airDate.takeIf(String::isNotBlank)
                            ).joinToString("  ·  ")
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 760.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(tvSurfaceGlass)
                                    .border(1.dp, tvBorder.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    TvLabel(
                                        previewEp.name.ifBlank { "Folge ${previewEp.episodeNumber}" },
                                        size = 16,
                                        weight = FontWeight.Bold
                                    )
                                    if (epMeta.isNotBlank()) {
                                        TvLabel(epMeta, 12, color = tvPrimaryLight, weight = FontWeight.Medium)
                                    }
                                }
                                if (previewEp.overview.isNotBlank()) {
                                    TvLabel(previewEp.overview, 14, color = tvMuted, lines = 2)
                                }
                            }
                        }

                        if (episodes.isNotEmpty()) {
                            LazyRow(
                                Modifier.focusGroup(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                contentPadding = PaddingValues(vertical = 8.dp)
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
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(17.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(tvProgressGradient)
                            )
                            TvLabel("Besetzung", 21, weight = FontWeight.Bold)
                        }
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            itemsIndexed(details.cast.take(14), key = { _, c -> c.id }) { _, member ->
                                Column(
                                    Modifier
                                        .width(114.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(tvSurfaceGlass)
                                        .border(1.dp, tvBorder.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                                        .padding(10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .size(72.dp)
                                            .clip(CircleShape)
                                            .background(tvPanel)
                                            .border(1.5.dp, tvBorder, CircleShape)
                                    ) {
                                        TvArtwork(member.profileUrl, Modifier.fillMaxSize())
                                    }
                                    TvLabel(member.name, 12, color = tvText, weight = FontWeight.Bold)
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
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                Modifier
                                    .width(3.dp)
                                    .height(17.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(tvProgressGradient)
                            )
                            TvLabel("Ähnliche Titel", 21, weight = FontWeight.Bold)
                        }
                        LazyRow(
                            Modifier.focusGroup(),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            itemsIndexed(details.similar.take(18), key = { _, item -> item.stableKey }) { _, item ->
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
 * Premium Deluxe D-Pad-Quellen-Picker mit animiertem Fortschrittsbalken und ehrlicher Anbieter-Diagnose.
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
    var activeVerificationUrl by remember { mutableStateOf<String?>(null) }
    var activeVerificationLabel by remember { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val firstFocus = remember { FocusRequester() }
        LaunchedEffect(update.sources.isNotEmpty(), update.isLoading) {
            withFrameNanos { }
            firstFocus.tryFocus()
        }

        val targetFraction = if (update.totalProviders > 0) {
            (update.checkedProviders.toFloat() / update.totalProviders.toFloat()).coerceIn(0f, 1f)
        } else 1f
        val animatedProgress by animateFloatAsState(targetFraction, tween(240), label = "sourceProgress")

        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 42.dp, vertical = 28.dp)
        ) {
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .widthIn(min = 460.dp, max = 600.dp)
                    .fillMaxWidth(0.62f)
                    .shadow(24.dp, RoundedCornerShape(20.dp), ambientColor = tvPrimary, spotColor = tvPrimaryDeep)
                    .clip(RoundedCornerShape(20.dp))
                    .background(tvSurface)
                    .border(1.dp, tvBorder, RoundedCornerShape(20.dp))
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TvLabel("Stream-Quellen", 26, weight = FontWeight.Bold)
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
                            "${update.sources.size} abspielbare Quellen gefunden (${update.checkedProviders}/${update.totalProviders} Anbieter)"
                        else ->
                            "Keine abspielbaren Streams gefunden (${update.checkedProviders}/${update.totalProviders} Anbieter)"
                    }
                    TvLabel(
                        progressText,
                        size = 13,
                        color = if (update.sources.isNotEmpty()) tvPrimaryLight else if (update.isLoading) tvMuted else tvWarning,
                        weight = FontWeight.Medium
                    )
                    if (update.totalProviders > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(tvPanel)
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedProgress)
                                    .background(tvProgressGradient)
                            )
                        }
                    }
                }

                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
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
                        val gate = update.fallbackGate
                        item("empty-hint") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(tvBackground.copy(alpha = 0.72f))
                                    .border(
                                        1.dp,
                                        if (gate != null) tvWarning.copy(alpha = 0.65f) else tvBorder,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(14.dp)
                            ) {
                                TvLabel(
                                    gate?.userMessage()
                                        ?: "Tipp: Falls viele Anbieter als blockiert oder nicht erreichbar markiert sind, wechsle in den Einstellungen unter Netzwerk & DNS auf Cloudflare oder Quad9 DoH.",
                                    size = 13,
                                    color = if (gate != null) tvText else tvMuted,
                                    lines = 4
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

                val verifyGate = if (!update.isLoading && update.sources.isEmpty()) update.fallbackGate else null
                val verifyUrl = verifyGate?.verificationUrl
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!verifyUrl.isNullOrBlank()) {
                        TvButton(
                            text = "Prüfung öffnen",
                            modifier = Modifier.focusRequester(firstFocus),
                            primary = true,
                            symbol = TvSymbol.SHIELD,
                            onClick = {
                                activeVerificationLabel = verifyGate.providerNames.joinToString(", ").ifBlank { "Anbieter" }
                                activeVerificationUrl = verifyUrl
                            }
                        )
                    }
                    if (!update.isLoading) {
                        TvButton(
                            text = "Erneut suchen",
                            modifier = if (update.sources.isEmpty() && verifyUrl.isNullOrBlank()) Modifier.focusRequester(firstFocus) else Modifier,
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

    activeVerificationUrl?.let { url ->
        TvBrowserVerificationDialog(
            providerLabel = activeVerificationLabel,
            verificationUrl = url,
            onVerified = {
                activeVerificationUrl = null
                onRetry()
            },
            onDismiss = { activeVerificationUrl = null }
        )
    }
}

@Composable
private fun SourceRowItem(
    source: ResolvedMediaSource,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, tween(110), label = "srcScale")
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .fillMaxWidth()
            .scale(scale)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) tvPlayFill else tvPanel)
            .border(if (focused) 2.dp else 1.dp, if (focused) tvPrimaryLight else tvBorder, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (focused) tvPrimaryDeep else tvPrimary.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            ArcticIcon(
                TvSymbol.PLAY,
                color = if (focused) tvText else tvPrimaryLight,
                size = 13
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
                            .background(if (focused) tvPrimaryDeep else tvPrimary.copy(alpha = 0.28f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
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
        ProviderCheckOutcome.LOGIN_REQUIRED -> (result.detail ?: "Login erforderlich") to tvWarning
        ProviderCheckOutcome.CAPTCHA_REQUIRED -> (result.detail ?: "CAPTCHA erforderlich") to tvWarning
        ProviderCheckOutcome.MATCH_NO_STREAMS -> (result.detail ?: "Hoster nicht auflösbar") to tvWarning
        ProviderCheckOutcome.NO_MATCH -> (result.detail ?: "Kein Treffer") to tvSubtle
        ProviderCheckOutcome.UNREACHABLE -> (result.detail ?: "Nicht erreichbar") to tvError
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tvBackground.copy(alpha = 0.62f))
            .border(0.8.dp, tvBorder.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 13.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TvLabel(result.providerName, 13, color = tvMuted, weight = FontWeight.Medium)
        TvLabel(statusText, 12, color = statusColor, weight = FontWeight.Bold)
    }
}
