package de.kairos.tv

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class XStreamSitesTest {
    @Test
    fun sourcesResolvePublicPlayerApiWithHeadersAndExcludeDemoClips() = runBlocking {
        val player = WebPlayer(
            fetch = { address, _ ->
                SiteResponse(address, """<video><source src="https://test-videos.co.uk/demo.mp4"></video>""")
            },
            post = { address, ref, body ->
                assertEquals("https://vidara.to/api/stream", address)
                assertEquals("https://vidara.to/", ref)
                assertEquals("TestId", body.string("filecode"))
                SiteResponse(address, """{"streaming_url":"https://media.example.invalid/stream.m3u8"}""")
            }
        )
        val links = player.sources(listOf(
            Embed("https://vidara.to/e/TestId", "Vidara", "https://filmpalast.to/"),
            Embed("https://video.example.invalid/fake", "Demo", "https://filmpalast.to/"),
            Embed("https://127.0.0.1/stream.m3u8", "Local", "https://filmpalast.to/")
        ))
        assertEquals(1, links.size)
        assertEquals("https://media.example.invalid/stream.m3u8", links.first().url)
        assertEquals("https://vidara.to", links.first().headers["Origin"])
        assertEquals("application/x-mpegURL", links.first().mimeType)
    }

    @Test
    fun sameTitleCanExposeMultipleFilmLinks() = runBlocking {
        val parser: SiteFetch = { address, _ ->
            val html = if ("/search/" in address) """
                <a class="rb" href="/stream/film" title="Kino Film">Kino Film</a>
                <a class="rb" href="https://private.example.invalid/stream/film" title="Kino Film">Kino Film</a>
            """ else """
                <ul class="currentStreamLinks"><p class="hostName">Host A</p>
                  <a data-player-url="https://media-one.example.invalid/video.mp4"></a></ul>
                <ul class="currentStreamLinks"><p class="hostName">Host B</p>
                  <a href="https://media-two.example.invalid/index.m3u8"></a></ul>
            """
            SiteResponse(address, html)
        }
        val service = StreamService(xStreamSites(parser, WebPlayer(parser)).filter { it.id == "filmpalast" })
        val movie = service.catalog(null, "Kino Film").movies.single()
        assertEquals(listOf("Host A", "Host B"), service.streams(movie.id).map { it.label })
        assertTrue(service.streams(MediaId(movie.id.provider, "//private.example.invalid/film")).isEmpty())
    }

    @Test
    fun seasonAndEpisodeOrderUsesAddressAndIgnoresUnrelatedTitles() = runBlocking {
        val parser: SiteFetch = { address, _ ->
            SiteResponse(address, """
                <a href="/serie/serie/staffel-2/episode-3">3</a>
                <a href="/serie/serie/staffel-1/episode-8" title="Finale">8</a>
                <a href="/serie/andere-serie/staffel-1/episode-1">1</a>
                <a href="/serie/serie/staffel-2/episode-3">3</a>
            """)
        }
        val service = StreamService(xStreamSites(parser).filter { it.id == "serienstream" })
        val episodes = service.episodes(MediaId("serienstream", "/serie/serie"))
        assertEquals(listOf(1 to 8, 2 to 3), episodes.map { it.season to it.number })
        assertEquals("Finale", episodes.first().title)
    }
}
