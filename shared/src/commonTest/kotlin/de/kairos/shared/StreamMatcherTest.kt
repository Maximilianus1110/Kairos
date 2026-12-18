package de.kairos.shared

import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.player.PlayerFormatters
import de.kairos.shared.stream.StreamMatcher
import de.kairos.tv.Episode
import de.kairos.tv.MediaId
import de.kairos.tv.Movie
import de.kairos.tv.Series
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamMatcherTest {

    @Test
    fun normalizeHandlesUmlautsAndNoise() {
        assertEquals("der herr der ringe", StreamMatcher.normalizeTitle("Der Herr der Ringe (2001) Stream HD"))
        assertEquals("fuenf freunde", StreamMatcher.normalizeTitle("Fünf Freunde [Deutsch]"))
        assertEquals("strasse des zorns", StreamMatcher.normalizeTitle("Straße des Zorns"))
    }

    @Test
    fun matchesMovieByImdbFirstAndFallbackByOriginalTitleAndYear() {
        val candidates = listOf(
            Movie(MediaId("filmpalast", "/m1"), "Inception", "2010"),
            Movie(MediaId("hdfilme", "/m2"), "Inception", "2022"),
            Movie(MediaId("netzkino", "/m3"), "Anderer Titel", "2010", imdb = "tt1375666")
        )
        val matched = StreamMatcher.matchMovies(
            title = "Inception",
            originalTitle = "Inception",
            year = "2010",
            imdbId = "tt1375666",
            candidates = candidates
        )
        assertEquals(2, matched.size)
        assertEquals("netzkino", matched[0].id.provider)
        assertEquals("filmpalast", matched[1].id.provider)
    }

    @Test
    fun matchesSeriesAndEpisodeAcrossGermanAndOriginalTitles() {
        val candidates = listOf(
            Series(MediaId("aniworld", "/s1"), "Attack on Titan", "2013"),
            Series(MediaId("serienstream", "/s2"), "Shingeki no Kyojin", "2013"),
            Series(MediaId("moflix", "/s3"), "Komplett andere Serie", "2013")
        )
        val matched = StreamMatcher.matchSeries(
            title = "Attack on Titan",
            originalTitle = "Shingeki no Kyojin",
            year = "2013",
            imdbId = null,
            candidates = candidates
        )
        assertEquals(2, matched.size)

        val episodes = listOf(
            Episode(MediaId("aniworld", "/e1"), MediaId("aniworld", "/s1"), 1, 1, "An dich in 2000 Jahren"),
            Episode(MediaId("aniworld", "/e2"), MediaId("aniworld", "/s1"), 1, 2, "An jenem Tag")
        )
        assertEquals("/e2", StreamMatcher.matchEpisode(episodes, 1, 2)?.id?.value)
        assertNull(StreamMatcher.matchEpisode(episodes, 2, 1))
    }

    @Test
    fun ranksGermanOverOmuOverEnglishAndDeduplicatesUrls() {
        val sources = listOf(
            ResolvedMediaSource("1", "s", "Serienstream", "VOE (Englisch)", "Englisch", "HLS", "https://a/1.m3u8"),
            ResolvedMediaSource("2", "a", "AniWorld", "VOE (GerSub)", "OmU / GerSub", "HLS", "https://a/2.m3u8"),
            ResolvedMediaSource("3", "f", "Filmpalast", "VOE (Deutsch)", "Deutsch", "HLS", "https://a/3.m3u8"),
            ResolvedMediaSource("4", "f2", "HDFilme", "VOE (Deutsch)", "Deutsch", "HLS", "https://a/3.m3u8")
        )
        val ranked = StreamMatcher.rankSources(sources)
        assertEquals(3, ranked.size)
        assertEquals("3", ranked[0].id)
        assertTrue(ranked[0].isPreferred)
        assertFalse(ranked[1].isPreferred)
        assertEquals("2", ranked[1].id)
        assertEquals("1", ranked[2].id)
    }

    @Test
    fun prioritizesVoeWithinSameLanguageTier() {
        val sources = listOf(
            ResolvedMediaSource("1", "s", "Serienstream", "Doodstream Deutsch", "Deutsch", "MP4", "https://dood.invalid/1.mp4"),
            ResolvedMediaSource("2", "s", "Serienstream", "Filemoon Deutsch", "Deutsch", "HLS", "https://filemoon.invalid/1.m3u8"),
            ResolvedMediaSource("3", "s", "Serienstream", "VOE Englisch", "Englisch", "HLS", "https://voe.invalid/en.m3u8"),
            ResolvedMediaSource("4", "s", "Serienstream", "VOE Deutsch", "Deutsch", "HLS", "https://voe.invalid/de.m3u8")
        )
        val ranked = StreamMatcher.rankSources(sources)
        assertEquals(listOf("4", "2", "1", "3"), ranked.map { it.id })
        assertTrue(ranked.first().isPreferred)
    }

    @Test
    fun matchesArticlesNumeralsAndSubtitles() {
        val candidates = listOf(
            Movie(MediaId("p1", "/1"), "Dune 2", "2024"),
            Movie(MediaId("p2", "/2"), "Dark Knight", "2008"),
            Movie(MediaId("p3", "/3"), "Dune", "1984")
        )
        val dune = StreamMatcher.matchMovies("Dune: Part Two", "Dune: Part Two", "2024", null, candidates)
        assertEquals(1, dune.size)
        assertEquals("/1", dune.first().id.value)

        val batman = StreamMatcher.matchMovies("The Dark Knight", "The Dark Knight", "2008", null, candidates)
        assertEquals(1, batman.size)
        assertEquals("/2", batman.first().id.value)
    }

    @Test
    fun formatsDurationsAndEpisodeCodes() {
        assertEquals("05:09", PlayerFormatters.formatDurationMs(309_000L))
        assertEquals("1:02:05", PlayerFormatters.formatDurationMs(3_725_000L))
        assertEquals("2 Std. 15 Min.", PlayerFormatters.formatRuntimeMinutes(135))
        assertEquals("S02E07", PlayerFormatters.episodeCode(2, 7))
    }
}
