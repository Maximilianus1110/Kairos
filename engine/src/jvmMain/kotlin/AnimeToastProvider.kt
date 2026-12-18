package de.kairos.tv

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import org.jsoup.nodes.Document
import java.net.URI

internal class AnimeToastProvider(private val fetch: SiteFetch, private val player: WebPlayer) : StreamProvider {
    override val id = "animetoast"
    override val name = "AnimeToast"
    override val hasSeries = true

    override suspend fun search(query: String): List<Movie> = emptyList()

    override suspend fun searchSeries(query: String): List<Series> {
        val term = query.trim().take(150)
        if (term.isEmpty()) return emptyList()
        val path = "$BASE/wp-json/wp/v2/posts?search=${encode(term)}&per_page=24&_fields=link,title,excerpt"
        return JsonParser.parseString(fetch(path, BASE).body).asJsonArray.mapNotNull { item ->
            val post = item as? JsonObject ?: return@mapNotNull null
            val url = webAddress(BASE, post.string("link"))?.let(::siteUrl) ?: return@mapNotNull null
            val title = org.jsoup.Jsoup.parse(post.obj("title")?.string("rendered").orEmpty()).text()
            val excerpt = org.jsoup.Jsoup.parse(post.obj("excerpt")?.string("rendered").orEmpty()).text()
            if (title.isBlank() || !titleContains("$title $excerpt", term)) return@mapNotNull null
            Series(MediaId(id, URI(url).rawPath), title, "", overview = excerpt.take(500))
        }.distinctBy(Series::id)
    }

    override suspend fun episodes(id: MediaId): List<Episode> = supervisorScope {
        val page = page(id) ?: return@supervisorScope emptyList()
        val doc = fetch(page, BASE).document()
        val ajax = ajaxData(doc)
        if (ajax != null) {
            ajax.servers.take(5).map { server -> async {
                try {
                    episodesOnServer(ajax, server, page).objects("episodes").mapNotNull { row ->
                        val number = row.firstText("number").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                        Episode(MediaId(this@AnimeToastProvider.id, "${id.value}?episode=$number"), id, 1, number,
                            row.string("title").ifBlank { "Folge $number" })
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            } }.awaitAll().flatten().distinctBy(Episode::number).sortedBy(Episode::number)
        } else {
            // Inline player tabs use links of the form ?link=N. Keep links for the same
            // episode together so the player can use multiple hosts.
            episodeLinks(doc, doc.location()).entries.sortedBy { it.key }.map { (number, _) ->
                Episode(MediaId(this@AnimeToastProvider.id, "${id.value}?episode=$number"), id, 1, number, "Folge $number")
            }
        }
    }

    override suspend fun resolve(id: MediaId) = streams(id).firstOrNull()?.url

    override suspend fun streams(id: MediaId): List<ResolvedStream> = resolveStreams(id).streams

    override suspend fun resolveStreams(id: MediaId): StreamResolutionResult = supervisorScope {
        val page = page(id) ?: return@supervisorScope StreamResolutionResult(emptyList())
        val number = URI(page).rawQuery?.removePrefix("episode=")?.toIntOrNull()
            ?: return@supervisorScope StreamResolutionResult(emptyList())
        val show = page.substringBefore('?')
        val doc = fetch(show, BASE).document()
        val ajax = ajaxData(doc)
        val embeds = if (ajax != null) {
            ajax.servers.take(5).map { server -> async {
                try {
                    val link = webAddress(show, episodesOnServer(ajax, server, show, number).string("url"))
                    link?.let { Embed(it, URI(it).host, show) }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            } }.awaitAll().filterNotNull()
        } else {
            episodeLinks(doc, doc.location())[number].orEmpty().take(5).map { entry -> async {
                try {
                    val result = fetch(entry, show).document()
                    val element = result.selectFirst("#player-embed iframe[src], #player-embed a[href]")
                    val value = element?.let { it.attr("src").ifBlank { it.attr("href") } }.orEmpty()
                    val link = webAddress(result.location(), value)
                    link?.let { Embed(it, URI(it).host, result.location()) }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            } }.awaitAll().filterNotNull()
        }
        player.sourcesDetailed(embeds)
    }

    private fun episodeLinks(doc: Document, page: String) = doc.select("a.multilink-btn[href]")
        .mapNotNull { anchor ->
            val title = anchor.text().trim()
            val number = inlineEpisode.matchEntire(title)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it > 0 } ?: return@mapNotNull null
            val url = webAddress(page, anchor.attr("href"))?.let(::siteUrl) ?: return@mapNotNull null
            if (URI(url).rawPath != URI(page).rawPath || !URI(url).rawQuery.orEmpty().matches(Regex("link=[0-9]+"))) {
                return@mapNotNull null
            }
            number to url
        }.groupBy({ it.first }, { it.second })

    private fun ajaxData(doc: Document): Ajax? {
        val title = doc.selectFirst(".simple-iframe-player[data-title]")?.attr("data-title")?.takeIf(String::isNotBlank)
            ?: return null
        val nonce = noncePattern.find(doc.outerHtml())?.groupValues?.get(1) ?: return null
        val servers = doc.select("select.server-select option[value]").mapNotNull { it.attr("value").toIntOrNull() }
        return Ajax(title, nonce, servers)
    }

    private suspend fun episodesOnServer(ajax: Ajax, server: Int, ref: String, episode: Int? = null): JsonObject {
        val url = "$BASE/wp-admin/admin-ajax.php?action=get_episode_data&title=${encode(ajax.title)}" +
            "&server=$server&nonce=${encode(ajax.nonce)}" + (episode?.let { "&episode=$it" } ?: "")
        val data = JsonParser.parseString(fetch(url, ref).body).asJsonObject
        return if (data.firstText("success") == "true") data.obj("data") ?: JsonObject() else JsonObject()
    }

    private fun page(id: MediaId): String? =
        if (id.provider == this.id && id.value.startsWith("/") && !id.value.startsWith("//")) {
            webAddress(BASE, id.value)?.let(::siteUrl)
        } else null

    private fun siteUrl(url: String): String? =
        url.takeIf { URI(it).host.lowercase().removePrefix("www.") == "animetoast.cc" }

    private data class Ajax(val title: String, val nonce: String, val servers: List<Int>)

    private companion object {
        const val BASE = "https://www.animetoast.cc"
        val noncePattern = Regex("""iframe_loader\s*=\s*\{[^}]*?"nonce":"([^"]+)"""")
        val inlineEpisode = Regex("""(?i)(?:Episode\s*|Folge\s*|E\s*)?(\d+)""")
    }
}
