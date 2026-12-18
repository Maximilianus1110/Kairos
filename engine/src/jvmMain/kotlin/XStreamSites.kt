package de.kairos.tv

import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

internal data class XStreamSite(
    val id: String,
    val name: String,
    val base: String,
    val searchPath: (String) -> String,
    val cards: String,
    val kind: (String, Element) -> String?,
    val embeds: (Document) -> List<Embed>,
    val series: Boolean = false,
    val login: ProviderLoginSpec? = null,
)

internal fun loginSpecFor(providerId: String): ProviderLoginSpec? =
    xStreamConfigs.firstOrNull { it.id == providerId }?.login

internal fun xStreamSites(fetch: SiteFetch = ::fetchSite, player: WebPlayer = WebPlayer(fetch)): List<StreamProvider> =
    xStreamConfigs.map { HtmlStreamProvider(it, fetch, player) } + listOf(MoflixProvider(fetch, player), AnimeToastProvider(fetch, player))

internal class HtmlStreamProvider(
    private val site: XStreamSite,
    private val fetch: SiteFetch,
    private val player: WebPlayer,
) : StreamProvider {
    override val id = site.id
    override val name = site.name
    override val hasSeries = site.series
    override val supportsAccountLogin = site.login != null
    private val searchLock = Mutex()
    private var lastSearch: Pair<String, Pair<Long, List<SiteItem>>>? = null

    private suspend fun activeFetch(): SiteFetch {
        val login = site.login ?: return fetch
        if (fetch !== ::fetchSite) return fetch
        if (KairosProviderAccounts.hasCredentials(site.id)) {
            runCatching { KairosProviderAccounts.ensureLoggedIn(site.id, login) }
        }
        val jar = KairosProviderAccounts.cookieManagerFor(site.id)
        return { url, referer -> requestSite(url, referer, cookies = jar) }
    }

    override suspend fun search(query: String) = lookup(query).filter { it.kind == "movie" }.map { item ->
        Movie(MediaId(id, item.path), item.title, item.year, item.artwork)
    }

    override suspend fun searchSeries(query: String) = lookup(query).filter { it.kind == "series" }.map { item ->
        Series(MediaId(id, item.path), item.title, item.year, item.artwork)
    }

    private suspend fun lookup(query: String): List<SiteItem> = searchLock.withLock {
        val term = query.trim().take(150)
        if (term.isEmpty()) return@withLock emptyList()
        val key = if (site.id == "aniworld") "" else term
        val now = System.nanoTime()
        val cached = lastSearch?.takeIf { it.first == key && (now - it.second.first) / 1_000_000 < 90_000 }
        val items = cached?.second?.second ?: run {
            val currentFetch = activeFetch()
            val url = site.base + site.searchPath(encode(term))
            val doc = currentFetch(url, site.base).document()
            val htmlItems = doc.select(site.cards).mapNotNull { anchor -> parseCard(anchor) }
            val extraItems = when (site.id) {
                "serienstream" -> serienstreamExtraSearch(term, htmlItems, currentFetch)
                "filmpalast" -> filmpalastDirectSeriesSearch(term, htmlItems, currentFetch)
                else -> emptyList()
            }
            (htmlItems + extraItems)
                .distinctBy { item ->
                    if (site.id == "filmpalast" && item.kind == "series") {
                        item.path.removeSuffix("/").replace(filmpalastEpisodeSuffix, "")
                    } else {
                        item.path
                    }
                }
                .also { lastSearch = key to (now to it) }
        }
        items.filter { titleContains(it.title, term) }.take(30)
    }

    private suspend fun serienstreamExtraSearch(
        term: String,
        existing: List<SiteItem>,
        currentFetch: SiteFetch
    ): List<SiteItem> {
        val extras = mutableListOf<SiteItem>()
        // 1. Schneller Suggest-Endpunkt (~1 KB JSON) liefert alphabetische Treffer direkt aus dem Katalog
        runCatching {
            val suggestRes = currentFetch("${site.base}/api/search/suggest?term=${encode(term)}", site.base)
            val root = JsonParser.parseString(suggestRes.body) as? com.google.gson.JsonObject
            root?.objects("shows").orEmpty().forEach { show ->
                val name = show.string("name").trim()
                val rawUrl = show.string("url").trim()
                val path = sitePath(site.base, rawUrl)
                if (name.isNotBlank() && path != null && site.kind(path, org.jsoup.nodes.Element("a")) == "series") {
                    extras.add(SiteItem(path, name, "", "series", null))
                }
            }
        }
        // 2. Direkter Slug-Fallback für kurze/exakte Titel (z. B. "Dark" -> /serie/dark), die auf Seite 1 von /suche fehlen
        val allSoFar = existing + extras
        val slug = slugify(term)
        val directPath = "/serie/$slug"
        if (slug.length >= 2 && allSoFar.none { it.path.equals(directPath, ignoreCase = true) }) {
            runCatching {
                val res = currentFetch(site.base + directPath, site.base)
                val doc = res.document()
                val resolvedPath = sitePath(doc.location(), doc.location()) ?: directPath
                if (resolvedPath.trimEnd('/').count { it == '/' } == 2 && resolvedPath.startsWith("/serie/")) {
                    val heading = doc.selectFirst("h1")?.text()?.trim()
                        ?.replace(Regex("""\s+stream$""", RegexOption.IGNORE_CASE), "")
                        ?.trim()
                        ?.takeIf { it.isNotBlank() } ?: term
                    val art = doc.selectFirst("meta[property=og:image]")?.attr("content")
                        ?.let { webAddress(doc.location(), it) }
                    extras.add(SiteItem(resolvedPath, heading, "", "series", art))
                }
            }
        }
        return extras
    }

    private suspend fun filmpalastDirectSeriesSearch(
        term: String,
        existing: List<SiteItem>,
        currentFetch: SiteFetch
    ): List<SiteItem> {
        val slug = slugify(term)
        if (slug.length < 2) return emptyList()
        val expectedPrefix = "/stream/$slug"
        if (existing.any { it.kind == "series" && it.path.removeSuffix("/").replace(filmpalastEpisodeSuffix, "").equals(expectedPrefix, ignoreCase = true) }) {
            return emptyList()
        }
        val directPath = "$expectedPrefix-s01e01"
        return runCatching {
            val res = currentFetch(site.base + directPath, site.base)
            val doc = res.document()
            val resolvedPath = sitePath(doc.location(), doc.location()) ?: directPath
            if (!filmpalastEpisodeSuffix.containsMatchIn(resolvedPath)) return@runCatching emptyList()
            val heading = doc.selectFirst("h2.rb, h1")?.text()?.trim()
                ?.replace(filmpalastTitleEpisodeSuffix, "")
                ?.replace(Regex("""\s+stream$""", RegexOption.IGNORE_CASE), "")
                ?.trim()
                ?.takeIf { it.isNotBlank() } ?: term
            listOf(SiteItem(resolvedPath, heading, "", "series", null))
        }.getOrDefault(emptyList())
    }

    private fun slugify(raw: String): String = raw.lowercase()
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace(Regex("""[^a-z0-9]+"""), "-")
        .trim('-')

    private fun parseCard(anchor: Element): SiteItem? {
        val path = sitePath(anchor.baseUri(), anchor.attr("href")) ?: return null
        val kind = site.kind(path, anchor) ?: return null
        val card = anchor.closest("article, .card, .movie-card, .movie-short-card, .popular-spotlight-card, .entry")
            ?: anchor
        val rawTitle = listOf(
            anchor.attr("title"),
            anchor.selectFirst("h2, h3, .title, .show-title, [class*='card__title']")?.text(),
            card.selectFirst("h2, h3, .title, .show-title, h6")?.text(),
            anchor.selectFirst("img[alt]")?.attr("alt"),
            card.selectFirst("img[alt]")?.attr("alt"),
            anchor.text()
        ).firstOrNull { !it.isNullOrBlank() }
            ?.replace(zeroWidthChars, "")
            ?.replace(Regex("""\s+stream$""", RegexOption.IGNORE_CASE), "")
            ?.let { if (site.id == "filmpalast" && kind == "series") it.replace(filmpalastTitleEpisodeSuffix, "") else it }
            ?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val artwork = card.selectFirst("img")?.let { image ->
            webAddress(image.baseUri(), image.attr("data-src").ifBlank { image.attr("src") })
        }
        val year = yearPattern.find(card.text())?.value.orEmpty()
        return SiteItem(path, rawTitle, year, kind, artwork)
    }

    override suspend fun episodes(id: MediaId): List<Episode> = loadEpisodes(id, targetSeason = null)

    override suspend fun episodesForSeason(id: MediaId, season: Int): List<Episode> =
        loadEpisodes(id, targetSeason = season)

    private suspend fun loadEpisodes(id: MediaId, targetSeason: Int?): List<Episode> = supervisorScope {
        val url = page(id) ?: return@supervisorScope emptyList()
        val currentFetch = activeFetch()
        val show = currentFetch(url, site.base).document()
        if (site.id == "filmpalast") {
            val prefix = id.value.removeSuffix("/").replace(Regex("""-?s\d+e\d+$"""), "")
            val pattern = Regex(Regex.escape(prefix) + """-?s(\d+)e(\d+)/?$""")
            return@supervisorScope show.select("a[href]").mapNotNull { anchor ->
                val path = sitePath(anchor.baseUri(), anchor.attr("href")) ?: return@mapNotNull null
                val match = pattern.matchEntire(path) ?: return@mapNotNull null
                val season = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                if (targetSeason != null && season != targetSeason) return@mapNotNull null
                val episode = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                Episode(MediaId(this@HtmlStreamProvider.id, path), id, season, episode, "Folge $episode")
            }.distinctBy { it.season to it.number }.sortedWith(compareBy(Episode::season, Episode::number))
        }
        if (site.id == "streamcloud") {
            val embed = show.selectFirst("iframe[src*=/serial/]")?.absUrl("src")?.takeIf(::isCatalogEmbed)
            if (embed != null) {
                val data = catalogEmbedData(currentFetch(embed, url))?.obj("tv") ?: return@supervisorScope emptyList()
                return@supervisorScope data.objects("seasons").flatMap { season ->
                    val seasonNumber = season.firstText("season_number").toIntOrNull() ?: return@flatMap emptyList()
                    if (targetSeason != null && seasonNumber != targetSeason) return@flatMap emptyList()
                    season.objects("episodes").mapNotNull { episode ->
                        val number = episode.firstText("episode_number").toIntOrNull() ?: return@mapNotNull null
                        if (extractEmbeds(episode, embed).isEmpty()) return@mapNotNull null
                        Episode(MediaId(this@HtmlStreamProvider.id, "${id.value.trimEnd('/')}/staffel-$seasonNumber/episode-$number"),
                            id, seasonNumber, number, episode.string("title").ifBlank { "Folge $number" })
                    }
                }.sortedWith(compareBy(Episode::season, Episode::number))
            }
        }
        val seasonEntries = show.select("a[href], option[value]").mapNotNull { element ->
            val raw = element.attr("href").ifBlank { element.attr("value") }
            val path = sitePath(element.baseUri(), raw) ?: return@mapNotNull null
            val prefix = id.value.trimEnd('/') + "/"
            if (!path.startsWith(prefix)) return@mapNotNull null
            val suffix = path.removePrefix(prefix.dropLast(1))
            val match = seasonPath.matchEntire(suffix) ?: return@mapNotNull null
            val seasonNum = match.groupValues[1].toIntOrNull()
            seasonNum to (site.base + path)
        }.distinctBy { it.second }.filter { it.second != url }

        val seasons = if (targetSeason != null) {
            seasonEntries.filter { it.first == targetSeason }.map { it.second }.ifEmpty {
                listOf("${site.base}${id.value.trimEnd('/')}/staffel-$targetSeason")
            }
        } else {
            seasonEntries.map { it.second }.take(24)
        }

        val pages = listOf(show) + seasons.chunked(5).flatMap { batch ->
            batch.map { address -> async {
                try { currentFetch(address, url).document() }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            } }.awaitAll().filterNotNull()
        }
        pages.flatMap { doc -> doc.select("a[href]").mapNotNull { anchor ->
            val path = sitePath(anchor.baseUri(), anchor.attr("href")) ?: return@mapNotNull null
            val prefix = id.value.trimEnd('/') + "/"
            if (!path.startsWith(prefix)) return@mapNotNull null
            val suffix = path.removePrefix(prefix.dropLast(1))
            val numbers = episodePath.matchEntire(suffix) ?: return@mapNotNull null
            val season = numbers.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            if (targetSeason != null && season != targetSeason) return@mapNotNull null
            val episode = numbers.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val title = anchor.attr("title").ifBlank { anchor.text().trim() }.takeUnless {
                it.isBlank() || it.all(Char::isDigit)
            } ?: "Folge $episode"
            Episode(MediaId(this@HtmlStreamProvider.id, path), id, season, episode, title)
        } }.distinctBy { it.season to it.number }.sortedWith(compareBy(Episode::season, Episode::number))
    }

    override suspend fun resolve(id: MediaId) = streams(id).firstOrNull()?.url

    override suspend fun streams(id: MediaId): List<ResolvedStream> = resolveStreams(id).streams

    override suspend fun resolveStreams(id: MediaId): StreamResolutionResult {
        val url = page(id) ?: return StreamResolutionResult(emptyList())
        val currentFetch = activeFetch()
        if (site.id == "einschalten") {
            val number = URI(url).path.removePrefix("/movies/").takeIf { it.matches(Regex("[0-9]+")) }
                ?: return StreamResolutionResult(emptyList())
            val watch = currentFetch(site.base + "/api/movies/$number/watch", url)
            val payload = JsonParser.parseString(watch.body) as? com.google.gson.JsonObject
                ?: return StreamResolutionResult(emptyList())
            return player.sourcesDetailed(listOf(Embed(payload.string("streamUrl"), site.name, url)), supportsAccountLogin, currentFetch)
        }
        if (site.id == "streamcloud") {
            val episode = Regex("""^(.*)/staffel-(\d+)/episode-(\d+)$""").matchEntire(id.value)
            if (episode != null) {
                val showUrl = site.base + episode.groupValues[1]
                val show = currentFetch(showUrl, site.base).document()
                val embed = show.selectFirst("iframe[src*=/serial/]")?.absUrl("src")?.takeIf(::isCatalogEmbed)
                    ?: return StreamResolutionResult(emptyList())
                val data = catalogEmbedData(currentFetch(embed, showUrl))?.obj("tv")
                    ?: return StreamResolutionResult(emptyList())
                val match = data.objects("seasons").firstOrNull {
                    it.firstText("season_number") == episode.groupValues[2]
                }?.objects("episodes")?.firstOrNull { it.firstText("episode_number") == episode.groupValues[3] }
                    ?: return StreamResolutionResult(emptyList())
                return player.sourcesDetailed(extractEmbeds(match, embed), supportsAccountLogin, currentFetch)
            }
        }
        if (site.id == "filmo") return player.sourcesDetailed(filmoEmbeds(url), supportsAccountLogin, currentFetch)
        val response = try {
            currentFetch(url, site.base)
        } catch (e: SiteHttpException) {
            val gate = detectStreamGate(e.url, e.status, e.body, supportsAccountLogin)
            return if (gate != null) {
                StreamResolutionResult(emptyList(), blockedBy = gate, blockedHosters = listOf(site.name), blockedUrl = e.url)
            } else {
                throw e
            }
        }
        val doc = response.document()
        if (sitePath(doc.location(), doc.location()) == null) return StreamResolutionResult(emptyList())
        val embeds = site.embeds(doc) + webVideoTags(doc)
        if (embeds.isEmpty()) {
            val gate = detectStreamGate(response.url, 200, response.body, supportsAccountLogin)
            if (gate != null) {
                return StreamResolutionResult(emptyList(), blockedBy = gate, blockedHosters = listOf(site.name), blockedUrl = response.url)
            }
            return StreamResolutionResult(emptyList())
        }
        return player.sourcesDetailed(embeds, supportsAccountLogin, currentFetch)
    }

    private fun page(id: MediaId): String? {
        if (id.provider != site.id || !id.value.startsWith("/") || id.value.startsWith("//")) return null
        return webAddress(site.base, id.value)?.takeIf { sitePath(site.base, it) != null }
    }

    private fun sitePath(base: String, raw: String): String? {
        val url = webAddress(base, raw) ?: return null
        val uri = URI(url)
        val actual = uri.host.lowercase().removePrefix("www.")
        val expected = URI(site.base).host.lowercase().removePrefix("www.")
        return uri.rawPath.takeIf { actual == expected && it.length > 1 }
    }

    private data class SiteItem(val path: String, val title: String, val year: String, val kind: String, val artwork: String?)

    private companion object {
        val yearPattern = Regex("""(?<!\d)(?:19[0-9]{2}|20[0-9]{2})(?!\d)""")
        val seasonPath = Regex("""/(?:staffel-|season-)?(\d+)/?""")
        val episodePath = Regex("""/(?:staffel-|season-)?(\d+)/(?:episode-|folge-)?(\d+)/?""")
        val filmpalastEpisodeSuffix = Regex("""-?s\d+e\d+$""", RegexOption.IGNORE_CASE)
        val filmpalastTitleEpisodeSuffix = Regex("""\s+s\d+e\d+$""", RegexOption.IGNORE_CASE)
        val zeroWidthChars = Regex("""[\u200B-\u200D\uFEFF]""")
    }
}

