package de.kairos.tv

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetzkinoProviderTest {
    @Test
    fun searchCombinesMovieFeedsAndKeepsTheOriginalIdentifier() = runBlocking {
        val provider = NetzkinoProvider(
            fetch = {
                json(
                    """
                    {"posts":[{"title":"Film!","thumbnail":"https://poster.test/film.jpg","content":"Zusammenfassung",
                    "custom_fields":{"drm":false,"Jahr":["2015"],"Streaming":["Film D/film"],
                    "IMDb-Link":["http:/www.imdb.com/title/tt1234567"]}}]}
                    """
                )
            },
            graph = { query, variables ->
                assertTrue("allCmsMovies" in query)
                assertEquals("Film", variables.string("title"))
                json(
                    """
                    {"allCmsMovies":{"nodes":[
                      {"title":"Film","productionYear":2015,"imdbIdentifier":"tt1234567","hasDrm":false,
                       "isActive":true,"isStreamable":true,"videoSource":{"pmdUrl":"Film D/film.mp4"},
                       "widescreenImage":{"masterUrl":"https://poster.test/film-wide.jpg"}},
                      {"title":"Film 2","productionYear":2020,"hasDrm":false,"isActive":true,"isStreamable":true,
                       "videoSource":{"pmdUrl":"Film D/film2.mp4"}},
                      {"title":"Gesperrt","hasDrm":true,"isActive":true,"isStreamable":true,
                       "videoSource":{"pmdUrl":"Gesperrt.mp4"}}
                    ]}}
                    """
                )
            }
        )
        val movies = provider.search("Film")
        assertEquals(listOf("Film!", "Film 2"), movies.map(Movie::title))
        assertEquals(MediaId("netzkino", "Film D/film"), movies[0].id)
        assertEquals("https://poster.test/film-wide.jpg", movies[0].backdrop)
        assertEquals("tt1234567", movies[0].imdb)
        assertEquals("https://pmd.netzkino-seite.netzkino.de/Film%20D/film2.mp4", provider.resolve(movies[1].id))
    }

    @Test
    fun cachedMovieSearchSurvivesGraphqlFailure() = runBlocking {
        val provider = NetzkinoProvider(
            fetch = { json("""{"posts":[{"title":"Film","custom_fields":{"drm":false,"Streaming":["Film"]}}]}""") },
            graph = { _, _ -> throw IOException("offline") }
        )
        assertEquals("Film", provider.search("Film").single().title)
    }

    @Test
    fun seriesShowsPlayableEpisodesWithOrderedSeasonFallbacks() = runBlocking {
        val provider = NetzkinoProvider(
            fetch = { error("Series uses GraphQL") },
            graph = { query, variables ->
                if ("condition" !in query) {
                    assertEquals("Serie", variables.string("title"))
                    json(
                        """
                        {"allCmsSeries":{"nodes":[
                          {"slug":"serie","title":"Serie","productionYear":2019,"isActive":true,"imdbIdentifier":"tt1234567",
                           "coverImage":{"masterUrl":"https://poster.test/serie.jpg"}},
                          {"slug":"offline","title":"Offline","isActive":false}
                        ]}}
                        """
                    )
                } else {
                    assertEquals("serie", variables.string("slug"))
                    json(
                        """
                        {"allCmsSeries":{"nodes":[{"isActive":true,"cmsSeasonsBySeriesId":{"nodes":[
                          {"title":"Staffel 5","cmsEpisodesBySeasonId":{"nodes":[
                            {"title":"Fünf","episodeInSeason":1,"isActive":true,"hasDrm":false,
                             "videoSource":{"pmdUrl":"5.mp4"}},
                            {"title":"Gesperrt","episodeInSeason":2,"isActive":true,"hasDrm":true,
                             "videoSource":{"pmdUrl":"Gesperrt.mp4"}}
                          ]}},
                          {"title":"Staffel","cmsEpisodesBySeasonId":{"nodes":[
                            {"title":"Zwei","isActive":true,"hasDrm":false,"videoSource":{"pmdUrl":"2.mp4"}},
                            {"title":"Fehler","isActive":true,"hasDrm":false,"videoSource":{}}
                          ]}},
                          {"title":"Staffel 8","seasonInSeries":1,"cmsEpisodesBySeasonId":{"nodes":[
                            {"title":"Eins","episodeInSeason":8,"isActive":true,"hasDrm":false,
                             "videoSource":{"pmdUrl":"1.mp4"}}
                          ]}}
                        ]}}]}}
                        """
                    )
                }
            }
        )
        val service = StreamService(listOf(provider))
        val series = service.series("Serie").single()
        assertEquals("tt1234567", series.imdb)
        assertEquals("https://poster.test/serie.jpg", series.artwork)
        assertNull(service.resolve(series.id))
        val episodes = service.episodes(series.id)
        assertEquals(listOf("Eins", "Zwei", "Fünf"), episodes.map(Episode::title))
        assertEquals(listOf(1 to 8, 2 to 1, 5 to 1), episodes.map { it.season to it.number })
        assertEquals("https://pmd.netzkino-seite.netzkino.de/1.mp4", service.resolve(episodes.first().id))
    }

    private fun json(body: String) = JsonParser.parseString(body.trimIndent()).asJsonObject
}
