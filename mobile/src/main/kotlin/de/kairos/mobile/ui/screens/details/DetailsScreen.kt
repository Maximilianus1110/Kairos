package de.kairos.mobile.ui.screens.details

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.ContentRail
import de.kairos.mobile.ui.components.ErrorStateView
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.components.KairosProgressBar
import de.kairos.mobile.ui.components.KairosSecondaryButton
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
                    // Randloses Backdrop + Header-Metadaten + Aktionsleiste
                    item(key = "hero_header") {
                        DetailsHeroHeader(
                            details = details,
                            inWatchlist = state.inWatchlist,
                            hasResume = state.resumeProgress != null,
                            isResolving = state.isQuickResolving,
                            resolutionNotice = state.resolutionNotice,
                            onPlay = { viewModel.onPrimaryPlay(fromStart = false, onOpenPlayer = onOpenPlayer) },
                            onPlayFromStart = { viewModel.onPrimaryPlay(fromStart = true, onOpenPlayer = onOpenPlayer) },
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
                                val progress = state.episodeProgress["${episode.seasonNumber}:${episode.episodeNumber}"]
                                EpisodeRowCard(
                                    episode = episode,
                                    progress = progress,
                                    onPlay = {
                                        viewModel.onPlayEpisode(episode, fromStart = false, onOpenPlayer = onOpenPlayer)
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
                onRetry = viewModel::retrySourcePicker,
                onDismiss = viewModel::dismissSourcePicker
            )
        }
    }
}

@Composable
private fun DetailsHeroHeader(
    details: TmdbDetails,
    inWatchlist: Boolean,
    hasResume: Boolean,
    isResolving: Boolean,
    resolutionNotice: String?,
    onPlay: () -> Unit,
    onPlayFromStart: () -> Unit,
    onOpenSources: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onOpenTrailer: (() -> Unit)?
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // Randloses Backdrop mit Verlauf in #070B12
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 11f)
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
                    .background(KairosColors.BackdropScrim)
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Sm),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = details.title,
                    style = KairosTextStyles.Hero,
                    color = KairosColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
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

        // Aktionsbereich: weißer Abspielen-Button über volle Breite, darunter Quellen / Merkliste / Trailer
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            KairosPrimaryButton(
                text = when {
                    isResolving -> stringResource(R.string.details_resolving_stream)
                    hasResume -> stringResource(R.string.details_resume)
                    else -> stringResource(R.string.details_play)
                },
                icon = Icons.Filled.PlayArrow,
                loading = isResolving,
                onClick = onPlay,
                modifier = Modifier.fillMaxWidth()
            )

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

            if (!resolutionNotice.isNullOrBlank()) {
                Text(
                    text = resolutionNotice,
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.Error
                )
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: TmdbEpisode,
    progress: LibraryProgress?,
    onPlay: () -> Unit,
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
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            Box(
                modifier = Modifier
                    .width(126.dp)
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
            }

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
        SkeletonBox(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 11f),
            shape = KairosShapes.Poster
        )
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
