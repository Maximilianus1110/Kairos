package de.kairos.mobile.ui.screens.details

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import de.kairos.mobile.R
import de.kairos.mobile.downloads.DownloadEntry
import de.kairos.mobile.downloads.KairosDownloadStatus
import de.kairos.mobile.downloads.episodeDownloadKey
import de.kairos.mobile.ui.components.ContentRail
import de.kairos.mobile.ui.components.ErrorStateView
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.components.KairosProgressBar
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.components.MobileTitleOrLogo
import de.kairos.mobile.ui.components.PosterCard
import de.kairos.mobile.ui.components.SkeletonBox
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.CastMember
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.player.PlayerFormatters
import de.kairos.tv.LibraryProgress
import java.util.Locale

/**
 * Film- und Seriendetails gemäß DESIGN.md Abschnitt 7.2 & 7.3.
 */
@Composable
fun DetailsScreen(
    viewModel: DetailsViewModel,
    onBack: () -> Unit,
    onOpenDetails: (MediaKind, Int) -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var synopsisExpanded by rememberSaveable { mutableStateOf(false) }
    var seasonDropdownExpanded by remember { mutableStateOf(false) }
    var pendingDeleteDownload by remember { mutableStateOf<DownloadEntry?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
    ) {
        when {
            state.isLoading -> {
                DetailsSkeleton()
            }

            state.errorMessage != null || state.details == null -> {
                ErrorStateView(
                    message = state.errorMessage ?: stringResource(R.string.state_error_generic),
                    onRetry = viewModel::loadDetails,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            else -> {
                val details = state.details!!
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = KairosSpacing.Xl),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Lg)
                ) {
                    // Randloses Backdrop + ClearLogo + Metadaten + Aktionsleiste
                    item(key = "hero_header") {
                        DetailsHeroHeader(
                            details = details,
                            logoUrl = state.logoUrl,
                            inWatchlist = state.inWatchlist,
                            hasResume = state.resumeProgress != null,
                            movieDownload = state.movieDownload,
                            isResolvingMovieDownload = state.resolvingDownloadKey == DetailsViewModel.MOVIE_DOWNLOAD_KEY,
                            isResolving = state.isQuickResolving,
                            resolutionNotice = state.resolutionNotice,
                            downloadFeedback = state.downloadFeedback,
                            onDismissDownloadFeedback = viewModel::clearDownloadFeedback,
                            onPlay = { viewModel.onPrimaryPlay(fromStart = false, onOpenPlayer = onOpenPlayer) },
                            onPlayFromStart = { viewModel.onPrimaryPlay(fromStart = true, onOpenPlayer = onOpenPlayer) },
                            onDownloadMovie = {
                                val existing = state.movieDownload
                                if (existing?.isOfflinePlayable == true) {
                                    pendingDeleteDownload = existing
                                } else {
                                    viewModel.downloadMovie()
                                }
                            },
                            onOpenSources = {
                                val targetEp = if (details.kind == MediaKind.SERIES) viewModel.findContinueEpisode() else null
                                viewModel.openSourcePicker(targetEp)
                            },
                            onToggleWatchlist = viewModel::toggleWatchlist,
                            onOpenTrailer = details.trailers.firstOrNull()?.let { trailer ->
                                {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(trailer.watchUrl)))
                                    }
                                }
                            }
                        )
                    }

                    // Synopsis mit Mehr-anzeigen
                    if (details.overview.isNotBlank()) {
                        item(key = "synopsis") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = KairosSpacing.ScreenHorizontal),
                                verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                            ) {
                                Text(
                                    text = stringResource(R.string.details_synopsis),
                                    style = KairosTextStyles.SectionTitle,
                                    color = KairosColors.TextPrimary,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Text(
                                    text = details.overview,
                                    style = KairosTextStyles.Body,
                                    color = KairosColors.TextSecondary,
                                    maxLines = if (synopsisExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (details.overview.length > 160) {
                                    Text(
                                        text = stringResource(
                                            if (synopsisExpanded) R.string.action_show_less else R.string.action_show_more
                                        ),
                                        style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.SemiBold),
                                        color = KairosColors.Primary,
                                        modifier = Modifier.clickable { synopsisExpanded = !synopsisExpanded }
                                    )
                                }
                                if (details.directors.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${stringResource(R.string.details_director)}: ${details.directors.joinToString()}",
                                        style = KairosTextStyles.Metadata,
                                        color = KairosColors.TextMuted
                                    )
                                }
                            }
                        }
                    }

                    // Staffel-Dropdown & Episodenliste bei Serien
                    if (details.kind == MediaKind.SERIES && details.seasons.isNotEmpty()) {
                        item(key = "season_selector") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = KairosSpacing.ScreenHorizontal),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.details_episodes),
                                    style = KairosTextStyles.SectionTitle,
                                    color = KairosColors.TextPrimary,
                                    modifier = Modifier.semantics { heading() }
                                )
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .clip(KairosShapes.Button)
                                            .background(KairosColors.SurfaceElevated)
                                            .border(1.dp, KairosColors.Border, KairosShapes.Button)
                                            .clickable { seasonDropdownExpanded = true }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.details_season_format, state.selectedSeason),
                                            style = KairosTextStyles.Button,
                                            color = KairosColors.TextPrimary
                                        )
                                        Icon(
                                            imageVector = Icons.Outlined.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = KairosColors.TextSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = seasonDropdownExpanded,
                                        onDismissRequest = { seasonDropdownExpanded = false },
                                        containerColor = KairosColors.SurfaceElevated
                                    ) {
                                        details.seasons.forEach { season ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "${stringResource(R.string.details_season_format, season.seasonNumber)} (${season.episodeCount})",
                                                        color = if (season.seasonNumber == state.selectedSeason) {
                                                            KairosColors.PrimaryLight
                                                        } else {
                                                            KairosColors.TextPrimary
                                                        }
                                                    )
                                                },
                                                onClick = {
                                                    seasonDropdownExpanded = false
                                                    viewModel.selectSeason(season.seasonNumber)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (state.isEpisodesLoading) {
                            item(key = "episodes_loading") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(KairosSpacing.Lg),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = KairosColors.Primary)
                                }
                            }
                        } else {
                            items(state.episodes, key = { "ep_${it.seasonNumber}_${it.episodeNumber}" }) { episode ->
                                val epKey = episodeDownloadKey(episode.seasonNumber, episode.episodeNumber)
                                val progress = state.episodeProgress[epKey]
                                val epDownload = state.episodeDownloads[epKey]
                                EpisodeRowCard(
                                    episode = episode,
                                    progress = progress,
                                    download = epDownload,
                                    isResolvingDownload = state.resolvingDownloadKey == epKey,
                                    onPlay = {
                                        viewModel.onPlayEpisode(episode, fromStart = false, onOpenPlayer = onOpenPlayer)
                                    },
                                    onDownloadAction = { viewModel.downloadEpisode(episode) },
                                    onDeleteDownload = {
                                        if (epDownload != null) {
                                            pendingDeleteDownload = epDownload
                                        }
                                    },
                                    onOpenSources = { viewModel.openSourcePicker(episode) },
                                    modifier = Modifier.padding(horizontal = KairosSpacing.ScreenHorizontal)
                                )
                            }
                        }
                    }

                    // Besetzung
                    if (details.cast.isNotEmpty()) {
                        item(key = "cast_rail") {
                            ContentRail(title = stringResource(R.string.details_cast)) {
                                items(details.cast, key = { "cast_${it.id}" }) { member ->
                                    CastCard(member = member)
                                }
                            }
                        }
                    }

                    // Ähnliche Titel
                    if (details.similar.isNotEmpty()) {
                        item(key = "similar_rail") {
                            ContentRail(title = stringResource(R.string.details_similar)) {
                                items(details.similar, key = { "sim_${it.stableKey}" }) { item ->
                                    PosterCard(
                                        title = item.title,
                                        posterUrl = item.posterUrl,
                                        subtitle = item.year.takeIf(String::isNotBlank),
                                        onClick = { onOpenDetails(item.kind, item.id) },
                                        modifier = Modifier.width(120.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Schwebender Zurück-Button über dem randlosen Backdrop
        KairosIconButton(
            icon = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = stringResource(R.string.action_back),
            onClick = onBack,
            containerColor = KairosColors.Background.copy(alpha = 0.64f),
            borderColor = KairosColors.Border.copy(alpha = 0.6f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = KairosSpacing.Sm, top = KairosSpacing.Xs)
        )

        // Quellenwahl-Bottom-Sheet
        val sheetUpdate = state.sourceUpdate
        val sheetTitle = state.sourceSheetTargetTitle
        if (sheetUpdate != null && sheetTitle != null) {
            SourcePickerSheet(
                title = sheetTitle,
                posterUrl = state.details?.posterUrl,
                update = sheetUpdate,
                onSelectSource = { source -> viewModel.playSelectedSource(source, onOpenPlayer) },
                onDownloadSource = { source -> viewModel.downloadSpecificSource(source) },
                onRetry = viewModel::retrySourcePicker,
                onDismiss = viewModel::dismissSourcePicker
            )
        }

        // Bestätigungsdialog zum Entfernen eines Offline-Downloads
        pendingDeleteDownload?.let { entry ->
            val label = entry.metadata.subtitle?.takeIf(String::isNotBlank)?.let {
                "${entry.metadata.title} · $it"
            } ?: entry.metadata.title
            AlertDialog(
                onDismissRequest = { pendingDeleteDownload = null },
                containerColor = KairosColors.SurfaceElevated,
                title = {
                    Text(
                        text = stringResource(R.string.download_delete_confirm_title),
                        style = KairosTextStyles.SectionTitle,
                        color = KairosColors.TextPrimary
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.download_delete_confirm_message, label),
                        style = KairosTextStyles.Body,
                        color = KairosColors.TextSecondary
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.removeDownload(entry.downloadId)
                            pendingDeleteDownload = null
                        }
                    ) {
                        Text(
                            text = stringResource(R.string.download_delete_confirm_action),
                            style = KairosTextStyles.Button,
                            color = KairosColors.Error
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteDownload = null }) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = KairosTextStyles.Button,
                            color = KairosColors.TextSecondary
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun DetailsHeroHeader(
    details: TmdbDetails,
    logoUrl: String?,
    inWatchlist: Boolean,
    hasResume: Boolean,
    movieDownload: DownloadEntry?,
    isResolvingMovieDownload: Boolean,
    isResolving: Boolean,
    resolutionNotice: String?,
    downloadFeedback: String?,
    onDismissDownloadFeedback: () -> Unit,
    onPlay: () -> Unit,
    onPlayFromStart: () -> Unit,
    onDownloadMovie: () -> Unit,
    onOpenSources: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onOpenTrailer: (() -> Unit)?
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Höheres randloses Backdrop mit fein abgestimmtem Verlauf in #070B12 (geklemmt auf 380–520 dp)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val bannerHeight = (maxWidth / 0.86f).coerceIn(380.dp, 520.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeight)
                    .background(KairosColors.Surface)
            ) {
                val artwork = details.backdropUrl ?: details.posterUrl
                if (!artwork.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(artwork)
                            .crossfade(300)
                            .build(),
                        contentDescription = details.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(KairosColors.DetailsBackdropScrim)
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MobileTitleOrLogo(
                        title = details.title,
                        logoUrl = logoUrl,
                        modifier = Modifier.fillMaxWidth(),
                        maxLogoWidth = 280.dp,
                        maxLogoHeight = 84.dp,
                        textStyle = KairosTextStyles.Hero,
                        maxLines = 2
                    )

                    val metaParts = buildList {
                        if (details.year.isNotBlank()) add(details.year)
                        details.certification?.let(::add)
                        PlayerFormatters.formatRuntimeMinutes(details.runtimeMinutes)?.let(::add)
                        if (details.voteAverage > 0.0) {
                            add(String.format(Locale.GERMAN, "★ %.1f", details.voteAverage))
                        }
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextSecondary
                        )
                    }
                    if (details.genres.isNotEmpty()) {
                        Text(
                            text = details.genres.take(4).joinToString(" · "),
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextMuted
                        )
                    }
                }
            }
        }

        // Aktionsbereich gemäß DESIGN.md §7.2:
        // Weißer Abspielen-Button über volle Breite, darunter Download + Merkliste (Filme) bzw. Quellen + Merkliste (Serien)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            val movieOfflineReady = details.kind == MediaKind.MOVIE && movieDownload?.isOfflinePlayable == true
            KairosPrimaryButton(
                text = when {
                    isResolving -> stringResource(R.string.details_resolving_stream)
                    hasResume -> stringResource(R.string.details_resume)
                    movieOfflineReady -> stringResource(R.string.download_action_play_offline)
                    else -> stringResource(R.string.details_play)
                },
                icon = Icons.Filled.PlayArrow,
                loading = isResolving,
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth()
            )

            if (details.kind == MediaKind.MOVIE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                ) {
                    MovieDownloadButton(
                        download = movieDownload,
                        isResolving = isResolvingMovieDownload,
                        onClick = onDownloadMovie,
                        modifier = Modifier.weight(1f)
                    )
                    KairosSecondaryButton(
                        text = stringResource(
                            if (inWatchlist) R.string.details_watchlist_remove else R.string.details_watchlist_add
                        ),
                        icon = if (inWatchlist) Icons.Outlined.Check else Icons.Outlined.Add,
                        selected = inWatchlist,
                        onClick = onToggleWatchlist,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                ) {
                    KairosSecondaryButton(
                        text = stringResource(R.string.details_sources),
                        icon = Icons.Outlined.Tune,
                        onClick = onOpenSources,
                        modifier = Modifier.weight(1f)
                    )
                    if (onOpenTrailer != null) {
                        KairosSecondaryButton(
                            text = stringResource(R.string.details_trailer),
                            icon = Icons.Outlined.PlayCircleOutline,
                            onClick = onOpenTrailer,
                            modifier = Modifier.weight(1f)
                        )
                    } else if (hasResume) {
                        KairosSecondaryButton(
                            text = stringResource(R.string.details_from_start),
                            icon = Icons.Outlined.Replay,
                            onClick = onPlayFromStart,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (hasResume && onOpenTrailer != null) {
                    KairosSecondaryButton(
                        text = stringResource(R.string.details_from_start),
                        icon = Icons.Outlined.Replay,
                        onClick = onPlayFromStart,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                ) {
                    KairosSecondaryButton(
                        text = stringResource(R.string.details_sources),
                        icon = Icons.Outlined.Tune,
                        onClick = onOpenSources,
                        modifier = Modifier.weight(1f)
                    )
                    KairosSecondaryButton(
                        text = stringResource(
                            if (inWatchlist) R.string.details_watchlist_remove else R.string.details_watchlist_add
                        ),
                        icon = if (inWatchlist) Icons.Outlined.Check else Icons.Outlined.Add,
                        selected = inWatchlist,
                        onClick = onToggleWatchlist,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (hasResume || onOpenTrailer != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                    ) {
                        if (hasResume) {
                            KairosSecondaryButton(
                                text = stringResource(R.string.details_from_start),
                                icon = Icons.Outlined.Replay,
                                onClick = onPlayFromStart,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (onOpenTrailer != null) {
                            KairosSecondaryButton(
                                text = stringResource(R.string.details_trailer),
                                icon = Icons.Outlined.PlayCircleOutline,
                                onClick = onOpenTrailer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            if (!resolutionNotice.isNullOrBlank()) {
                Text(
                    text = resolutionNotice,
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.Error
                )
            }

            if (!downloadFeedback.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KairosShapes.Button)
                        .background(KairosColors.Error.copy(alpha = 0.14f))
                        .border(1.dp, KairosColors.Error.copy(alpha = 0.45f), KairosShapes.Button)
                        .padding(start = KairosSpacing.Sm, end = KairosSpacing.Xxs, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = KairosColors.Error,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = downloadFeedback,
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    KairosIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_close),
                        onClick = onDismissDownloadFeedback,
                        tint = KairosColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MovieDownloadButton(
    download: DownloadEntry?,
    isResolving: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = download?.status
    val isBusy = isResolving || status == KairosDownloadStatus.REMOVING
    val containerColor = when (status) {
        KairosDownloadStatus.COMPLETED -> KairosColors.Success.copy(alpha = 0.14f)
        KairosDownloadStatus.DOWNLOADING,
        KairosDownloadStatus.QUEUED -> KairosColors.Primary.copy(alpha = 0.16f)
        KairosDownloadStatus.PAUSED -> KairosColors.Warning.copy(alpha = 0.14f)
        KairosDownloadStatus.FAILED -> KairosColors.Error.copy(alpha = 0.14f)
        else -> KairosColors.SurfaceElevated
    }
    val borderColor = when (status) {
        KairosDownloadStatus.COMPLETED -> KairosColors.Success.copy(alpha = 0.6f)
        KairosDownloadStatus.DOWNLOADING,
        KairosDownloadStatus.QUEUED -> KairosColors.Primary
        KairosDownloadStatus.PAUSED -> KairosColors.Warning.copy(alpha = 0.6f)
        KairosDownloadStatus.FAILED -> KairosColors.Error.copy(alpha = 0.6f)
        else -> KairosColors.Border
    }
    val contentColor = when (status) {
        KairosDownloadStatus.COMPLETED -> KairosColors.Success
        KairosDownloadStatus.DOWNLOADING,
        KairosDownloadStatus.QUEUED -> KairosColors.PrimaryLight
        KairosDownloadStatus.PAUSED -> KairosColors.Warning
        KairosDownloadStatus.FAILED -> KairosColors.Error
        else -> KairosColors.TextPrimary
    }
    val label = when {
        isResolving -> stringResource(R.string.download_status_resolving)
        status == KairosDownloadStatus.QUEUED -> stringResource(R.string.download_status_queued)
        status == KairosDownloadStatus.DOWNLOADING -> stringResource(
            R.string.download_status_downloading_percent,
            download.roundedPercent
        )
        status == KairosDownloadStatus.PAUSED ->
            "${stringResource(R.string.download_status_paused)} · ${download.roundedPercent} %"
        status == KairosDownloadStatus.COMPLETED -> stringResource(R.string.download_status_completed)
        status == KairosDownloadStatus.FAILED -> stringResource(R.string.download_action_retry)
        status == KairosDownloadStatus.REMOVING -> stringResource(R.string.download_status_removing)
        else -> stringResource(R.string.download_action_start)
    }

    Surface(
        onClick = onClick,
        enabled = !isBusy,
        shape = KairosShapes.Button,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                when {
                    isBusy || status == KairosDownloadStatus.QUEUED -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = contentColor
                        )
                    }
                    status == KairosDownloadStatus.DOWNLOADING -> {
                        Icon(
                            imageVector = Icons.Outlined.Pause,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    status == KairosDownloadStatus.PAUSED -> {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    status == KairosDownloadStatus.COMPLETED -> {
                        Icon(
                            imageVector = Icons.Outlined.DownloadDone,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    status == KairosDownloadStatus.FAILED -> {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                Spacer(Modifier.width(KairosSpacing.Xs))
                Text(
                    text = label,
                    style = KairosTextStyles.Button,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (download != null && (status == KairosDownloadStatus.DOWNLOADING || status == KairosDownloadStatus.PAUSED)) {
                KairosProgressBar(
                    progress = download.normalizedFraction,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: TmdbEpisode,
    progress: LibraryProgress?,
    download: DownloadEntry?,
    isResolvingDownload: Boolean,
    onPlay: () -> Unit,
    onDownloadAction: () -> Unit,
    onDeleteDownload: () -> Unit,
    onOpenSources: () -> Unit,
    modifier: Modifier = Modifier
) {
    val seen = progress?.seen == true
    val fraction = progress?.takeIf { !it.seen && it.progressPercent > 0.5 }
        ?.let { (it.progressPercent / 100.0).toFloat() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(KairosShapes.Card)
            .background(KairosColors.Surface)
            .clickable(onClick = onPlay)
            .padding(KairosSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
        ) {
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .aspectRatio(16f / 9f)
                    .clip(KairosShapes.Poster)
                    .background(KairosColors.SurfaceElevated)
            ) {
                if (!episode.stillUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(episode.stillUrl)
                            .crossfade(200)
                            .build(),
                        contentDescription = episode.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(KairosColors.Background.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = KairosColors.PlayButton,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (fraction != null) {
                    KairosProgressBar(
                        progress = fraction,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.details_episode_label, episode.seasonNumber, episode.episodeNumber),
                        style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.SemiBold),
                        color = KairosColors.Primary
                    )
                    episode.runtimeMinutes?.let { mins ->
                        Text(
                            text = stringResource(R.string.details_minutes_format, mins),
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextMuted
                        )
                    }
                    if (seen) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = KairosColors.Success,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = stringResource(R.string.details_episode_seen),
                                style = KairosTextStyles.Navigation,
                                color = KairosColors.Success
                            )
                        }
                    }
                }
                Text(
                    text = episode.name,
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val downloadBadge = when {
                    isResolvingDownload -> stringResource(R.string.download_status_resolving) to KairosColors.PrimaryLight
                    download?.status == KairosDownloadStatus.QUEUED ->
                        stringResource(R.string.download_status_queued) to KairosColors.TextSecondary
                    download?.status == KairosDownloadStatus.DOWNLOADING ->
                        stringResource(R.string.download_status_downloading_percent, download.roundedPercent) to KairosColors.PrimaryLight
                    download?.status == KairosDownloadStatus.PAUSED ->
                        "${stringResource(R.string.download_status_paused)} · ${download.roundedPercent} %" to KairosColors.Warning
                    download?.status == KairosDownloadStatus.COMPLETED ->
                        stringResource(R.string.download_status_completed) to KairosColors.Success
                    download?.status == KairosDownloadStatus.FAILED ->
                        stringResource(R.string.download_status_failed) to KairosColors.Error
                    else -> null
                }
                if (downloadBadge != null) {
                    Text(
                        text = downloadBadge.first,
                        style = KairosTextStyles.Navigation.copy(fontWeight = FontWeight.Medium),
                        color = downloadBadge.second,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            EpisodeDownloadButton(
                download = download,
                isResolving = isResolvingDownload,
                onAction = onDownloadAction,
                onDelete = onDeleteDownload
            )

            KairosIconButton(
                icon = Icons.Outlined.Tune,
                contentDescription = stringResource(R.string.details_sources),
                onClick = onOpenSources,
                tint = KairosColors.TextSecondary
            )
        }

        if (episode.overview.isNotBlank()) {
            Text(
                text = episode.overview,
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EpisodeDownloadButton(
    download: DownloadEntry?,
    isResolving: Boolean,
    onAction: () -> Unit,
    onDelete: () -> Unit
) {
    when {
        isResolving || download?.status == KairosDownloadStatus.REMOVING -> {
            Box(
                modifier = Modifier.size(KairosSpacing.TouchTargetMin),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = KairosColors.Primary
                )
            }
        }

        download == null -> {
            KairosIconButton(
                icon = Icons.Outlined.Download,
                contentDescription = stringResource(R.string.download_action_start),
                onClick = onAction,
                tint = KairosColors.TextSecondary
            )
        }

        download.status == KairosDownloadStatus.QUEUED -> {
            val desc = stringResource(R.string.download_action_pause)
            Box(
                modifier = Modifier
                    .size(KairosSpacing.TouchTargetMin)
                    .clip(CircleShape)
                    .semantics { contentDescription = desc }
                    .clickable(role = Role.Button, onClick = onAction),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.dp,
                    color = KairosColors.Primary
                )
                Icon(
                    imageVector = Icons.Outlined.Pause,
                    contentDescription = null,
                    tint = KairosColors.PrimaryLight,
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        download.status == KairosDownloadStatus.DOWNLOADING -> {
            val desc = stringResource(R.string.download_action_pause)
            Box(
                modifier = Modifier
                    .size(KairosSpacing.TouchTargetMin)
                    .clip(CircleShape)
                    .semantics { contentDescription = desc }
                    .clickable(role = Role.Button, onClick = onAction),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { download.normalizedFraction },
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = KairosColors.Primary,
                    trackColor = KairosColors.Border
                )
                Icon(
                    imageVector = Icons.Outlined.Pause,
                    contentDescription = null,
                    tint = KairosColors.PrimaryLight,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        download.status == KairosDownloadStatus.PAUSED -> {
            val desc = stringResource(R.string.download_action_resume)
            Box(
                modifier = Modifier
                    .size(KairosSpacing.TouchTargetMin)
                    .clip(CircleShape)
                    .semantics { contentDescription = desc }
                    .clickable(role = Role.Button, onClick = onAction),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { download.normalizedFraction },
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 2.5.dp,
                    color = KairosColors.Warning,
                    trackColor = KairosColors.Border
                )
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = KairosColors.Warning,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        download.status == KairosDownloadStatus.COMPLETED -> {
            KairosIconButton(
                icon = Icons.Outlined.DownloadDone,
                contentDescription = stringResource(R.string.download_action_delete),
                onClick = onDelete,
                tint = KairosColors.Success
            )
        }

        download.status == KairosDownloadStatus.FAILED -> {
            KairosIconButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = stringResource(R.string.download_action_retry),
                onClick = onAction,
                tint = KairosColors.Error
            )
        }
    }
}

@Composable
private fun CastCard(member: CastMember) {
    Column(
        modifier = Modifier.width(86.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(KairosColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (!member.profileUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(member.profileUrl)
                        .crossfade(200)
                        .build(),
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    error = {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            tint = KairosColors.TextMuted
                        )
                    }
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = null,
                    tint = KairosColors.TextMuted
                )
            }
        }
        Text(
            text = member.name,
            style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.Medium),
            color = KairosColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (member.character.isNotBlank()) {
            Text(
                text = member.character,
                style = KairosTextStyles.Navigation,
                color = KairosColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DetailsSkeleton() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val bannerHeight = (maxWidth / 0.86f).coerceIn(380.dp, 520.dp)
            SkeletonBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeight),
                shape = KairosShapes.Poster
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = KairosSpacing.ScreenHorizontal),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            SkeletonBox(Modifier.fillMaxWidth().height(50.dp), shape = KairosShapes.Button)
            Row(horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
                SkeletonBox(Modifier.weight(1f).height(48.dp), shape = KairosShapes.Button)
                SkeletonBox(Modifier.weight(1f).height(48.dp), shape = KairosShapes.Button)
            }
            SkeletonBox(Modifier.fillMaxWidth().height(84.dp), shape = KairosShapes.Card)
        }
    }
}
