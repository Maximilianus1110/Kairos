package de.kairos.mobile.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import de.kairos.mobile.downloads.DownloadEntry
import de.kairos.mobile.downloads.DownloadStorageSummary
import de.kairos.mobile.downloads.KairosDownloadStatus
import de.kairos.mobile.downloads.formatStorageBytes
import de.kairos.mobile.ui.components.EmptyStateView
import de.kairos.mobile.ui.components.KairosFilterChip
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosProgressBar
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.components.LandscapeCard
import de.kairos.mobile.ui.components.PosterCard
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.MediaKind
import de.kairos.shared.player.PlayerFormatters
import de.kairos.tv.LibraryItem

/**
 * Bibliothek gemäß DESIGN.md Abschnitt 7.5:
 * Header, Tabs „Meine Liste“, „Downloads“ und „Verlauf“, 2- oder 3-spaltiges Postergrid,
 * Offline-Downloads mit Speicherübersicht & Steuerung sowie Verlauf mit Fortsetzen & Entfernen.
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    watchlistGridState: LazyGridState,
    downloadsListState: LazyListState,
    historyListState: LazyListState,
    onOpenDetails: (MediaKind, Int) -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenDiscover: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingDeleteDownload by remember { mutableStateOf<DownloadEntry?>(null) }
    var confirmDeleteAllDownloads by remember { mutableStateOf(false) }

    fun openItem(item: LibraryItem) {
        val tmdbId = item.canonical?.showTmdb ?: item.canonical?.tmdb
        if (tmdbId != null) {
            val kind = if (item.mediaType == "series" || item.mediaType == "episode") {
                MediaKind.SERIES
            } else {
                MediaKind.MOVIE
            }
            onOpenDetails(kind, tmdbId)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = KairosSpacing.ScreenHorizontal,
                    end = KairosSpacing.Xs,
                    top = KairosSpacing.Md,
                    bottom = KairosSpacing.Sm
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.library_title),
                style = KairosTextStyles.ScreenTitle,
                color = KairosColors.TextPrimary
            )
            if (state.activeTab == LibraryTab.WATCHLIST) {
                KairosIconButton(
                    icon = if (state.compactGrid) Icons.Outlined.GridView else Icons.Outlined.ViewModule,
                    contentDescription = stringResource(R.string.library_grid_toggle),
                    onClick = viewModel::toggleCompactGrid
                )
            }
        }

        // Tabs gemäß DESIGN.md §7.5: Meine Liste, Downloads, Verlauf
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = KairosSpacing.ScreenHorizontal, vertical = KairosSpacing.Xs),
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
        ) {
            KairosFilterChip(
                label = stringResource(R.string.library_tab_watchlist),
                selected = state.activeTab == LibraryTab.WATCHLIST,
                onClick = { viewModel.selectTab(LibraryTab.WATCHLIST) }
            )
            KairosFilterChip(
                label = stringResource(R.string.library_tab_downloads),
                selected = state.activeTab == LibraryTab.DOWNLOADS,
                onClick = { viewModel.selectTab(LibraryTab.DOWNLOADS) }
            )
            KairosFilterChip(
                label = stringResource(R.string.library_tab_history),
                selected = state.activeTab == LibraryTab.HISTORY,
                onClick = { viewModel.selectTab(LibraryTab.HISTORY) }
            )
        }

        when (state.activeTab) {
            LibraryTab.WATCHLIST -> {
                if (state.watchlist.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.library_watchlist_empty_title),
                        subtitle = stringResource(R.string.library_watchlist_empty_hint),
                        icon = Icons.Outlined.BookmarkBorder,
                        actionLabel = stringResource(R.string.library_watchlist_empty_action),
                        onAction = onOpenDiscover
                    )
                } else {
                    LazyVerticalGrid(
                        state = watchlistGridState,
                        columns = GridCells.Fixed(if (state.compactGrid) 3 else 2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = KairosSpacing.ScreenHorizontal,
                            end = KairosSpacing.ScreenHorizontal,
                            top = KairosSpacing.Sm,
                            bottom = KairosSpacing.Xl
                        ),
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.CardGap),
                        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
                    ) {
                        items(state.watchlist, key = { "wl_${it.provider}_${it.id}" }) { item ->
                            PosterCard(
                                title = item.title,
                                posterUrl = item.artwork,
                                subtitle = item.year.takeIf(String::isNotBlank),
                                onClick = { openItem(item) }
                            )
                        }
                    }
                }
            }

            LibraryTab.DOWNLOADS -> {
                if (state.downloads.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.library_downloads_empty_title),
                        subtitle = stringResource(R.string.library_downloads_empty_hint),
                        icon = Icons.Outlined.DownloadForOffline,
                        actionLabel = stringResource(R.string.library_downloads_empty_action),
                        onAction = onOpenDiscover
                    )
                } else {
                    LazyColumn(
                        state = downloadsListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = KairosSpacing.ScreenHorizontal,
                            end = KairosSpacing.ScreenHorizontal,
                            top = KairosSpacing.Sm,
                            bottom = KairosSpacing.Xl
                        ),
                        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                    ) {
                        item(key = "downloads_storage_summary") {
                            DownloadsStorageSummaryCard(
                                summary = state.storageSummary,
                                onRequestDeleteAll = { confirmDeleteAllDownloads = true }
                            )
                        }
                        items(state.downloads, key = { "dl_${it.downloadId}" }) { entry ->
                            DownloadItemCard(
                                entry = entry,
                                onPlayOffline = {
                                    viewModel.playOfflineDownload(entry)
                                    onOpenPlayer()
                                },
                                onPause = { viewModel.pauseDownload(entry.downloadId) },
                                onResume = { viewModel.resumeDownload(entry.downloadId) },
                                onRetry = { viewModel.retryDownload(entry.downloadId) },
                                onRequestDelete = { pendingDeleteDownload = entry }
                            )
                        }
                    }
                }
            }

            LibraryTab.HISTORY -> {
                if (state.history.isEmpty()) {
                    EmptyStateView(
                        title = stringResource(R.string.library_history_empty_title),
                        subtitle = stringResource(R.string.library_history_empty_hint),
                        icon = Icons.Outlined.History,
                        actionLabel = stringResource(R.string.library_watchlist_empty_action),
                        onAction = onOpenDiscover
                    )
                } else {
                    LazyColumn(
                        state = historyListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = KairosSpacing.ScreenHorizontal,
                            end = KairosSpacing.ScreenHorizontal,
                            top = KairosSpacing.Sm,
                            bottom = KairosSpacing.Xl
                        ),
                        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
                    ) {
                        items(state.history, key = { "hist_${it.item.provider}_${it.item.id}" }) { row ->
                            val title = row.item.seriesTitle?.takeIf(String::isNotBlank) ?: row.item.title
                            val epCode = PlayerFormatters.episodeCode(row.item.season, row.item.episode)
                            val statusText = if (row.seen) {
                                stringResource(R.string.details_episode_seen)
                            } else {
                                PlayerFormatters.remainingMinutes(row.positionMs, row.durationMs)
                                    ?.let { stringResource(R.string.details_remaining_format, it) }
                            }
                            val subtitle = listOfNotNull(epCode, statusText).joinToString(" · ")
                            LandscapeCard(
                                title = title,
                                subtitle = subtitle.ifBlank { row.item.year.takeIf(String::isNotBlank) },
                                imageUrl = row.item.artwork,
                                progress = if (row.seen) 1f else (row.progressPercent / 100.0).toFloat(),
                                showPlayOverlay = true,
                                onRemove = { viewModel.removeFromHistory(row.item) },
                                onClick = { openItem(row.item) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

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

    if (confirmDeleteAllDownloads) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAllDownloads = false },
            containerColor = KairosColors.SurfaceElevated,
            title = {
                Text(
                    text = stringResource(R.string.download_delete_all_confirm_title),
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.download_delete_all_confirm_message,
                        formatStorageBytes(state.storageSummary.usedBytes)
                    ),
                    style = KairosTextStyles.Body,
                    color = KairosColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeAllDownloads()
                        confirmDeleteAllDownloads = false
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
                TextButton(onClick = { confirmDeleteAllDownloads = false }) {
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

@Composable
private fun DownloadsStorageSummaryCard(
    summary: DownloadStorageSummary,
    onRequestDeleteAll: () -> Unit
) {
    val countText = if (summary.totalCount == 1) {
        stringResource(R.string.download_storage_count_single)
    } else {
        stringResource(R.string.download_storage_count_plural, summary.totalCount)
    }
    val headerCounts = if (summary.activeCount > 0) {
        "$countText · ${stringResource(R.string.download_storage_active_count, summary.activeCount)}"
    } else {
        countText
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Card)
            .background(KairosColors.Surface)
            .border(1.dp, KairosColors.Border, KairosShapes.Card)
            .padding(KairosSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Storage,
                    contentDescription = null,
                    tint = KairosColors.Primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.download_storage_title),
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary,
                    modifier = Modifier.semantics { heading() }
                )
            }
            Text(
                text = headerCounts,
                style = KairosTextStyles.Metadata,
                color = KairosColors.PrimaryLight
            )
        }

        Text(
            text = stringResource(
                R.string.download_storage_summary_format,
                formatStorageBytes(summary.usedBytes),
                formatStorageBytes(summary.availableDeviceBytes)
            ),
            style = KairosTextStyles.Metadata,
            color = KairosColors.TextSecondary
        )

        KairosProgressBar(
            progress = summary.usageFraction,
            modifier = Modifier
                .fillMaxWidth()
                .clip(KairosShapes.Chip)
        )

        KairosSecondaryButton(
            text = stringResource(R.string.download_action_delete_all),
            icon = Icons.Outlined.DeleteOutline,
            onClick = onRequestDeleteAll,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun DownloadItemCard(
    entry: DownloadEntry,
    onPlayOffline: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val meta = entry.metadata
    val statusLabel = when (entry.status) {
        KairosDownloadStatus.QUEUED -> stringResource(R.string.download_status_queued)
        KairosDownloadStatus.DOWNLOADING -> stringResource(
            R.string.download_status_downloading_percent,
            entry.roundedPercent
        )
        KairosDownloadStatus.PAUSED ->
            "${stringResource(R.string.download_status_paused)} · ${entry.roundedPercent} %"
        KairosDownloadStatus.COMPLETED -> stringResource(R.string.download_status_completed)
        KairosDownloadStatus.FAILED -> stringResource(R.string.download_status_failed)
        KairosDownloadStatus.REMOVING -> stringResource(R.string.download_status_removing)
    }
    val statusColor = when (entry.status) {
        KairosDownloadStatus.COMPLETED -> KairosColors.Success
        KairosDownloadStatus.DOWNLOADING -> KairosColors.PrimaryLight
        KairosDownloadStatus.PAUSED -> KairosColors.Warning
        KairosDownloadStatus.FAILED -> KairosColors.Error
        KairosDownloadStatus.QUEUED,
        KairosDownloadStatus.REMOVING -> KairosColors.TextSecondary
    }
    val sizeText = when {
        entry.contentLength > 0L && entry.status != KairosDownloadStatus.COMPLETED ->
            stringResource(
                R.string.download_size_progress_format,
                formatStorageBytes(entry.bytesDownloaded),
                formatStorageBytes(entry.contentLength)
            )
        entry.bytesDownloaded > 0L -> formatStorageBytes(entry.bytesDownloaded)
        else -> null
    }
    val statusLine = listOfNotNull(statusLabel, sizeText).joinToString(" · ")
    val subtitleLine = meta.subtitle?.takeIf(String::isNotBlank) ?: meta.year.takeIf(String::isNotBlank)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Card)
            .background(KairosColors.Surface)
            .border(1.dp, KairosColors.Border.copy(alpha = 0.7f), KairosShapes.Card)
            .then(
                if (entry.isOfflinePlayable) Modifier.clickable(onClick = onPlayOffline) else Modifier
            )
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
                    .width(104.dp)
                    .aspectRatio(16f / 9f)
                    .clip(KairosShapes.Poster)
                    .background(KairosColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (!meta.artworkUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(meta.artworkUrl)
                            .crossfade(200)
                            .build(),
                        contentDescription = meta.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = {
                            Icon(
                                imageVector = Icons.Outlined.Movie,
                                contentDescription = null,
                                tint = KairosColors.TextMuted,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Movie,
                        contentDescription = null,
                        tint = KairosColors.TextMuted,
                        modifier = Modifier.size(24.dp)
                    )
                }

                if (entry.isOfflinePlayable) {
                    Box(
                        modifier = Modifier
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
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = meta.title,
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitleLine.isNullOrBlank()) {
                    Text(
                        text = subtitleLine,
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = statusLine,
                    style = KairosTextStyles.Navigation.copy(fontWeight = FontWeight.Medium),
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                when (entry.status) {
                    KairosDownloadStatus.COMPLETED -> {
                        KairosIconButton(
                            icon = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.download_action_play_offline),
                            onClick = onPlayOffline,
                            tint = KairosColors.OnPlayButton,
                            containerColor = KairosColors.PlayButton
                        )
                        KairosIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.download_action_delete),
                            onClick = onRequestDelete,
                            tint = KairosColors.TextSecondary
                        )
                    }

                    KairosDownloadStatus.DOWNLOADING,
                    KairosDownloadStatus.QUEUED -> {
                        KairosIconButton(
                            icon = Icons.Outlined.Pause,
                            contentDescription = stringResource(R.string.download_action_pause),
                            onClick = onPause,
                            tint = KairosColors.PrimaryLight
                        )
                        KairosIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.download_action_cancel),
                            onClick = onRequestDelete,
                            tint = KairosColors.TextSecondary
                        )
                    }

                    KairosDownloadStatus.PAUSED -> {
                        KairosIconButton(
                            icon = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.download_action_resume),
                            onClick = onResume,
                            tint = KairosColors.Warning
                        )
                        KairosIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.download_action_delete),
                            onClick = onRequestDelete,
                            tint = KairosColors.TextSecondary
                        )
                    }

                    KairosDownloadStatus.FAILED -> {
                        KairosIconButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.download_action_retry),
                            onClick = onRetry,
                            tint = KairosColors.Error
                        )
                        KairosIconButton(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.download_action_delete),
                            onClick = onRequestDelete,
                            tint = KairosColors.TextSecondary
                        )
                    }

                    KairosDownloadStatus.REMOVING -> {
                        Box(
                            modifier = Modifier.size(KairosSpacing.TouchTargetMin),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = KairosColors.TextMuted
                            )
                        }
                    }
                }
            }
        }

        if (entry.status == KairosDownloadStatus.DOWNLOADING ||
            entry.status == KairosDownloadStatus.QUEUED ||
            entry.status == KairosDownloadStatus.PAUSED
        ) {
            KairosProgressBar(
                progress = entry.normalizedFraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KairosShapes.Chip)
            )
        }
    }
}
