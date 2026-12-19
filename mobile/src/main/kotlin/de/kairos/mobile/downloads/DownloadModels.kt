package de.kairos.mobile.downloads

import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.LibraryItem
import de.kairos.tv.PlaybackSource
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Zustand eines Offline-Downloads in Kairos Mobile.
 */
enum class KairosDownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    REMOVING
}

/**
 * Stabile Download-ID für einen Film (identisch zur kanonischen TMDB-Kennung).
 */
fun movieDownloadId(tmdbId: Int): String = "movie:$tmdbId"

/**
 * Stabile Download-ID für eine Serienepisode.
 */
fun episodeDownloadId(showTmdbId: Int, seasonNumber: Int, episodeNumber: Int): String =
    "episode:$showTmdbId:$seasonNumber:$episodeNumber"

/**
 * Liefert die stabile Download-ID für einen Film oder eine Serienepisode.
 */
fun downloadIdFor(
    mediaKind: MediaKind,
    tmdbId: Int,
    seasonNumber: Int? = null,
    episodeNumber: Int? = null
): String = if (mediaKind == MediaKind.SERIES && seasonNumber != null && episodeNumber != null) {
    episodeDownloadId(tmdbId, seasonNumber, episodeNumber)
} else {
    movieDownloadId(tmdbId)
}

/**
 * Kompakter Map-Schlüssel für Episoden innerhalb einer Serie (`"<staffel>:<folge>"`).
 */
fun episodeDownloadKey(seasonNumber: Int, episodeNumber: Int): String = "$seasonNumber:$episodeNumber"

/**
 * Persistente Metadaten eines Offline-Downloads inkl. HTTP-Header für geschützte Hoster.
 */
data class DownloadMetadata(
    val downloadId: String,
    val mediaKind: MediaKind,
    val tmdbId: Int,
    val showTmdbId: Int? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val title: String,
    val subtitle: String? = null,
    val year: String = "",
    val artworkUrl: String? = null,
    val sourceUrl: String,
    val sourceLabel: String = "",
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val libraryItem: LibraryItem,
    val addedAtMs: Long = System.currentTimeMillis()
) {
    /** Formatierter Episodencode wie `S01E03`, bei Filmen `null`. */
    val episodeCode: String?
        get() = if (seasonNumber != null && episodeNumber != null) {
            "S${seasonNumber.toString().padStart(2, '0')}E${episodeNumber.toString().padStart(2, '0')}"
        } else {
            null
        }

    /** Erzeugt eine abspielbare [PlaybackSource]-Repräsentation für den Offline-Player. */
    fun toPlaybackSource(): PlaybackSource = PlaybackSource(
        id = "offline:$downloadId",
        label = sourceLabel.ifBlank { "Offline" },
        url = sourceUrl,
        mimeType = mimeType,
        headers = headers
    )

    companion object {
        /** Baut Download-Metadaten für einen Film aus TMDB-Details und einer aufgelösten Quelle. */
        fun forMovie(
            details: TmdbDetails,
            source: ResolvedMediaSource,
            addedAtMs: Long = System.currentTimeMillis()
        ): DownloadMetadata = DownloadMetadata(
            downloadId = movieDownloadId(details.id),
            mediaKind = MediaKind.MOVIE,
            tmdbId = details.id,
            showTmdbId = null,
            seasonNumber = null,
            episodeNumber = null,
            title = details.title,
            subtitle = null,
            year = details.year,
            artworkUrl = details.posterUrl ?: details.backdropUrl,
            sourceUrl = source.url,
            sourceLabel = source.displayLabel,
            mimeType = source.mimeType,
            headers = source.headers,
            libraryItem = details.toLibraryItem(),
            addedAtMs = addedAtMs
        )

        /** Baut Download-Metadaten für eine Serienepisode aus Serien-Details, Episode und Quelle. */
        fun forEpisode(
            series: TmdbDetails,
            episode: TmdbEpisode,
            source: ResolvedMediaSource,
            addedAtMs: Long = System.currentTimeMillis()
        ): DownloadMetadata {
            val code = "S${episode.seasonNumber.toString().padStart(2, '0')}E${episode.episodeNumber.toString().padStart(2, '0')}"
            val episodeName = episode.name.ifBlank { "Folge ${episode.episodeNumber}" }
            return DownloadMetadata(
                downloadId = episodeDownloadId(series.id, episode.seasonNumber, episode.episodeNumber),
                mediaKind = MediaKind.SERIES,
                tmdbId = episode.id,
                showTmdbId = series.id,
                seasonNumber = episode.seasonNumber,
                episodeNumber = episode.episodeNumber,
                title = series.title,
                subtitle = "$code · $episodeName",
                year = series.year,
                artworkUrl = episode.stillUrl ?: series.backdropUrl ?: series.posterUrl,
                sourceUrl = source.url,
                sourceLabel = source.displayLabel,
                mimeType = source.mimeType,
                headers = source.headers,
                libraryItem = episode.toLibraryItem(series),
                addedAtMs = addedAtMs
            )
        }
    }
}

