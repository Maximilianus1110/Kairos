package de.kairos.shared.player

import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.model.TmdbSeasonSummary
import de.kairos.tv.PreloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NextEpisodeResolverTest {

    private fun sampleSeries(seasons: List<TmdbSeasonSummary>): TmdbDetails = TmdbDetails(
        id = 70523,
        kind = MediaKind.SERIES,
        title = "Dark",
        originalTitle = "Dark",
        year = "2017",
        backdropUrl = "https://image.tmdb.org/backdrop.jpg",
        seasons = seasons,
    )

    private fun episode(
        season: Int,
        number: Int,
        name: String = "Folge $number",
        airDate: String = "2020-06-27",
        stillUrl: String? = "https://image.tmdb.org/s${season}e${number}.jpg",
    ): TmdbEpisode = TmdbEpisode(
        id = season * 1000 + number,
        seasonNumber = season,
        episodeNumber = number,
        name = name,
        stillUrl = stillUrl,
        airDate = airDate,
    )

    @Test
    fun resolvesNextEpisodeWithinCurrentSeason() = runTest {
        val s1e1 = episode(1, 1, "Geheimnisse")
        val s1e2 = episode(1, 2, "Lügen")
        val s1e3 = episode(1, 3, "Gestern und heute")
        val series = sampleSeries(listOf(TmdbSeasonSummary(1, "Staffel 1", 3)))
        var fetchCalled = false

        val target = NextEpisodeResolver.resolveNext(
            seriesDetails = series,
            currentEpisode = s1e1,
            currentSeasonEpisodes = listOf(s1e3, s1e1, s1e2),
            fetchSeasonEpisodes = { _, _ ->
                fetchCalled = true
                emptyList()
            },
            todayIsoDate = "2026-01-01",
        )

        assertNotNull(target)
        assertEquals(s1e2, target.episode)
        assertFalse(target.isSeasonTransition)
        assertEquals(listOf(s1e1, s1e2, s1e3), target.seasonEpisodes)
        assertFalse(fetchCalled)

        val info = target.toUpNextInfo(preloadStatus = PreloadStatus.READY)
        assertEquals("S01E02", info.episodeCode)
        assertEquals("Lügen", info.title)
        assertEquals(PreloadStatus.READY, info.preloadStatus)
        assertFalse(info.isSeasonTransition)
    }

    @Test
    fun transitionsAutomaticallyToNextSeasonAtSeasonFinale() = runTest {
        val s1e1 = episode(1, 1)
        val s1e2 = episode(1, 2)
        val s2e1 = episode(2, 1, "Anfänge und Enden")
        val s2e2 = episode(2, 2, "Dunkle Materie")
        val series = sampleSeries(
            listOf(
                TmdbSeasonSummary(0, "Specials", 2),
                TmdbSeasonSummary(1, "Staffel 1", 2),
                TmdbSeasonSummary(2, "Staffel 2", 2),
            )
        )

        val target = NextEpisodeResolver.resolveNext(
            seriesDetails = series,
            currentEpisode = s1e2,
            currentSeasonEpisodes = listOf(s1e1, s1e2),
            fetchSeasonEpisodes = { showId, seasonNum ->
                assertEquals(70523, showId)
                assertEquals(2, seasonNum)
                listOf(s2e2, s2e1)
            },
            todayIsoDate = "2026-01-01",
        )

        assertNotNull(target)
        assertEquals(s2e1, target.episode)
        assertTrue(target.isSeasonTransition)
        assertEquals(listOf(s2e1, s2e2), target.seasonEpisodes)
    }

    @Test
    fun specialsStayInSeasonZeroAndNeverJumpIntoSeasonOne() = runTest {
        val s0e1 = episode(0, 1, "Special 1")
        val s0e2 = episode(0, 2, "Special 2")
        val series = sampleSeries(
            listOf(
                TmdbSeasonSummary(0, "Specials", 2),
                TmdbSeasonSummary(1, "Staffel 1", 10),
            )
        )

        val nextSpecial = NextEpisodeResolver.resolveNext(
            seriesDetails = series,
            currentEpisode = s0e1,
            currentSeasonEpisodes = listOf(s0e1, s0e2),
            fetchSeasonEpisodes = { _, _ -> error("Darf nicht geladen werden") },
            todayIsoDate = "2026-01-01",
        )
        assertNotNull(nextSpecial)
        assertEquals(s0e2, nextSpecial.episode)
        assertFalse(nextSpecial.isSeasonTransition)

        val afterLastSpecial = NextEpisodeResolver.resolveNext(
            seriesDetails = series,
            currentEpisode = s0e2,
            currentSeasonEpisodes = listOf(s0e1, s0e2),
            fetchSeasonEpisodes = { _, _ -> error("Darf nicht in Staffel 1 springen") },
            todayIsoDate = "2026-01-01",
        )
        assertNull(afterLastSpecial)
    }

    @Test
    fun filtersOutUnairedEpisodesInSameAndNextSeason() = runTest {
        val s1e1 = episode(1, 1, airDate = "2025-01-01")
        val s1e2Unaired = episode(1, 2, airDate = "2027-05-01")
        val s2e1Unaired = episode(2, 1, airDate = "2027-10-01")
        val series = sampleSeries(
            listOf(
                TmdbSeasonSummary(1, "Staffel 1", 2),
                TmdbSeasonSummary(2, "Staffel 2", 1),
            )
        )

        val target = NextEpisodeResolver.resolveNext(
            seriesDetails = series,
            currentEpisode = s1e1,
            currentSeasonEpisodes = listOf(s1e1, s1e2Unaired),
            fetchSeasonEpisodes = { _, _ -> listOf(s2e1Unaired) },
            todayIsoDate = "2026-12-18",
        )
        assertNull(target)
    }

    @Test
    fun catchesNetworkErrorsAndSkipsBrokenOrEmptySeasonsWhileRethrowingCancellation() = runTest {
        val s1e1 = episode(1, 1)
        val s3e1 = episode(3, 1, "Staffel 3 Auftakt")
        val series = sampleSeries(
            listOf(
                TmdbSeasonSummary(1, "Staffel 1", 1),
                TmdbSeasonSummary(2, "Staffel 2", 8),
                TmdbSeasonSummary(3, "Staffel 3", 8),
            )
        )

        // Staffel 2 schlägt mit Netzwerkfehler fehl -> Staffel 3 wird dennoch aufgelöst
        val recovered = NextEpisodeResolver.resolveNext(
            seriesDetails = series,
            currentEpisode = s1e1,
            currentSeasonEpisodes = listOf(s1e1),
            fetchSeasonEpisodes = { _, season ->
                if (season == 2) throw RuntimeException("TMDB Timeout")
                listOf(s3e1)
            },
            todayIsoDate = "2026-12-18",
        )
        assertNotNull(recovered)
        assertEquals(s3e1, recovered.episode)
        assertTrue(recovered.isSeasonTransition)

        // CancellationException MUSS weitergereicht werden
        assertFailsWith<CancellationException> {
            NextEpisodeResolver.resolveNext(
                seriesDetails = series,
                currentEpisode = s1e1,
                currentSeasonEpisodes = listOf(s1e1),
                fetchSeasonEpisodes = { _, _ -> throw CancellationException("aborted") },
                todayIsoDate = "2026-12-18",
            )
        }
    }
}
