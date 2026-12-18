package de.kairos.shared.catalog

import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.tv.LibraryProgress
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope

/**
 * Aufbereiteter „Weiterschauen“-Eintrag für Mobile & TV:
 * - Genau ein Eintrag pro Serie oder Film (Deduplizierung über alle Folgen einer Serie).
 * - Zeigt bei zu Ende geschauter Folge automatisch die darauffolgende Folge ([isNextEpisode] = true).
 * - Enthält [genreIds] für konsistentes Filtern (z. B. Filme, Serien, Anime, Dokus oder Genre).
 */
data class ContinueWatchingEntry(
    val progress: LibraryProgress,
    val kind: MediaKind,
    val tmdbId: Int?,
    val genreIds: Set<Int> = emptySet(),
    val isNextEpisode: Boolean = false
) {
    fun matchesFilter(filterKind: MediaKind? = null, filterGenreId: Int? = null): Boolean {
        if (filterKind != null && kind != filterKind) return false
        if (filterGenreId != null) {
            val equivalentIds = equivalentTmdbGenreIds(filterGenreId)
            if (genreIds.none { it in equivalentIds }) return false
        }
        return true
    }
}

/**
 * Ordnet TMDB-Film- und Serien-Genre-IDs einander zu (z. B. Action 28 <-> Action & Adventure 10759,
 * Sci-Fi 878 <-> Sci-Fi & Fantasy 10765), damit Genre-Filter Filme und Serien sauber abdecken.
 */
internal fun equivalentTmdbGenreIds(genreId: Int): Set<Int> = when (genreId) {
    28, 12, 10759 -> setOf(28, 12, 10759)
    878, 14, 10765 -> setOf(878, 14, 10765)
    10752, 10768 -> setOf(10752, 10768)
    else -> setOf(genreId)
}

object ContinueWatchingPlanner {

    /**
     * Gruppiert alle Fortschritte nach Serie bzw. Film und behält jeweils nur die zuletzt
     * angespielte Aktivität. Beendete Filme fallen raus; beendete Serienfolgen bleiben als
     * Kandidat erhalten, um die nächste Folge aufzulösen.
     */
    fun consolidateLatestPerTitle(progress: List<LibraryProgress>): List<LibraryProgress> {
        if (progress.isEmpty()) return emptyList()
        val latestByTitle = LinkedHashMap<String, LibraryProgress>()
        val sorted = progress.sortedByDescending { it.updatedAtMs }
        for (record in sorted) {
            val key = titleGroupKey(record)
            if (key !in latestByTitle) {
                latestByTitle[key] = record
            }
        }
        return latestByTitle.values.filter { record ->
            val isSeries = isSeriesRecord(record)
            if (isSeries) {
                record.seen || record.progressPercent > 0.5
            } else {
                !record.seen && record.progressPercent > 0.5
            }
        }
    }

    /**
     * Erzeugt die finale „Weiterschauen“-Liste inkl. Nächste-Folge-Auflösung (auch über Staffelgrenzen)
     * und Genre-Anreicherung über TMDB.
     */
    suspend fun resolve(
        allProgress: List<LibraryProgress>,
        fetchDetails: suspend (MediaKind, Int) -> TmdbDetails?,
        fetchSeasonEpisodes: suspend (Int, Int) -> List<TmdbEpisode>,
        todayIsoDate: String? = null,
        limit: Int = 20
    ): List<ContinueWatchingEntry> {
        val candidates = consolidateLatestPerTitle(allProgress).take(limit + 8)
        if (candidates.isEmpty()) return emptyList()

        val seenEpisodesByShow: Map<Int, Set<Pair<Int, Int>>> = buildMap {
            val acc = HashMap<Int, MutableSet<Pair<Int, Int>>>()
            allProgress.forEach { rec ->
                if (rec.seen && rec.item.mediaType == "episode") {
                    val showId = rec.item.canonical?.showTmdb ?: rec.item.canonical?.tmdb
                    val s = rec.item.season ?: rec.item.canonical?.season
                    val e = rec.item.episode ?: rec.item.canonical?.episode
                    if (showId != null && showId > 0 && s != null && e != null) {
                        acc.getOrPut(showId) { HashSet() }.add(s to e)
                    }
                }
            }
            putAll(acc)
        }

        val resolved = supervisorScope {
            candidates.map { record ->
                async {
                    resolveSingle(
                        record = record,
                        seenEpisodesByShow = seenEpisodesByShow,
                        fetchDetails = fetchDetails,
                        fetchSeasonEpisodes = fetchSeasonEpisodes,
                        todayIsoDate = todayIsoDate
                    )
                }
            }.awaitAll()
        }

        return resolved.filterNotNull()
            .sortedByDescending { it.progress.updatedAtMs }
            .take(limit)
    }