/**
 * Kombinierter Live-Zustand eines Offline-Downloads aus Metadaten und Media3-Fortschritt.
 */
data class DownloadEntry(
    val metadata: DownloadMetadata,
    val status: KairosDownloadStatus,
    val percent: Float = 0f,
    val bytesDownloaded: Long = 0L,
    val contentLength: Long = -1L,
    val failureReason: Int = 0
) {
    val downloadId: String get() = metadata.downloadId

    val isOfflinePlayable: Boolean get() = status == KairosDownloadStatus.COMPLETED

    val isActive: Boolean
        get() = status == KairosDownloadStatus.QUEUED ||
            status == KairosDownloadStatus.DOWNLOADING ||
            status == KairosDownloadStatus.REMOVING

    val normalizedFraction: Float
        get() = when {
            status == KairosDownloadStatus.COMPLETED -> 1f
            percent.isFinite() && percent >= 0f -> (percent / 100f).coerceIn(0f, 1f)
            contentLength > 0L && bytesDownloaded >= 0L ->
                (bytesDownloaded.toDouble() / contentLength.toDouble()).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }

    val roundedPercent: Int
        get() = (normalizedFraction * 100f).roundToInt().coerceIn(0, 100)
}

/**
 * Aggregierte Speicherübersicht für Offline-Downloads und freien Gerätespeicher.
 */
data class DownloadStorageSummary(
    val usedBytes: Long = 0L,
    val availableDeviceBytes: Long = 0L,
    val completedCount: Int = 0,
    val activeCount: Int = 0,
    val totalCount: Int = 0
) {
    /** Anteil des belegten Download-Speichers am gesamten sichtbaren Pool (belegt + frei). */
    val usageFraction: Float
        get() {
            val safeUsed = usedBytes.coerceAtLeast(0L)
            val safeAvailable = availableDeviceBytes.coerceAtLeast(0L)
            val total = safeUsed + safeAvailable
            if (total <= 0L) return 0f
            return (safeUsed.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
        }

    companion object {
        fun compute(
            entries: List<DownloadEntry>,
            cacheSpaceBytes: Long,
            availableDeviceBytes: Long
        ): DownloadStorageSummary {
            val entryBytes = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) }
            val safeCache = cacheSpaceBytes.coerceAtLeast(0L)
            val used = if (safeCache > 0L) safeCache else entryBytes
            val completed = entries.count { it.status == KairosDownloadStatus.COMPLETED }
            val active = entries.count { it.isActive }
            return DownloadStorageSummary(
                usedBytes = used,
                availableDeviceBytes = availableDeviceBytes.coerceAtLeast(0L),
                completedCount = completed,
                activeCount = active,
                totalCount = entries.size
            )
        }
    }
}

private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L
private const val BYTES_PER_GB = 1024L * 1024L * 1024L

/**
 * Formatiert eine Byte-Anzahl deutschsprachig (z. B. `"0 MB"`, `"512 KB"`, `"142 MB"`, `"1,4 GB"`).
 */
fun formatStorageBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    if (bytes < BYTES_PER_MB) {
        val kb = (bytes.toDouble() / BYTES_PER_KB.toDouble()).roundToLong().coerceAtLeast(1L)
        return if (kb >= 1024L) "1 MB" else "$kb KB"
    }
    if (bytes < BYTES_PER_GB) {
        val mb = (bytes.toDouble() / BYTES_PER_MB.toDouble()).roundToLong()
        return if (mb >= 1024L) {
            String.format(Locale.GERMANY, "%.1f GB", bytes.toDouble() / BYTES_PER_GB.toDouble())
        } else {
            "$mb MB"
        }
    }
    val gb = bytes.toDouble() / BYTES_PER_GB.toDouble()
    return String.format(Locale.GERMANY, "%.1f GB", gb)
}
