package de.kairos.shared

import de.kairos.shared.stream.KairosStreamResolver
import de.kairos.tv.Episode
import de.kairos.tv.MediaId
import de.kairos.tv.Movie
import de.kairos.tv.ResolvedStream
import de.kairos.tv.Series
import de.kairos.tv.StreamProvider
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KairosStreamResolverTest {

    private class FakeProvider(
        override val id: String,
        override val name: String,
        override val hasSeries: Boolean = false,
        private val movies: List<Movie> = emptyList(),
        private val series: List<Series> = emptyList(),
        private val episodeMap: Map<MediaId, List<Episode>> = emptyMap(),
        private val streamMap: Map<MediaId, List<ResolvedStream>> = emptyMap()
    ) : StreamProvider {
        override suspend fun search(query: String): List<Movie> = movies
        override suspend fun searchSeries(query: String): List<Series> = series
        override suspend fun episodes(id: MediaId): List<Episode> = episodeMap[id].orEmpty()
        override suspend fun resolve(id: MediaId): String? = streamMap[id]?.firstOrNull()?.url
        override suspend fun streams(id: MediaId): List<ResolvedStream> = streamMap[id].orEmpty()
    }

    @Test
    fun resolvesMovieAcrossEnabledProvidersAndRespectsDisabledToggle() = runTest {
        val m1 = Movie(MediaId("p1", "1"), "Dune", "2021")
        val m2 = Movie(MediaId("p2", "2"), "Dune", "2021")
        val resolver = KairosStreamResolver(
            listOf(
                FakeProvider(
                    id = "p1", name = "Provider Eins",
                    movies = listOf(m1),
                    streamMap = mapOf(m1.id to listOf(ResolvedStream("https://cdn/en.m3u8", "VOE Englisch")))
                ),
                FakeProvider(
                    id = "p2", name = "Provider Zwei",
                    movies = listOf(m2),
                    streamMap = mapOf(m2.id to listOf(ResolvedStream("https://cdn/de.m3u8", "VOE Deutsch")))
                )
            )
        )

        val both = resolver.resolveMovie("Dune", "Dune", "2021", null, setOf("p1", "p2")).last()
        assertFalse(both.isLoading)
        assertEquals(2, both.sources.size)
        assertEquals("p2", both.sources.first().providerId)
        assertTrue(both.sources.first().isPreferred)

        val onlyOne = resolver.resolveMovie("Dune", "Dune", "2021", null, setOf("p1")).last()
        assertEquals(1, onlyOne.sources.size)
        assertEquals("p1", onlyOne.sources.first().providerId)
    }

    @Test
    fun resolvesSeriesEpisodeAcrossSeriesProviders() = runTest {
        val show = Series(MediaId("aniworld", "aot"), "Attack on Titan", "2013")
        val ep = Episode(MediaId("aniworld", "aot-s1e1"), show.id, 1, 1, "Folge 1")
        val resolver = KairosStreamResolver(
            listOf(
                FakeProvider(
                    id = "aniworld", name = "AniWorld", hasSeries = true,
                    series = listOf(show),
                    episodeMap = mapOf(show.id to listOf(ep)),
                    streamMap = mapOf(ep.id to listOf(ResolvedStream("https://cdn/aot.m3u8", "VOE Deutsch")))
                )
            )
        )

        val result = resolver.resolveEpisode("Attack on Titan", "Shingeki no Kyojin", "2013", null, 1, 1, setOf("aniworld")).last()
        assertEquals(1, result.sources.size)
        assertEquals("https://cdn/aot.m3u8", result.sources.first().url)
    }
}
