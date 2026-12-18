package de.kairos.shared

import de.kairos.shared.model.ProviderCheckOutcome
import de.kairos.shared.stream.KairosStreamResolver
import de.kairos.tv.Episode
import de.kairos.tv.MediaId
import de.kairos.tv.Movie
import de.kairos.tv.ResolvedStream
import de.kairos.tv.Series
import de.kairos.tv.StreamGateReason
import de.kairos.tv.StreamProvider
import de.kairos.tv.StreamResolutionResult
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KairosStreamResolverTest {

    private class FakeProvider(
        override val id: String,
        override val name: String,
        override val hasSeries: Boolean = false,
        override val supportsAccountLogin: Boolean = false,
        private val movies: List<Movie> = emptyList(),
        private val series: List<Series> = emptyList(),
        private val episodeMap: Map<MediaId, List<Episode>> = emptyMap(),
        private val streamMap: Map<MediaId, List<ResolvedStream>> = emptyMap(),
        private val gateMap: Map<MediaId, Pair<StreamGateReason, List<String>>> = emptyMap()
    ) : StreamProvider {
        override suspend fun search(query: String): List<Movie> = movies
        override suspend fun searchSeries(query: String): List<Series> = series
        override suspend fun episodes(id: MediaId): List<Episode> = episodeMap[id].orEmpty()
        override suspend fun resolve(id: MediaId): String? = streamMap[id]?.firstOrNull()?.url
        override suspend fun streams(id: MediaId): List<ResolvedStream> = streamMap[id].orEmpty()
        override suspend fun resolveStreams(id: MediaId): StreamResolutionResult {
            val found = streamMap[id].orEmpty()
            if (found.isNotEmpty()) return StreamResolutionResult(found)
            val gate = gateMap[id]
            return StreamResolutionResult(
                emptyList(),
                blockedBy = gate?.first,
                blockedHosters = gate?.second.orEmpty(),
                blockedUrl = if (gate != null) "https://serienstream.to/r?t=test" else null
            )
        }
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
        assertNull(both.fallbackGate)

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
        assertNull(result.fallbackGate)
    }

    @Test
    fun returnsFallbackGateOnlyWhenNoOtherProviderFindsAPlayableStream() = runTest {
        val show1 = Series(MediaId("serienstream", "dark"), "Dark", "2017")
        val ep1 = Episode(MediaId("serienstream", "dark-s1e1"), show1.id, 1, 1, "Folge 1")
        val show2 = Series(MediaId("filmpalast", "dark"), "Dark", "2017")
        val ep2 = Episode(MediaId("filmpalast", "dark-s1e1"), show2.id, 1, 1, "Folge 1")

        val gatedProvider = FakeProvider(
            id = "serienstream", name = "Serienstream", hasSeries = true, supportsAccountLogin = true,
            series = listOf(show1),
            episodeMap = mapOf(show1.id to listOf(ep1)),
            gateMap = mapOf(ep1.id to (StreamGateReason.LOGIN_REQUIRED to listOf("VOE")))
        )
        val workingProvider = FakeProvider(
            id = "filmpalast", name = "Filmpalast", hasSeries = true,
            series = listOf(show2),
            episodeMap = mapOf(show2.id to listOf(ep2)),
            streamMap = mapOf(ep2.id to listOf(ResolvedStream("https://cdn/dark.m3u8", "Vidoza Deutsch")))
        )

        // Wenn Filmpalast einen freien Stream findet, bleibt fallbackGate null.
        val withAlternative = KairosStreamResolver(listOf(gatedProvider, workingProvider))
            .resolveEpisode("Dark", "Dark", "2017", null, 1, 1, setOf("serienstream", "filmpalast"))
            .last()
        assertEquals(1, withAlternative.sources.size)
        assertNull(withAlternative.fallbackGate)

        // Wenn Serienstream der einzige Weg ist, wird LOGIN_REQUIRED klar als fallbackGate geliefert.
        val onlyGated = KairosStreamResolver(listOf(gatedProvider))
            .resolveEpisode("Dark", "Dark", "2017", null, 1, 1, setOf("serienstream"))
            .last()
        assertTrue(onlyGated.sources.isEmpty())
        val gate = assertNotNull(onlyGated.fallbackGate)
        assertEquals(StreamGateReason.LOGIN_REQUIRED, gate.reason)
        assertEquals(listOf("Serienstream"), gate.providerNames)
        assertEquals(listOf("VOE"), gate.hosters)
        assertEquals("https://serienstream.to/r?t=test", gate.verificationUrl)
        assertTrue(gate.supportsAccountLogin)
        assertEquals(ProviderCheckOutcome.LOGIN_REQUIRED, onlyGated.providerResults.single().outcome)

        val captchaProvider = FakeProvider(
            id = "serienstream", name = "Serienstream", hasSeries = true, supportsAccountLogin = true,
            series = listOf(show1),
            episodeMap = mapOf(show1.id to listOf(ep1)),
            gateMap = mapOf(ep1.id to (StreamGateReason.CAPTCHA_REQUIRED to listOf("VOE")))
        )
        val onlyCaptcha = KairosStreamResolver(listOf(captchaProvider))
            .resolveEpisode("Dark", "Dark", "2017", null, 1, 1, setOf("serienstream"))
            .last()
        val captchaGate = assertNotNull(onlyCaptcha.fallbackGate)
        assertEquals(StreamGateReason.CAPTCHA_REQUIRED, captchaGate.reason)
        assertEquals("https://serienstream.to/r?t=test", captchaGate.verificationUrl)
        assertFalse("Account-Login" in captchaGate.userMessage())
    }
}
