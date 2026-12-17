@file:OptIn(ExperimentalEncodingApi::class)

package de.kairos.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.supervisorScope
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayOutputStream
import java.net.CookieManager
import java.net.URI
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal const val PLAYER_AGENT = "Mozilla/5.0 (Android 13; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"

internal data class SiteResponse(val url: String, val body: String, val type: String = "") {
    fun document(): Document = Jsoup.parse(body, url)
}

internal typealias SiteFetch = suspend (String, String?) -> SiteResponse

internal suspend fun fetchSite(url: String, referer: String? = null): SiteResponse = requestSite(url, referer)

internal suspend fun postSite(url: String, referer: String, body: JsonObject): SiteResponse =
    requestSite(url, referer, body)

internal class PlayerSiteSession {
    private val cookies = CookieManager()

    suspend fun get(url: String, referer: String? = null) = requestSite(url, referer, cookies = cookies)

    suspend fun postForm(url: String, referer: String, body: String, headers: Map<String, String>) =
        requestSite(url, referer, form = body, extraHeaders = headers, cookies = cookies)
}

private suspend fun requestSite(
    url: String, referer: String?, payload: JsonObject? = null, form: String? = null,
    extraHeaders: Map<String, String> = emptyMap(), cookies: CookieManager? = null
): SiteResponse =
    runInterruptible(Dispatchers.IO) {
        var address = webAddress(url, url) ?: error("Invalid site address")
        repeat(5) {
            val uri = URI(address)
            // SSRF-Schutz über den aktiven Resolver (DoH oder System-DNS): niemals lokale/private Netze ansprechen.
            require(KairosNetworkConfig.dns.lookup(uri.host).none {
                it.isLoopbackAddress || it.isAnyLocalAddress ||
                    it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress ||
                    it.hostAddress.startsWith("fc", true) || it.hostAddress.startsWith("fd", true)
            })
            val reqBuilder = Request.Builder()
                .url(address)
                .header("User-Agent", PLAYER_AGENT)
                .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
            if (referer != null) reqBuilder.header("Referer", referer)
            cookies?.get(uri, emptyMap())?.forEach { (key, values) ->
                values.forEach { reqBuilder.addHeader(key, it) }
            }
            if (payload != null || form != null) {
                val mediaType = (if (form == null) "application/json; charset=utf-8" else "application/x-www-form-urlencoded; charset=UTF-8")
                    .toMediaType()
                reqBuilder.header("Origin", "${uri.scheme}://${uri.host}")
                extraHeaders.forEach { (name, value) -> reqBuilder.header(name, value) }
                reqBuilder.post((form ?: payload.toString()).toRequestBody(mediaType))
            }
            KairosNetworkConfig.siteClient.newCall(reqBuilder.build()).execute().use { response ->
                val status = response.code
                cookies?.put(uri, response.headers.toMultimap())
                if (status in setOf(301, 302, 303, 307, 308)) {
                    check(payload == null && form == null) { "Unexpected redirect for player API" }
                    address = webAddress(address, response.header("Location").orEmpty())
                        ?: error("Invalid redirect")
                } else {
                    check(status in 200..299) { "HTTP $status" }
                    val type = response.header("Content-Type").orEmpty().substringBefore(';').lowercase()
                    if (type.startsWith("video/") || "mpegurl" in type || "dash+xml" in type) {
                        return@runInterruptible SiteResponse(address, "", type)
                    }
                    val bytes = response.body?.byteStream()?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= 4_000_000) { "Page exceeds limit" }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: ByteArray(0)
                    return@runInterruptible SiteResponse(address, bytes.toString(Charsets.UTF_8), type)
                }
            }
        }
        error("Too many redirects")
    }

private val allowedHttpsPorts = setOf(-1, 443, 2053, 2083, 2087, 2096, 4443, 8443)

internal fun webAddress(base: String, raw: String): String? {
    val value = raw.trim().replace("&amp;", "&").replace("\\/", "/").replace(" ", "%20")
    if (value.isBlank()) return null
    val uri = runCatching { URI(base).resolve(value) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port !in allowedHttpsPorts ||
        '.' !in host || host.endsWith(".") || host.endsWith(".local") || host.endsWith(".localhost") ||
        host.all { it.isDigit() || it == '.' }) return null
    return uri.toASCIIString()
}

internal data class Embed(val url: String, val label: String, val referer: String)

