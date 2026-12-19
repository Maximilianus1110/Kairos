package de.kairos.mobile

import de.kairos.mobile.downloads.DownloadEntry
import de.kairos.mobile.downloads.DownloadMetadata
import de.kairos.mobile.downloads.DownloadStorageSummary
import de.kairos.mobile.downloads.KairosDownloadStatus
import de.kairos.mobile.downloads.downloadIdFor
import de.kairos.mobile.downloads.episodeDownloadId
import de.kairos.mobile.downloads.episodeDownloadKey
import de.kairos.mobile.downloads.formatStorageBytes
import de.kairos.mobile.downloads.movieDownloadId
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.LibraryItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadModelsTest {

    @Test
    fun buildsStableMovieAndEpisodeDownloadIds() {
        assertEquals("movie:27205", movieDownloadId(27205))
        assertEquals("episode:1396:2:5", episodeDownloadId(1396, 2, 5))
        assertEquals("movie:27205", downloadIdFor(MediaKind.MOVIE, 27205))
        assertEquals("episode:1396:1:1", downloadIdFor(MediaKind.SERIES, 1396, 1, 1))
        assertEquals("2:5", episodeDownloadKey(2, 5))
    }

    @Test
    fun formatsStorageBytesInGermanUnitsWithGuards() {
        assertEquals("0 MB", formatStorageBytes(-1024L))
        assertEquals("0 MB", formatStorageBytes(0L))
        assertEquals("1 KB", formatStorageBytes(1L))
        assertEquals("512 KB", formatStorageBytes(512L * 1024L))
        assertEquals("1 MB", formatStorageBytes(1024L * 1024L))
        assertEquals("142 MB", formatStorageBytes(142L * 1024L * 1024L))
        assertEquals("1,0 GB", formatStorageBytes(1024L * 1024L * 1024L))
        assertEquals("1,4 GB", formatStorageBytes((1.4 * 1024.0 * 1024.0 * 1024.0).toLong()))
        assertEquals("12,5 GB", formatStorageBytes((12.5 * 1024.0 * 1024.0 * 1024.0).toLong()))
    }

    @Test
    fun createsMovieAndEpisodeMetadataFactoriesCleanly() {
        val source = ResolvedMediaSource(
            id = "src-1",
            providerId = "prov",
            providerName = "MegaStream",
            hosterLabel = "VOE",
            languageLabel = "Deutsch",
            url = "https://cdn.example.org/video.m3u8",
            mimeType = "application/x-mpegURL",
            headers = mapOf("Referer" to "https://example.org/")
        )

        val movieDetails = TmdbDetails(
            id = 27205,
            kind = MediaKind.MOVIE,
            title = "Inception",
            year = "2010",
            posterUrl = "https://img.example.org/inception.jpg"
        )
        val movieMeta = DownloadMetadata.forMovie(movieDetails, source, addedAtMs = 1_000L)
        assertEquals("movie:27205", movieMeta.downloadId)
        assertEquals(MediaKind.MOVIE, movieMeta.mediaKind)
        assertNull(movieMeta.episodeCode)
        assertEquals("https://cdn.example.org/video.m3u8", movieMeta.sourceUrl)
        assertEquals("https://example.org/", movieMeta.headers["Referer"])
        assertEquals("offline:movie:27205", movieMeta.toPlaybackSource().id)

        val seriesDetails = TmdbDetails(
            id = 1396,
            kind = MediaKind.SERIES,
            title = "Breaking Bad",
            year = "2008",
            backdropUrl = "https://img.example.org/bb.jpg"
        )
        val episode = TmdbEpisode(
            id = 62085,
            seasonNumber = 1,
            episodeNumber = 3,
            name = "And the Bag's in the River",
            stillUrl = "https://img.example.org/s01e03.jpg"
        )
        val epMeta = DownloadMetadata.forEpisode(seriesDetails, episode, source, addedAtMs = 2_000L)
        assertEquals("episode:1396:1:3", epMeta.downloadId)
        assertEquals(MediaKind.SERIES, epMeta.mediaKind)
        assertEquals(1396, epMeta.showTmdbId)
        assertEquals("S01E03", epMeta.episodeCode)
        assertEquals("S01E03 · And the Bag's in the River", epMeta.subtitle)
        assertEquals("https://img.example.org/s01e03.jpg", epMeta.artworkUrl)
    }

    @Test
    fun computesDownloadEntryStatusAndProgressHelpers() {
        val meta = sampleMetadata("movie:1")

        val queued = DownloadEntry(meta, KairosDownloadStatus.QUEUED, percent = 0f)
        assertFalse(queued.isOfflinePlayable)
        assertTrue(queued.isActive)
        assertEquals(0, queued.roundedPercent)

        val downloading = DownloadEntry(
            metadata = meta,
            status = KairosDownloadStatus.DOWNLOADING,
            percent = 42.6f,
            bytesDownloaded = 426_000L,
            contentLength = 1_000_000L
        )
        assertFalse(downloading.isOfflinePlayable)
        assertTrue(downloading.isActive)
        assertEquals(43, downloading.roundedPercent)
        assertEquals(0.426f, downloading.normalizedFraction, 0.001f)

        val byteFallback = DownloadEntry(
            metadata = meta,
            status = KairosDownloadStatus.DOWNLOADING,
            percent = -1f,
            bytesDownloaded = 250_000L,
            contentLength = 1_000_000L
        )
        assertEquals(25, byteFallback.roundedPercent)

        val paused = DownloadEntry(meta, KairosDownloadStatus.PAUSED, percent = 60f)
        assertFalse(paused.isActive)
        assertFalse(paused.isOfflinePlayable)

        val completed = DownloadEntry(meta, KairosDownloadStatus.COMPLETED, percent = 99.4f)
        assertTrue(completed.isOfflinePlayable)
        assertFalse(completed.isActive)
        assertEquals(1f, completed.normalizedFraction)
        assertEquals(100, completed.roundedPercent)
    }

    @Test
    fun aggregatesStorageSummaryFromEntriesAndCacheSpace() {
        val entries = listOf(
            DownloadEntry(
                metadata = sampleMetadata("movie:1"),
                status = KairosDownloadStatus.COMPLETED,
                percent = 100f,
                bytesDownloaded = 800L * 1024L * 1024L,
                contentLength = 800L * 1024L * 1024L
            ),
            DownloadEntry(
                metadata = sampleMetadata("episode:2:1:1"),
                status = KairosDownloadStatus.DOWNLOADING,
                percent = 50f,
                bytesDownloaded = 200L * 1024L * 1024L,
                contentLength = 400L * 1024L * 1024L
            ),
            DownloadEntry(
                metadata = sampleMetadata("episode:2:1:2"),
                status = KairosDownloadStatus.PAUSED,
                percent = 20f,
                bytesDownloaded = 100L * 1024L * 1024L,
                contentLength = 500L * 1024L * 1024L
            ),
            DownloadEntry(
                metadata = sampleMetadata("episode:2:1:3"),
                status = KairosDownloadStatus.FAILED,
                percent = 0f,
                bytesDownloaded = 0L,
                contentLength = -1L,
                failureReason = 1
            )
        )

        val fallbackSummary = DownloadStorageSummary.compute(
            entries = entries,
            cacheSpaceBytes = 0L,
            availableDeviceBytes = 9L * 1024L * 1024L * 1024L
        )
        assertEquals(1100L * 1024L * 1024L, fallbackSummary.usedBytes)
        assertEquals(1, fallbackSummary.completedCount)
        assertEquals(1, fallbackSummary.activeCount)
        assertEquals(4, fallbackSummary.totalCount)
        assertTrue(fallbackSummary.usageFraction > 0.1f && fallbackSummary.usageFraction < 0.12f)

        val cacheSummary = DownloadStorageSummary.compute(
            entries = entries,
            cacheSpaceBytes = 1200L * 1024L * 1024L,
            availableDeviceBytes = 1200L * 1024L * 1024L
        )
        assertEquals(1200L * 1024L * 1024L, cacheSummary.usedBytes)
        assertEquals(0.5f, cacheSummary.usageFraction, 0.001f)

        val emptySummary = DownloadStorageSummary.compute(
            entries = emptyList(),
            cacheSpaceBytes = -50L,
            availableDeviceBytes = -10L
        )
        assertEquals(0L, emptySummary.usedBytes)
        assertEquals(0L, emptySummary.availableDeviceBytes)
        assertEquals(0f, emptySummary.usageFraction)
        assertEquals(0, emptySummary.totalCount)
    }

    private fun sampleMetadata(id: String): DownloadMetadata = DownloadMetadata(
        downloadId = id,
        mediaKind = MediaKind.MOVIE,
        tmdbId = 1,
        title = "Beispiel",
        sourceUrl = "https://cdn.example.org/sample.mp4",
        libraryItem = LibraryItem(provider = "tmdb", id = id, title = "Beispiel")
    )
}