    private suspend fun resolveSingle(
        record: LibraryProgress,
        seenEpisodesByShow: Map<Int, Set<Pair<Int, Int>>>,
        fetchDetails: suspend (MediaKind, Int) -> TmdbDetails?,
        fetchSeasonEpisodes: suspend (Int, Int) -> List<TmdbEpisode>,
        todayIsoDate: String?
    ): ContinueWatchingEntry? {
        val item = record.item
        val isSeries = isSeriesRecord(record)
        val kind = if (isSeries) MediaKind.SERIES else MediaKind.MOVIE
        val tmdbId = if (isSeries) {
            item.canonical?.showTmdb ?: item.canonical?.tmdb
        } else {
            item.canonical?.tmdb
        }?.takeIf { it > 0 }

        // Fall 1: Angefangener Film oder angefangene Episode (!seen)
        if (!record.seen) {
            val details = tmdbId?.let { runCatching { fetchDetails(kind, it) }.getOrNull() }
            val enrichedItem = if (details != null && item.artwork.isNullOrBlank()) {
                item.copy(artwork = details.backdropUrl ?: details.posterUrl)
            } else {
                item
            }
            return ContinueWatchingEntry(
                progress = record.copy(item = enrichedItem),
                kind = kind,
                tmdbId = tmdbId,
                genreIds = details?.genreIds?.toSet().orEmpty(),
                isNextEpisode = false
            )
        }

        // Fall 2: Beendete Serienfolge (seen == true) -> nächste Folge suchen
        if (!isSeries || tmdbId == null) return null
        val seasonNum = item.season ?: item.canonical?.season ?: return null
        val epNum = item.episode ?: item.canonical?.episode ?: return null

        val seriesDetails = runCatching { fetchDetails(MediaKind.SERIES, tmdbId) }.getOrNull() ?: return null
        val nextEp = findNextUnseenEpisode(
            seriesDetails = seriesDetails,
            currentSeason = seasonNum,
            currentEpisode = epNum,
            alreadySeen = seenEpisodesByShow[tmdbId].orEmpty(),
            fetchSeasonEpisodes = fetchSeasonEpisodes,
            todayIsoDate = todayIsoDate
        ) ?: return null

        val nextLibItem = nextEp.toLibraryItem(seriesDetails)
        val nextProgress = LibraryProgress(
            item = nextLibItem,
            positionMs = 0L,
            durationMs = (nextEp.runtimeMinutes ?: seriesDetails.runtimeMinutes ?: 0) * 60_000L,
            updatedAtMs = record.updatedAtMs,
            seen = false,
            progressPercent = 0.0
        )
        return ContinueWatchingEntry(
            progress = nextProgress,
            kind = MediaKind.SERIES,
            tmdbId = tmdbId,
            genreIds = seriesDetails.genreIds.toSet(),
            isNextEpisode = true
        )
    }

    private suspend fun findNextUnseenEpisode(
        seriesDetails: TmdbDetails,
        currentSeason: Int,
        currentEpisode: Int,
        alreadySeen: Set<Pair<Int, Int>>,
        fetchSeasonEpisodes: suspend (Int, Int) -> List<TmdbEpisode>,
        todayIsoDate: String?
    ): TmdbEpisode? {
        fun isAired(ep: TmdbEpisode): Boolean {
            if (todayIsoDate.isNullOrBlank() || ep.airDate.isBlank()) return true
            return ep.airDate <= todayIsoDate
        }

        // 1. Nächste Folge in derselben Staffel
        val currentSeasonEpisodes = runCatching { fetchSeasonEpisodes(seriesDetails.id, currentSeason) }
            .getOrDefault(emptyList())
            .sortedBy { it.episodeNumber }
        val sameSeasonNext = currentSeasonEpisodes.firstOrNull { ep ->
            ep.episodeNumber > currentEpisode &&
                isAired(ep) &&
                (ep.seasonNumber to ep.episodeNumber) !in alreadySeen
        }
        if (sameSeasonNext != null) return sameSeasonNext

        // 2. Erste Folge einer nachfolgenden Staffel (Specials Staffel 0 ignorieren)
        val laterSeasons = seriesDetails.seasons
            .filter { it.seasonNumber > currentSeason && it.episodeCount > 0 }
            .sortedBy { it.seasonNumber }

        for (season in laterSeasons) {
            val eps = runCatching { fetchSeasonEpisodes(seriesDetails.id, season.seasonNumber) }
                .getOrDefault(emptyList())
                .sortedBy { it.episodeNumber }
            val candidate = eps.firstOrNull { ep ->
                isAired(ep) && (ep.seasonNumber to ep.episodeNumber) !in alreadySeen
            }
            if (candidate != null) return candidate
        }
        return null
    }

    private fun isSeriesRecord(record: LibraryProgress): Boolean =
        record.item.mediaType == "episode" || record.item.mediaType == "series"

    private fun titleGroupKey(record: LibraryProgress): String {
        val item = record.item
        return if (isSeriesRecord(record)) {
            val showTmdb = item.canonical?.showTmdb?.takeIf { it > 0 }
                ?: item.canonical?.tmdb?.takeIf { item.mediaType == "series" && it > 0 }
            when {
                showTmdb != null -> "series:tmdb:$showTmdb"
                !item.seriesId.isNullOrBlank() -> "series:id:${item.seriesId}"
                !item.seriesTitle.isNullOrBlank() -> "series:title:${item.seriesTitle.lowercase().trim()}"
                else -> "series:${item.provider}:${item.id}"
            }
        } else {
            val movieTmdb = item.canonical?.tmdb?.takeIf { it > 0 }
            if (movieTmdb != null) "movie:tmdb:$movieTmdb" else "movie:${item.provider}:${item.id}"
        }
    }
}