internal class WebPlayer(
    private val fetch: SiteFetch = ::fetchSite,
    private val post: suspend (String, String, JsonObject) -> SiteResponse = ::postSite
) {
    suspend fun sources(embeds: List<Embed>): List<ResolvedStream> = supervisorScope {
        val candidates = embeds.distinctBy(Embed::url).take(10)
        candidates.chunked(5).flatMap { batch ->
            batch.map { embed -> async {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(8_500L) { resolve(embed, 0) }.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            } }.awaitAll().flatten()
        }.distinctBy(ResolvedStream::url)
    }

    private suspend fun resolve(embed: Embed, depth: Int): List<ResolvedStream> {
        val url = webAddress(embed.referer, embed.url) ?: return emptyList()
        if (isPlaceholder(url)) return emptyList()
        if (format(url) != null) return listOf(link(url, embed.label, embed.referer))
        val streamix = streamixStream(url, embed.label)
        if (streamix != null) return listOf(streamix)
        val response = fetch(url, embed.referer)
        if (isPlaceholder(response.url)) return emptyList()
        if (response.type.startsWith("video/") || "mpegurl" in response.type || "dash+xml" in response.type) {
            val mime = when {
                "mpegurl" in response.type -> "application/x-mpegURL"
                "dash+xml" in response.type -> "application/dash+xml"
                else -> response.type
            }
            return listOf(link(response.url, embed.label, embed.referer, mime))
        }
        if (response.body.trimStart().startsWith("#EXTM3U")) {
            return listOf(link(response.url, embed.label, embed.referer, "application/x-mpegURL"))
        }

        val markup = response.document()
        if (depth < 2 && isCatalogEmbed(response.url)) {
            return catalogEmbeds(response, post = post).take(6).flatMap {
                try { resolve(it, depth + 1) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            }
        }
        val redirected = streamixStream(response.url, embed.label)
        if (redirected != null) return listOf(redirected)
        val firestream = firestreamStream(response.url, embed.label, markup)
        if (firestream != null) return listOf(firestream)
        val media = markup.select("video[src], video source[src], video[data-src], video source[data-src]")
            .map { it.attr("src").ifBlank { it.attr("data-src") } }
        val script = markup.select("script:not([src])").joinToString("\n") { it.data() }
        val discovered = media + sourceFields(script) + encodedSources(script) +
            voeSources(response.url, markup) + streamtapeUrl(script).orEmpty()
        val links = discovered.mapNotNull { item ->
            webAddress(response.url, item)?.takeUnless { it == response.url }
        }.filter { !isPlaceholder(it) && (format(it) != null || "/get_video?" in it) }
            .distinct().map { item -> link(item, embed.label, response.url) }
        if (links.isNotEmpty()) return links
        if (depth >= 2) return emptyList()

        val nested = markup.select("iframe[allowfullscreen][src], iframe[data-src], #player-embed iframe[src]")
            .map { it.attr("data-src").ifBlank { it.attr("src") } } +
            listOfNotNull(playerRedirect.find(script)?.groupValues?.get(1))
        val frames = nested.mapNotNull { webAddress(response.url, it) }
            .filter { it != response.url && !isTrailer(it) && "/ad" !in URI(it).path }
            .distinct().take(2)
        return frames.flatMap { resolve(Embed(it, embed.label, response.url), depth + 1) }
    }

    // Public player APIs from the Streamix and FireStream ResolveURL adapters (GPLv3).
    private suspend fun streamixStream(url: String, label: String): ResolvedStream? {
        val uri = URI(url)
        val host = uri.host.lowercase()
        if (host !in streamixHosts) return null
        val id = playerId.matchEntire(uri.path)?.groupValues?.get(1) ?: return null
        val origin = "https://$host"
        val body = JsonObject().apply {
            addProperty("filecode", id)
            addProperty("device", "web")
        }
        return try {
            apiSource("$origin/api/stream", origin, body, "streaming_url", label)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun firestreamStream(url: String, label: String, doc: Document): ResolvedStream? {
        val uri = URI(url)
        val host = uri.host.lowercase()
        if (host !in firestreamHosts) return null
        val id = playerId.matchEntire(uri.path)?.groupValues?.get(1) ?: return null
        val blob = doc.getElementById("token-blob")?.data()?.ifBlank { doc.getElementById("token-blob")?.text().orEmpty() }
            ?.takeIf { it.isNotBlank() } ?: return null
        val origin = "https://$host"
        val body = JsonObject().apply { addProperty("blob", blob) }
        return apiSource("$origin/api/videos/$id/resolve", origin, body, "signedVideoUrl", label)
    }

    private suspend fun apiSource(
        address: String, origin: String, payload: JsonObject, field: String, label: String
    ): ResolvedStream? {
        val ref = "$origin/"
        val response = JsonParser.parseString(post(address, ref, payload).body).asJsonObject
        val url = webAddress(ref, response.string(field)) ?: return null
        val source = link(url, label, ref)
        return source.copy(headers = source.headers + ("Origin" to origin))
    }

    private suspend fun voeSources(base: String, markup: Document): List<String> {
        val blob = markup.select("script[type=application/json]").firstNotNullOfOrNull { node ->
            voePayload.matchEntire(node.data().trim())?.let { node to it.groupValues[1] }
        } ?: return emptyList()
        val src = blob.first.nextElementSibling()?.takeIf { it.tagName() == "script" }?.attr("src").orEmpty()
        val js = webAddress(base, src)?.takeIf { URI(it).host == URI(base).host } ?: return emptyList()
        val noise = voeNoise.find(fetch(js, base).body)?.value ?: return emptyList()
        return decodeVoe(blob.second, voeNoiseEntry.findAll(noise).map { it.groupValues[1] }.toList())
    }

    private fun sourceFields(script: String): List<String> = playerSource.findAll(script)
        .map { it.groupValues[1] }.toList()

    private fun encodedSources(script: String): List<String> = base64Source.findAll(script).take(12)
        .mapNotNull { token ->
            val raw = token.groupValues[1]
            runCatching { String(Base64.decode(raw), Charsets.UTF_8) }.getOrNull()
        }.flatMap { if (it.startsWith("https://")) listOf(it) else sourceFields(it) }.toList()

    private fun streamtapeUrl(script: String): String? {
        val match = tapeAssignment.findAll(script).lastOrNull() ?: return null
        val chunks = tapePart.findAll(match.groupValues[1]).toList()
        if (chunks.isEmpty()) return null
        val url = chunks.joinToString("") { part ->
            val value = part.groupValues[1]
            val removed = substring.findAll(part.value).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
            value.drop(removed.coerceIn(0, value.length))
        }
        if (!url.startsWith("//") || "/get_video?" !in url) return null
        return "https:$url&stream=1"
    }

    private fun link(url: String, label: String, referer: String, mime: String? = format(url)) =
        ResolvedStream(url, label, mime, mapOf("Referer" to referer, "User-Agent" to PLAYER_AGENT))

    private fun isPlaceholder(address: String): Boolean {
        val host = URI(address).host.lowercase()
        return placeholderHosts.any { host == it || host.endsWith(".$it") }
    }

    private fun format(address: String): String? {
        val uri = URI(address)
        val path = uri.path.lowercase()
        val full = address.lowercase()
        return when {
            path.endsWith(".m3u8") || ".m3u8" in full -> "application/x-mpegURL"
            path.endsWith(".mpd") || ".mpd" in full -> "application/dash+xml"
            path.endsWith(".mp4") -> "video/mp4"
            path.endsWith(".webm") -> "video/webm"
            else -> null
        }
    }

    private companion object {
        val voePayload = Regex("""\[["']([^"'<>]{20,64000})["']\]""")
        val voeNoise = Regex("""\[(?:'[^\p{L}\p{N}']{2}'[,\]]){1,9}""")
        val voeNoiseEntry = Regex("""'([^']{2})'""")
        val playerId = Regex("""/(?:e/|v/)?([A-Za-z0-9_-]+)""")
        val streamixHosts = setOf("vidara.to", "vidara.so", "vidaraa.cc", "vidwara.site", "vidvara.site",
            "kinoger.pw", "ano.cx", "streamix.so", "stmix.io", "vjobaio.com")
        val firestreamHosts = setOf("firestream.to", "firestream.site", "frstream.life")
        val placeholderHosts = setOf("test-videos.co.uk", "example.com", "example.org", "example.net")
        val playerSource = Regex("""(?:["']?(?:file|src|hls|mp4|source)["']?\s*[:=]\s*)["']([^"'<>\r\n]+)["']""", RegexOption.IGNORE_CASE)
        val base64Source = Regex("""(?:atob\(\s*|(?:["']?(?:hls|mp4|file)["']?\s*:\s*))["']([A-Za-z0-9+/=]{20,8192})["']""")
        val playerRedirect = Regex("""(?:window\.)?location(?:\.href)?\s*=\s*["']([^"']+)["']""")
        val tapeAssignment = Regex("""getElementById\(['"][^'"]+['"]\)\.(?:innerHTML|innerText)\s*=\s*([^;\r\n]+)""")
        val tapePart = Regex("""["']([^"']+)["'][^+]*""")
        val substring = Regex("""substring\((\d+)""")
    }
}

internal fun isTrailer(url: String): Boolean {
    val host = runCatching { URI(url).host.lowercase() }.getOrNull().orEmpty()
    return host == "youtu.be" || listOf("youtube.com", "youtube-nocookie.com", "vimeo.com").any {
        host == it || host.endsWith(".$it")
    }
}

// Adapted from the GPLv3 VOE ResolveURL decoder. Only player data already present in the page is read.
internal fun decodeVoe(blob: String, noise: List<String>): List<String> = runCatching {
    val rotated = buildString(blob.length) {
        blob.forEach { ch ->
            append(when (ch) {
                in 'A'..'Z' -> 'A' + ((ch - 'A' + 13) % 26)
                in 'a'..'z' -> 'a' + ((ch - 'a' + 13) % 26)
                else -> ch
            })
        }
    }
    val cleaned = noise.fold(rotated) { text, separator -> text.replace(separator, "") }
    val first = Base64.decode(cleaned)
        .map { (it.toInt() - 3).toChar() }.joinToString("").reversed()
    val data = JsonParser.parseString(String(Base64.decode(first), Charsets.UTF_8)).asJsonObject
    listOf("file", "source", "direct_access_url").map(data::string).filter(String::isNotBlank).distinct()
}.getOrDefault(emptyList())