private val titleStopWords = setOf("der", "die", "das", "the", "a", "an", "ein", "eine", "und", "and", "of", "von", "teil", "part")

internal fun titleContains(title: String, query: String): Boolean {
    fun normalize(input: String) = input.lowercase()
        .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .trim()
    val normalized = normalize(title)
    if (normalized.isBlank()) return false
    val rawTokens = normalize(query).split(' ').filter(String::isNotEmpty)
    if (rawTokens.isEmpty()) return false
    val significant = rawTokens.filter { it !in titleStopWords }.ifEmpty { rawTokens }
    if (significant.all { it in normalized }) return true
    // Toleranter Fallback bei längeren Titeln mit Untertitel (z. B. „Dune: Teil 2“ vs. „Dune 2“)
    val hits = significant.count { it in normalized }
    return significant.size >= 3 && hits * 2 >= significant.size && significant.first() in normalized
}

private fun Document.embedAttributes(selector: String, vararg attrs: String): List<Embed> = select(selector)
    .sortedBy { row ->
        val language = row.attr("data-language-id").ifBlank { row.attr("data-lang-key") }
        when (language) { "1" -> 0; "" -> 1; else -> 2 }
    }.mapNotNull { element ->
        val url = attrs.firstNotNullOfOrNull { attr -> webAddress(location(), element.attr(attr)) } ?: return@mapNotNull null
        if (isTrailer(url)) return@mapNotNull null
        val group = element.closest(".currentStreamLinks")
        val baseLabel = listOf(
            element.attr("data-provider-name"),
            element.selectFirst("h4")?.text(),
            group?.selectFirst(".hostName")?.text(),
            element.attr("title"),
            URI(url).host
        ).firstNotNullOf { it?.takeIf(String::isNotBlank) }
        val langLabel = element.attr("data-language-label").trim()
        val label = if (langLabel.isNotBlank() && langLabel.lowercase() !in baseLabel.lowercase()) {
            "$baseLabel $langLabel"
        } else {
            baseLabel
        }
        Embed(url, label, location())
    }

