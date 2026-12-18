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
        assertTrue(service.providerDescriptors().single().supportsAccountLogin)
    }

    @Test
    fun reportsLoginOrCaptchaOnlyWhenNoPlayableHosterExists() = runBlocking {
        val player = WebPlayer(
            fetch = { address, _ ->
                when {
                    "protected" in address -> SiteResponse(address, "<html><body>Geschützter Link – Bitte einloggen</body></html>")
                    "captcha" in address -> throw SiteHttpException(403, address, "<div class='cf-turnstile'>Verify you are human</div>")
                    else -> SiteResponse(address, """<video><source src="https://media.example.invalid/ok.m3u8"></video>""")
                }
            }
        )

        // Wenn ein freier Hoster funktioniert, darf kein Login/CAPTCHA gemeldet werden (nur letzter möglicher Weg).
        val withWorkingHoster = player.sourcesDetailed(
            embeds = listOf(
                Embed("https://serienstream.to/redirect/protected", "VOE", "https://serienstream.to/"),
                Embed("https://serienstream.to/redirect/working", "Vidoza", "https://serienstream.to/")
            ),
            supportsAccountLogin = true
        )
        assertEquals(1, withWorkingHoster.streams.size)
        assertEquals(null, withWorkingHoster.blockedBy)

        // Wenn KEIN freier Hoster funktioniert, wird Login klar gemeldet.
        val onlyLogin = player.sourcesDetailed(
            embeds = listOf(
                Embed("https://serienstream.to/redirect/protected", "VOE", "https://serienstream.to/")
            ),
            supportsAccountLogin = true
        )
        assertTrue(onlyLogin.streams.isEmpty())
        assertEquals(StreamGateReason.LOGIN_REQUIRED, onlyLogin.blockedBy)
        assertEquals(listOf("VOE"), onlyLogin.blockedHosters)

        // Bei reinem CAPTCHA/Bot-Schutz wird CAPTCHA_REQUIRED gemeldet.
        val onlyCaptcha = player.sourcesDetailed(
            embeds = listOf(
                Embed("https://hoster.example.invalid/captcha", "Streamtape", "https://serienstream.to/")
            ),
            supportsAccountLogin = false
        )
        assertTrue(onlyCaptcha.streams.isEmpty())
        assertEquals(StreamGateReason.CAPTCHA_REQUIRED, onlyCaptcha.blockedBy)
        assertEquals(listOf("Streamtape"), onlyCaptcha.blockedHosters)
    }

    @Test
    fun serienstreamParsesDataLinkTargetAndReportsLoginFallback() = runBlocking {
        val parser: SiteFetch = { address, _ ->
            if (address.endsWith("/episode-1")) {
                SiteResponse(
                    address,
                    """
                    <ul>
                      <li data-link-target="/redirect/12345" data-lang-key="1">
                        <h4>VOE</h4>
                      </li>
                    </ul>
                    """
                )
            } else {
                SiteResponse("https://serienstream.to/login", "<html><body>Geschützter Link</body></html>")
            }
        }
        val provider = xStreamSites(parser, WebPlayer(parser)).first { it.id == "serienstream" }
        val result = provider.resolveStreams(MediaId("serienstream", "/serie/test/staffel-1/episode-1"))
        assertTrue(result.streams.isEmpty())
        assertEquals(StreamGateReason.LOGIN_REQUIRED, result.blockedBy)
        assertEquals(listOf("VOE"), result.blockedHosters)
    }

    @Test
    fun serienstreamNestedAnchorAndDirectSlugSearchWorks() = runBlocking {
        val parser: SiteFetch = { address, _ ->
            when {
                "/suche?" in address -> SiteResponse(
                    address,
                    """
                    <div class="col-6">
                      <a href="/serie/dark-matter" class="text-decoration-none">
                        <div class="card cover-card">
                          <a href="/serie/dark-matter" class="d-block show-cover">
                            <picture><img src="/media/dark-matter.jpg" alt="Dark Matter"></picture>
                          </a>
                          <div class="card-body">
                            <h6 class="show-title">Dark Matter</h6>
                          </div>
                        </div>
                      </a>
                    </div>
                    """
                )
                "/api/search/suggest?" in address -> SiteResponse(
                    address,
                    """{"shows":[{"name":"Dark Winds","url":"/serie/dark-winds"}]}"""
                )
                address.endsWith("/serie/dark") -> SiteResponse(
                    address,
                    """<html><head><meta property="og:image" content="https://serienstream.to/media/dark.jpg"></head><body><h1>Dark</h1></body></html>"""
                )
                else -> throw SiteHttpException(404, address, "")
            }
        }
        val provider = xStreamSites(parser, WebPlayer(parser)).first { it.id == "serienstream" }
        val results = provider.searchSeries("Dark")
        assertEquals(
            listOf("/serie/dark-matter", "/serie/dark-winds", "/serie/dark"),
            results.map { it.id.value }
        )
        assertEquals("Dark Matter", results.first().title)
        assertEquals("Dark", results.last().title)
    }

    @Test
    fun providerAccountSessionCachesLoginAndResetsOnCredentialChange() = runBlocking {
        KairosProviderAccounts.clearAll()
        var loginCalls = 0
        var lastBody = ""
        val spec = ProviderLoginSpec("https://serienstream.to/login")
        val fakeGet: suspend (String, java.net.CookieManager) -> SiteResponse = { url, _ ->
            SiteResponse(url, """<form><input type="hidden" name="_token" value="csrf123"></form>""")
        }
        val fakePost: suspend (String, String, String, java.net.CookieManager) -> SiteResponse = { _, _, body, _ ->
            loginCalls++
            lastBody = body
            SiteResponse("https://serienstream.to/", "<html><a href='/logout'>Abmelden</a></html>")
        }

        KairosProviderAccounts.setCredentials("serienstream", ProviderCredentials("a@example.com", "pw1"))
        assertTrue(KairosProviderAccounts.ensureLoggedIn("serienstream", spec, fakePost, fakeGet))
        assertTrue("_token=csrf123" in lastBody)
        assertTrue(KairosProviderAccounts.ensureLoggedIn("serienstream", spec, fakePost, fakeGet))
        assertEquals(1, loginCalls)

        // Neue Zugangsdaten erzwingen frischen Login.
        KairosProviderAccounts.setCredentials("serienstream", ProviderCredentials("b@example.com", "pw2"))
        assertTrue(KairosProviderAccounts.ensureLoggedIn("serienstream", spec, fakePost, fakeGet))
        assertEquals(2, loginCalls)
        KairosProviderAccounts.clearAll()
    }

    @Test
    fun filmpalastDeduplicatesSeriesEpisodesAndUsesDirectSlugFallback() = runBlocking {
        val parser: SiteFetch = { address, _ ->
            when {
                "/search/title/Breaking" in address -> SiteResponse(
                    address,
                    """
                    <article>
                      <a href="//filmpalast.to/stream/breaking-bad-s04e13" class="rb" title="Breaking Bad S04E13">Breaking Bad S04E13</a>
                    </article>
                    <article>
                      <a href="//filmpalast.to/stream/breaking-bad-s04e12" class="rb" title="Breaking Bad S04E12">Breaking Bad S04E12</a>
                    </article>
                    """
                )
                "/search/title/Stranger" in address -> SiteResponse(address, "<html><body></body></html>")
                address.endsWith("/stream/stranger-things-s01e01") -> SiteResponse(
                    address,
                    """<html><body><h2 class="rb">Stranger Things S01E01</h2></body></html>"""
                )
                else -> throw SiteHttpException(404, address, "")
            }
        }
        val provider = xStreamSites(parser, WebPlayer(parser)).first { it.id == "filmpalast" }

        val bb = provider.searchSeries("Breaking Bad")
        assertEquals(1, bb.size)
        assertEquals("Breaking Bad", bb.single().title)
        assertEquals("/stream/breaking-bad-s04e13", bb.single().id.value)

        val st = provider.searchSeries("Stranger Things")
        assertEquals(1, st.size)
        assertEquals("Stranger Things", st.single().title)
        assertEquals("/stream/stranger-things-s01e01", st.single().id.value)
    }

    @Test
    fun browserCookiesNormalizeHostsAndMergeWithoutDuplicates() {
        KairosBrowserCookies.clear()
        KairosBrowserCookies.save("https://www.serienstream.to/r?t=abc", "__ddg1_=abc; __ddg2_=xyz", "Custom-UA/1.0")
        val snap = KairosBrowserCookies.forHost("sub.serienstream.to")
        assertEquals("Custom-UA/1.0", snap?.userAgent)
        assertEquals("__ddg1_=abc; __ddg2_=xyz", snap?.cookieHeader)

        val merged = KairosBrowserCookies.mergeCookieHeader(
            listOf("laravel_session=s1; __ddg1_=old"),
            snap?.cookieHeader
        )
        assertEquals("laravel_session=s1; __ddg1_=abc; __ddg2_=xyz", merged)
        KairosBrowserCookies.clear()
    }

    @Test
    fun resolvesDoodStreamPlaymogoPassMd5AndIgnoresFooterRecaptcha() = runBlocking {
        val player = WebPlayer(
            fetch = { address, referer ->
                when {
                    address == "https://playmogo.com/e/abc123" -> SiteResponse(
                        address,
                        """
                        <html><body>
                          <div class="video-js"></div>
                          <script>
                            $.get('/pass_md5/12345-hash/tok987', function(data) {
                              var src = data + makePlay();
                            });
                            function makePlay() { return "abcdefghij?token=tok987&expiry=" + Date.now(); }
                          </script>
                          <div class="g-recaptcha"></div>
                        </body></html>
                        """
                    )
                    address == "https://playmogo.com/pass_md5/12345-hash/tok987" -> {
                        assertEquals("https://playmogo.com/", referer)
                        SiteResponse(address, "https://cdn.playmogo.invalid/stream/prefix_")
                    }
                    else -> error("Unexpected URL: $address")
                }
            }
        )

        val res = player.sourcesDetailed(
            listOf(Embed("https://playmogo.com/e/abc123", "Doodstream Deutsch", "https://serienstream.to/"))
        )
        assertEquals(1, res.streams.size)
        assertEquals(null, res.blockedBy)
        val stream = res.streams.single()
        assertTrue(stream.url.startsWith("https://cdn.playmogo.invalid/stream/prefix_"))
        assertTrue("?token=tok987&expiry=" in stream.url)
        assertEquals("video/mp4", stream.mimeType)
        assertEquals("https://playmogo.com/", stream.headers["Referer"])
    }

    @Test
    fun unpacksPackerScriptAndPreventsFalsePositiveCaptchaOnUnlockedPlayers() = runBlocking {
        val packedHtml = """
            <html><body>
              <script>
                eval(function(p,a,c,k,e,d){return p}('0:"1://2.3.4/5.6"',7,7,'file|https|cdn|example|invalid|master|m3u8'.split('|'),0,{}))
              </script>
              <div class="g-recaptcha"></div>
            </body></html>
        """.trimIndent()
        val player = WebPlayer(fetch = { address, _ -> SiteResponse(address, packedHtml) })
        val res = player.sourcesDetailed(listOf(Embed("https://filemoon.example.invalid/e/xyz", "Filemoon", "https://serienstream.to/")))
        assertEquals(1, res.streams.size)
        assertEquals("https://cdn.example.invalid/master.m3u8", res.streams.single().url)
        assertEquals(null, res.blockedBy)

        // Entsperrter Player mit Footer-reCAPTCHA darf kein CAPTCHA_REQUIRED auslösen.
        assertEquals(
            null,
            detectStreamGate("https://playmogo.com/e/abc", 200, """<div class="video-js"></div><div class="g-recaptcha"></div>""")
        )
        // Echte DDoS-Guard HTTP-403-Seite muss weiterhin als CAPTCHA_REQUIRED erkannt werden.
        assertEquals(
            StreamGateReason.CAPTCHA_REQUIRED,
            detectStreamGate("https://serienstream.to/r?t=1", 403, """<html><head><title>DDoS-Guard</title></head></html>""")
        )
    }
}
