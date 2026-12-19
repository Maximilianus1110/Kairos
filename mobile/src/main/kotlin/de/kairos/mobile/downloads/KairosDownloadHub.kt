@file:OptIn(UnstableApi::class)

package de.kairos.mobile.downloads

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.DownloaderFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import de.kairos.mobile.MobilePlaybackRequest
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.KairosNetworkConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Applikationsweiter Singleton für Offline-Downloads auf Basis von Media3 [DownloadManager] und [SimpleCache].
 * Unterstützt MP4/Progressive, HLS (`.m3u8`) und DASH (`.mpd`) inklusive individueller HTTP-Header und DoH-DNS.
 */
class KairosDownloadHub private constructor(context: Context) {

    private val appContext: Context = context.applicationContext

    val downloadDir: File = File(
        appContext.getExternalFilesDir(null) ?: appContext.filesDir,
        CACHE_DIR_NAME
    ).apply { mkdirs() }

    private val databaseProvider = StandaloneDatabaseProvider(appContext)
    val downloadCache: SimpleCache = SimpleCache(downloadDir, NoOpCacheEvictor(), databaseProvider)
    private val metadataStore = DownloadMetadataStore(appContext)

    private val threadCounter = AtomicInteger(1)
    private val downloadExecutor = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "kairos-download-${threadCounter.getAndIncrement()}").apply {
            isDaemon = true
        }
    }

    private val customDownloaderFactory = object : DownloaderFactory {
        override fun createDownloader(request: DownloadRequest): Downloader {
            val headers = metadataStore.get(request.id)?.headers.orEmpty()
            val httpFactory = OkHttpDataSource.Factory(KairosNetworkConfig.mediaClient)
                .setDefaultRequestProperties(headers)
            val cacheFactory = CacheDataSource.Factory()
                .setCache(downloadCache)
                .setUpstreamDataSourceFactory(httpFactory)
            return DefaultDownloaderFactory(cacheFactory, downloadExecutor)
                .createDownloader(request)
        }
    }

    private val downloadIndex = DefaultDownloadIndex(databaseProvider)

    val downloadManager: DownloadManager = DownloadManager(
        appContext,
        downloadIndex,
        customDownloaderFactory
    ).apply {
        maxParallelDownloads = MAX_PARALLEL_DOWNLOADS
        minRetryCount = MIN_RETRY_COUNT
    }

    private val managerHandler = Handler(downloadManager.applicationLooper)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val refreshPending = AtomicBoolean(false)
    private val pendingEnqueues: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val tickerLock = Any()
    private var tickerJob: Job? = null

    private val _entries = MutableStateFlow<List<DownloadEntry>>(emptyList())
    val entries: StateFlow<List<DownloadEntry>> = _entries.asStateFlow()

    private val _storageSummary = MutableStateFlow(DownloadStorageSummary())
    val storageSummary: StateFlow<DownloadStorageSummary> = _storageSummary.asStateFlow()

    private val managerListener = object : DownloadManager.Listener {
        override fun onInitialized(downloadManager: DownloadManager) {
            scheduleRefresh()
        }

        override fun onDownloadChanged(
            downloadManager: DownloadManager,
            download: Download,
            finalException: Exception?
        ) {
            pendingEnqueues.remove(download.request.id)
            scheduleRefresh()
        }

        override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
            pendingEnqueues.remove(download.request.id)
            metadataStore.remove(download.request.id)
            scheduleRefresh()
        }

        override fun onDownloadsPausedChanged(downloadManager: DownloadManager, downloadsPaused: Boolean) {
            scheduleRefresh()
        }

        override fun onIdle(downloadManager: DownloadManager) {
            scheduleRefresh()
        }
    }

    init {
        downloadManager.addListener(managerListener)
        scheduleRefresh()
    }

    /**
     * Plant einen neuen Offline-Download und persistiert die zugehörigen Metadaten und HTTP-Header.
     */
    fun enqueue(metadata: DownloadMetadata) {
        metadataStore.put(metadata)
        pendingEnqueues.add(metadata.downloadId)
        val requestBuilder = DownloadRequest.Builder(metadata.downloadId, Uri.parse(metadata.sourceUrl))
        metadata.mimeType?.takeIf(String::isNotBlank)?.let(requestBuilder::setMimeType)
        val request = requestBuilder.build()
        runCatching {
            DownloadService.sendAddDownload(
                appContext,
                KairosDownloadService::class.java,
                request,
                /* foreground= */ false
            )
        }.onFailure {
            managerHandler.post {
                downloadManager.addDownload(request)
                downloadManager.resumeDownloads()
            }
        }
        scheduleRefresh()
    }

    /** Pausiert einen laufenden oder wartenden Download. */
    fun pause(downloadId: String) {
        runCatching {
            DownloadService.sendSetStopReason(
                appContext,
                KairosDownloadService::class.java,
                downloadId,
                STOP_REASON_PAUSED,
                /* foreground= */ false
            )
        }.onFailure {
            managerHandler.post {
                downloadManager.setStopReason(downloadId, STOP_REASON_PAUSED)
            }
        }
        scheduleRefresh()
    }

    /** Setzt einen pausierten Download fort. */
    fun resume(downloadId: String) {
        runCatching {
            DownloadService.sendSetStopReason(
                appContext,
                KairosDownloadService::class.java,
                downloadId,
                Download.STOP_REASON_NONE,
                /* foreground= */ false
            )
        }.onFailure {
            managerHandler.post {
                downloadManager.setStopReason(downloadId, Download.STOP_REASON_NONE)
            }
        }
        scheduleRefresh()
    }

    /** Startet einen fehlgeschlagenen Download erneut aus den gespeicherten Metadaten. */
    fun retry(downloadId: String) {
        val metadata = metadataStore.get(downloadId) ?: return
        enqueue(metadata)
    }

    /** Entfernt einen einzelnen Download samt Cache-Daten und Metadaten. */
    fun remove(downloadId: String) {
        pendingEnqueues.remove(downloadId)
        val existsInIndex = runCatching { downloadIndex.getDownload(downloadId) != null }.getOrDefault(false)
        if (!existsInIndex) {
            metadataStore.remove(downloadId)
            scheduleRefresh()
            return
        }
        runCatching {
            DownloadService.sendRemoveDownload(
                appContext,
                KairosDownloadService::class.java,
                downloadId,
                /* foreground= */ false
            )
        }.onFailure {
            managerHandler.post {
                downloadManager.removeDownload(downloadId)
            }
        }
        scheduleRefresh()
    }

    /** Entfernt sämtliche Offline-Downloads und leert den lokalen Metadaten-Speicher. */
    fun removeAll() {
        pendingEnqueues.clear()
        metadataStore.clear()
        runCatching {
            DownloadService.sendRemoveAllDownloads(
                appContext,
                KairosDownloadService::class.java,
                /* foreground= */ false
            )
        }.onFailure {
            managerHandler.post {
                downloadManager.removeAllDownloads()
            }
        }
        scheduleRefresh()
    }

    /** Liefert den abgeschlossenen Media3-[Download] zur ID oder `null`. */
    fun getCompletedDownload(downloadId: String): Download? =
        runCatching { downloadIndex.getDownload(downloadId) }
            .getOrNull()
            ?.takeIf { it.state == Download.STATE_COMPLETED }

    /** Sucht einen abgeschlossenen Offline-Eintrag anhand von Medientyp und TMDB-Koordinaten. */
    fun findCompletedDownload(
        mediaKind: MediaKind,
        tmdbId: Int,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null
    ): DownloadEntry? {
        val id = downloadIdFor(mediaKind, tmdbId, seasonNumber, episodeNumber)
        return _entries.value.firstOrNull { it.metadata.downloadId == id && it.isOfflinePlayable }
    }

    /** Liefert den aktuellen [DownloadEntry] zu einer Download-ID oder `null`. */
    fun findEntry(downloadId: String): DownloadEntry? =
        _entries.value.firstOrNull { it.metadata.downloadId == downloadId }

    /**
     * Erzeugt eine schreibgeschützte [MediaSource.Factory], die Daten bevorzugt aus dem Offline-[SimpleCache]
     * liest (ohne Internetverbindung abspielbar) und nur bei fehlenden Blöcken auf [upstreamHttpFactory] zurückgreift.
     */
    fun buildOfflineMediaSourceFactory(upstreamHttpFactory: DataSource.Factory): MediaSource.Factory {
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(downloadCache)
            .setUpstreamDataSourceFactory(upstreamHttpFactory)
            .setCacheWriteDataSinkFactory(null)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return DefaultMediaSourceFactory(appContext)
            .setDataSourceFactory(cacheDataSourceFactory)
    }

    /**
     * Erstellt einen [MobilePlaybackRequest] für die sofortige Offline-Wiedergabe eines abgeschlossenen Downloads.
     */
    fun buildOfflinePlaybackRequest(
        entry: DownloadEntry,
        resumePositionMs: Long = 0L,
        seasonEpisodes: List<TmdbEpisode> = emptyList(),
        details: TmdbDetails? = null,
        episode: TmdbEpisode? = null,
        resumeProgressFraction: Float? = null
    ): MobilePlaybackRequest {
        val meta = entry.metadata
        val resolvedEpisode = episode ?: synthesizeEpisodeIfNeeded(meta)
        return MobilePlaybackRequest(
            title = meta.title,
            subtitle = meta.subtitle,
            libraryItem = meta.libraryItem,
            sources = listOf(meta.toPlaybackSource()),
            initialSourceIndex = 0,
            initialPositionMs = resumePositionMs.coerceAtLeast(0L),
            initialProgressFraction = resumeProgressFraction,
            seriesDetails = details,
            seasonEpisodes = seasonEpisodes,
            activeEpisode = resolvedEpisode,
            offlineDownloadId = meta.downloadId
        )
    }

    private fun synthesizeEpisodeIfNeeded(meta: DownloadMetadata): TmdbEpisode? {
        if (meta.mediaKind != MediaKind.SERIES) return null
        val season = meta.seasonNumber ?: return null
        val number = meta.episodeNumber ?: return null
        val episodeTitle = meta.subtitle
            ?.substringAfter("·", "")
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?: meta.libraryItem.title
        return TmdbEpisode(
            id = meta.tmdbId,
            seasonNumber = season,
            episodeNumber = number,
            name = episodeTitle,
            stillUrl = meta.artworkUrl
        )
    }

    private fun scheduleRefresh() {
        if (!refreshPending.compareAndSet(false, true)) return
        managerHandler.post {
            refreshPending.set(false)
            val liveDownloads = downloadManager.currentDownloads.toList()
            scope.launch {
                refreshFromSnapshot(liveDownloads)
            }
        }
    }

    private suspend fun refreshFromSnapshot(liveDownloads: List<Download>) {
        refreshMutex.withLock {
            val downloadsById = LinkedHashMap<String, Download>()
            runCatching {
                downloadIndex.getDownloads().use { cursor ->
                    while (cursor.moveToNext()) {
                        val download = cursor.download
                        downloadsById[download.request.id] = download
                    }
                }
            }
            // Live-Instanzen aus DownloadManager.currentDownloads tragen den Echtzeit-Bytefortschritt.
            liveDownloads.forEach { live ->
                downloadsById[live.request.id] = live
            }

            val mappedEntries = ArrayList<DownloadEntry>()
            val allMetadata = metadataStore.getAll()
            for (metadata in allMetadata) {
                val download = downloadsById[metadata.downloadId]
                if (download != null) {
                    pendingEnqueues.remove(metadata.downloadId)
                    mappedEntries.add(mapDownloadEntry(metadata, download))
                } else if (pendingEnqueues.contains(metadata.downloadId)) {
                    mappedEntries.add(
                        DownloadEntry(
                            metadata = metadata,
                            status = KairosDownloadStatus.QUEUED,
                            percent = 0f,
                            bytesDownloaded = 0L,
                            contentLength = C.LENGTH_UNSET.toLong()
                        )
                    )
                }
            }

            val cacheBytes = runCatching { downloadCache.cacheSpace }.getOrDefault(0L)
            val availableBytes = runCatching {
                if (!downloadDir.exists()) downloadDir.mkdirs()
                StatFs(downloadDir.path).availableBytes
            }.getOrDefault(0L)

            _entries.value = mappedEntries
            _storageSummary.value = DownloadStorageSummary.compute(
                entries = mappedEntries,
                cacheSpaceBytes = cacheBytes,
                availableDeviceBytes = availableBytes
            )

            val hasActiveWork = mappedEntries.any { it.isActive } || pendingEnqueues.isNotEmpty()
            syncTicker(hasActiveWork)
        }
    }

    private fun mapDownloadEntry(metadata: DownloadMetadata, download: Download): DownloadEntry {
        val status = when (download.state) {
            Download.STATE_QUEUED,
            Download.STATE_RESTARTING -> KairosDownloadStatus.QUEUED
            Download.STATE_DOWNLOADING -> KairosDownloadStatus.DOWNLOADING
            Download.STATE_STOPPED -> KairosDownloadStatus.PAUSED
            Download.STATE_COMPLETED -> KairosDownloadStatus.COMPLETED
            Download.STATE_FAILED -> KairosDownloadStatus.FAILED
            Download.STATE_REMOVING -> KairosDownloadStatus.REMOVING
            else -> KairosDownloadStatus.QUEUED
        }
        val rawPercent = download.percentDownloaded
        val safePercent = when {
            status == KairosDownloadStatus.COMPLETED -> 100f
            rawPercent != C.PERCENTAGE_UNSET.toFloat() && rawPercent.isFinite() && rawPercent >= 0f ->
                rawPercent.coerceIn(0f, 100f)
            else -> 0f
        }
        return DownloadEntry(
            metadata = metadata,
            status = status,
            percent = safePercent,
            bytesDownloaded = download.bytesDownloaded.coerceAtLeast(0L),
            contentLength = download.contentLength,
            failureReason = download.failureReason
        )
    }

    private fun syncTicker(hasActiveWork: Boolean) {
        synchronized(tickerLock) {
            if (hasActiveWork) {
                if (tickerJob?.isActive != true) {
                    tickerJob = scope.launch {
                        while (isActive) {
                            delay(PROGRESS_POLL_INTERVAL_MS)
                            scheduleRefresh()
                        }
                    }
                }
            } else {
                tickerJob?.cancel()
                tickerJob = null
            }
        }
    }

    companion object {
        const val STOP_REASON_PAUSED: Int = 1
        private const val CACHE_DIR_NAME = "kairos-downloads"
        private const val MAX_PARALLEL_DOWNLOADS = 2
        private const val MIN_RETRY_COUNT = 3
        private const val PROGRESS_POLL_INTERVAL_MS = 500L

        @Volatile
        private var instance: KairosDownloadHub? = null

        fun get(context: Context): KairosDownloadHub = instance ?: synchronized(this) {
            instance ?: KairosDownloadHub(context.applicationContext).also { instance = it }
        }
    }
}