private fun webVideoTags(doc: Document): List<Embed> =
    doc.embedAttributes("video[src], video source[src], video[data-src], video source[data-src]", "src", "data-src")

private val xStreamConfigs = listOf(
    XStreamSite("einschalten", "Einschalten", "https://einschalten.in", { "/search?query=$it" },
        "a[title][href^=/movies/]", { path, _ -> "movie".takeIf { path.matches(Regex("/movies/[0-9]+")) } }, { emptyList() }),
    XStreamSite("filmo", "Filmo", "https://filmo.to", { "/search?q=$it" },
        "a.popular-spotlight-card__link[href*=/movies/], a[href*=/movies/]:has(img)", { path, _ ->
            "movie".takeIf { path.trimEnd('/').count { it == '/' } == 2 }
        }, { emptyList() }),
    XStreamSite("filmpalast", "Filmpalast", "https://filmpalast.to", { "/search/title/$it" },
        "a.rb[title][href*=/stream/]", { path, anchor -> when {
            "-english" in path -> null
            Regex("""-?s\d+e\d+$""").containsMatchIn(path) -> "series"
            anchor.closest("article")?.text()?.contains("Staffel") == true -> "series"
            else -> "movie"
        } }, { doc -> doc.embedAttributes(".currentStreamLinks a[data-player-url], .currentStreamLinks a[href]",
            "data-player-url", "href") }, series = true),
    XStreamSite("hdfilme", "HDFilme", "https://www.hdfilme-tv.co",
        { "/index.php?do=search&subaction=search&story=$it" }, "a.movie-poster-link[href]",
        { _, anchor -> "movie".takeUnless { "staffel" in anchor.attr("title").lowercase() } },
        { doc -> doc.embedAttributes("li[data-link]", "data-link") }),
    XStreamSite("kellerkino", "Kellerkino", "https://www.kellerkino.com", { "/search/$it/" },
        "article.movie-card a.movie-thumb[href]", { _, _ -> "movie" },
        { doc -> doc.embedAttributes("[data-nfo-player-panel] template iframe[src]", "src") }),
    XStreamSite("movie2k", "Movie2k", "https://movie2k.cx", { "/search?q=$it" },
        "a[href^=/stream/]:not(:has(img))", { _, anchor -> "movie".takeUnless { anchor.text().startsWith("Ansehen") } },
        { doc -> doc.embedAttributes("select option[data-index][value]", "value") }),
    XStreamSite("streamcloud", "Streamcloud", "https://streamcloud.ws", { "/suche?q=$it" },
        "a.cv[title][href]", { path, _ -> when {
            path.startsWith("/filme/") -> "movie"
            path.startsWith("/serie/") -> "series"
            else -> null
        } }, { doc -> doc.embedAttributes("#player iframe[src], .player iframe[src]", "src") }, series = true),
    XStreamSite("serienstream", "Serienstream", "https://serienstream.to", { "/suche?term=$it" },
        "a.show-cover[href^=/serie/], a.text-decoration-none[href^=/serie/]",
        { path, _ -> "series".takeIf { path.trimEnd('/').count { it == '/' } == 2 } },
        { doc -> doc.embedAttributes(
            "button.link-box[data-play-url], [data-link-target], a.watchEpisode[href*=/redirect/]",
            "data-play-url", "data-link-target", "href"
        ) }, series = true, login = ProviderLoginSpec("https://serienstream.to/login")),
    XStreamSite("aniworld", "AniWorld", "https://aniworld.to", { "/animes" },
        "li > a[href^=/anime/]", { path, _ -> "series".takeIf { path.trimEnd('/').count { it == '/' } == 2 } },
        { doc -> doc.embedAttributes(
            "[data-play-url], [data-link-target], a.watchEpisode[href*=/redirect/], iframe[allowfullscreen][src]",
            "data-play-url", "data-link-target", "href", "src"
        ) }, series = true, login = ProviderLoginSpec("https://aniworld.to/login")),
)
