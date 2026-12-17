package de.kairos.tv

import com.google.gson.JsonParser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.test.*

class StreamServiceTest {
    @Test
    fun providersRunConcurrentlyAndOneFailureKeepsTheOtherResult() = runBlocking {
        val movie = Movie(MediaId("working", "movie"), "Film", "")
        val firstStarted = CompletableDeferred<Unit>()
        val secondStarted = CompletableDeferred<Unit>()
        val service = StreamService(listOf(
            provider("offline") {
                firstStarted.complete(Unit)
                secondStarted.await()
                throw IOException()
            },
            provider("working") {
                secondStarted.complete(Unit)
                firstStarted.await()
                listOf(movie, movie)
            }
        ))
        val result = withTimeout(2_000) { service.catalog(null, "Film") }
        assertEquals(listOf(movie), result.movies)
        assertEquals(listOf("offline"), result.unavailable)
    }

    @Test
    fun archiveSearchRequiresPublicDomainAndResolverRechecksIt() = runBlocking {
        val provider = InternetArchiveProvider { url ->
            val json = when {
                "advancedsearch" in url -> """
                    {"response":{"docs":[
                        {"identifier":"known","title":"Film","licenseurl":"http://creativecommons.org/licenses/publicdomain/"},
                        {"identifier":"restricted","title":"Unknown"}
                    ]}}"""
                url.endsWith("known") -> """
                    {"metadata":{"licenseurl":"https://creativecommons.org/publicdomain/zero/1.0/"},
                     "files":[{"name":"Private.mp4","private":"true"},{"name":"Public film.mp4"}]}"""
                else -> """{"metadata":{},"files":[{"name":"Restricted.mp4"}]}"""
            }
            JsonParser.parseString(json).asJsonObject
        }
        val movie = provider.search("Film").single()
        assertEquals("https://archive.org/download/known/Public%20film.mp4", provider.resolve(movie.id))
        assertNull(provider.resolve(MediaId(provider.id, "restricted")))
    }

    @Test
    fun alternativeMoviesNeedMatchingImdbOrTitleAndYear() = runBlocking {
        val movie = Movie(MediaId("primary", "first"), "Filmtitel", "2020", imdb = "tt1234567")
        val alternate = Movie(MediaId("second", "same-film"), "Übersetzter Titel", "", imdb = "tt1234567")
        val remake = Movie(MediaId("second", "new-film"), "Filmtitel", "2024")
        val sameTitle = Movie(MediaId("second", "same-title"), "Film-Titel", "2020")
        val conflictingImdb = Movie(MediaId("second", "other"), "Filmtitel", "2020", imdb = "tt8765432")
        val service = StreamService(listOf(
            provider("primary") { error("The selected source should not be searched again") },
            provider("second") { listOf(alternate, remake, sameTitle, conflictingImdb) }
        ))
        assertEquals(listOf(movie, alternate, sameTitle), service.movieSources(movie))
    }

    private fun provider(source: String, load: suspend () -> List<Movie>) = object : StreamProvider {
        override val id = source
        override val name = source
        override suspend fun search(query: String) = load()
        override suspend fun resolve(id: MediaId): String? = null
    }
}
