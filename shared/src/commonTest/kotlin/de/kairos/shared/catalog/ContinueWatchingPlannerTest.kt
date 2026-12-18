package de.kairos.shared.catalog

import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.model.TmdbSeasonSummary
import de.kairos.tv.LibraryItem
import de.kairos.tv.LibraryProgress
import de.kairos.tv.TraktMediaId
import de.kairos.tv.TraktMediaKind
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContinueWatchingPlannerTest {

    private fun episodeProgress(
        showTmdb: Int,
        season: Int,
        episode: Int,
        updatedAtMs: Long,
        seen: Boolean,
        percent: Double = if (seen) 98.0 else 42.0
    ): LibraryProgress = LibraryProgress(
        item = LibraryItem(
            provider = "tmdb",
            id = "episode:$showTmdb:$season:$episode",
            title = "Folge $episode",
            canonical = TraktMediaId(
                kind = TraktMediaKind.EPISODE,
                season = season,
                episode = episode,
                showTmdb = showTmdb
            ),
            mediaType = "episode",
            seriesId = "series:$showTmdb",
            seriesTitle = "Test-Serie $showTmdb",
            season = season,
            episode = episode
        ),
        positionMs = if (seen) 2_600_000L else 1_100_000L,
        durationMs = 2_700_000L,
        updatedAtMs = updatedAtMs,
        seen = seen,
        progressPercent = percent
    )

    private fun movieProgress(
        tmdbId: Int,
        title: String,
        updatedAtMs: Long,
        seen: Boolean,
        percent: Double = if (seen) 98.0 else 35.0
    ): LibraryProgress = LibraryProgress(
        item = LibraryItem(
            provider = "tmdb",
            id = "movie:$tmdbId",
            title = title,
            canonical = TraktMediaId(kind = TraktMediaKind.MOVIE, tmdb = tmdbId),
            mediaType = "movie"
        ),
        positionMs = 1_800_000L,
        durationMs = 5_400_000L,
        updatedAtMs = updatedAtMs,
        seen = seen,
        progressPercent = percent
    )

    @Test
    fun deduplicatesMultipleStartedEpisodesToMostRecentPerSeries() = runTest {
        val progress = listOf(
            episodeProgress(showTmdb = 100, season = 1, episode = 1, updatedAtMs = 1_000L, seen = false),
            episodeProgress(showTmdb = 100, season = 1, episode = 3, updatedAtMs = 3_000L, seen = false),
            episodeProgress(showTmdb = 100, season = 1, episode = 2, updatedAtMs = 2_000L, seen = false)
        )

        val result = ContinueWatchingPlanner.resolve(
            allProgress = progress,
            fetchDetails = { _, id ->
                TmdbDetails(id = id, kind = MediaKind.SERIES, title = "Serie 100", genreIds = listOf(18))
            },
            fetchSeasonEpisodes = { _, _ -> emptyList() },
            todayIsoDate = "2026-12-18"
        )

        assertEquals(1, result.size)
        assertEquals(1, result[0].progress.item.season)
        assertEquals(3, result[0].progress.item.episode)
        assertFalse(result[0].isNextEpisode)
    }

    @Test
    fun finishedEpisodeAdvancesToNextEpisodeInSameSeasonOrNextSeason() = runTest {
        val progress = listOf(
            // Serie 200: S01E02 beendet -> S01E03 muss erscheinen
            episodeProgress(showTmdb = 200, season = 1, episode = 2, updatedAtMs = 5_000L, seen = true),
            // Serie 300: Staffelfinale S01E02 beendet -> S02E01 muss erscheinen
            episodeProgress(showTmdb = 300, season = 1, episode = 2, updatedAtMs = 4_000L, seen = true),
            // Serie 400: Serienfinale S01E02 beendet -> darf NICHT erscheinen
            episodeProgress(showTmdb = 400, season = 1, episode = 2, updatedAtMs = 3_000L, seen = true)
        )

        val detailsMap = mapOf(
            200 to TmdbDetails(
                id = 200,
                kind = MediaKind.SERIES,
                title = "Serie 200",
                genreIds = listOf(10765),
                seasons = listOf(TmdbSeasonSummary(1, "Staffel 1", 3))
            ),
            300 to TmdbDetails(
                id = 300,
                kind = MediaKind.SERIES,
                title = "Serie 300",
                genreIds = listOf(16),
                seasons = listOf(
                    TmdbSeasonSummary(1, "Staffel 1", 2),
                    TmdbSeasonSummary(2, "Staffel 2", 2)
                )
            ),
            400 to TmdbDetails(
                id = 400,
                kind = MediaKind.SERIES,
                title = "Serie 400",
                genreIds = listOf(18),
                seasons = listOf(TmdbSeasonSummary(1, "Staffel 1", 2))
            )
        )

        val episodesMap = mapOf(
            (200 to 1) to listOf(
                TmdbEpisode(201, 1, 1, "E1", airDate = "2026-01-01"),
                TmdbEpisode(202, 1, 2, "E2", airDate = "2026-01-08"),
                TmdbEpisode(203, 1, 3, "E3", airDate = "2026-01-15")
            ),
            (300 to 1) to listOf(
                TmdbEpisode(301, 1, 1, "E1", airDate = "2025-01-01"),
                TmdbEpisode(302, 1, 2, "E2", airDate = "2025-01-08")
            ),
            (300 to 2) to listOf(
                TmdbEpisode(303, 2, 1, "S2E1", airDate = "2026-05-01"),
                TmdbEpisode(304, 2, 2, "S2E2", airDate = "2027-05-01")
            ),
            (400 to 1) to listOf(
                TmdbEpisode(401, 1, 1, "E1", airDate = "2025-01-01"),
                TmdbEpisode(402, 1, 2, "E2", airDate = "2025-01-08")
            )
        )

        val result = ContinueWatchingPlanner.resolve(
            allProgress = progress,
            fetchDetails = { _, id -> detailsMap[id] },
            fetchSeasonEpisodes = { id, season -> episodesMap[id to season].orEmpty() },
            todayIsoDate = "2026-12-18"
        )

        assertEquals(2, result.size)
        assertEquals(200, result[0].tmdbId)
        assertEquals(1, result[0].progress.item.season)
        assertEquals(3, result[0].progress.item.episode)
        assertTrue(result[0].isNextEpisode)

        assertEquals(300, result[1].tmdbId)
        assertEquals(2, result[1].progress.item.season)
        assertEquals(1, result[1].progress.item.episode)
        assertTrue(result[1].isNextEpisode)
    }

    @Test
    fun filtersByKindAndGenreIncludingMovieSeriesEquivalents() = runTest {
        val progress = listOf(
            movieProgress(tmdbId = 10, title = "Sci-Fi Film", updatedAtMs = 2_000L, seen = false),
            episodeProgress(showTmdb = 20, season = 1, episode = 1, updatedAtMs = 1_000L, seen = false)
        )

        val result = ContinueWatchingPlanner.resolve(
            allProgress = progress,
            fetchDetails = { kind, id ->
                if (kind == MediaKind.MOVIE) {
                    TmdbDetails(id = id, kind = kind, title = "Sci-Fi Film", genreIds = listOf(878, 28))
                } else {
                    // Serien nutzen bei TMDB 10765 (Sci-Fi & Fantasy) statt 878
                    TmdbDetails(id = id, kind = kind, title = "Sci-Fi Serie", genreIds = listOf(10765))
                }
            },
            fetchSeasonEpisodes = { _, _ -> emptyList() },
            todayIsoDate = "2026-12-18"
        )

        assertEquals(2, result.filter { it.matchesFilter(filterGenreId = 878) }.size)
        assertEquals(1, result.filter { it.matchesFilter(filterKind = MediaKind.MOVIE, filterGenreId = 28) }.size)
        assertEquals(0, result.filter { it.matchesFilter(filterGenreId = 35) }.size)
    }
}
