@file:OptIn(ExperimentalEncodingApi::class)

package de.kairos.tv

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private val embedHosts = setOf("devideosrc.co", "devideosrc.com", "meinecloud.click", "meinecloud.com")
private val embedPath = Regex("""/(movie|serial)/(tt[0-9]{5,14})/?""")
private val tokenPattern = Regex("""\btoken\s*:\s*["']([^"'\r\n]{16,8192})["']""")

internal fun isCatalogEmbed(url: String): Boolean {
    val uri = URI(url)
    return uri.host.lowercase().removePrefix("www.") in embedHosts && embedPath.matches(uri.path)
}

// The player page supplies the short-lived token consumed by its embed-links API.
internal suspend fun catalogEmbedData(
    page: SiteResponse,
    post: suspend (String, String, JsonObject) -> SiteResponse = ::postSite
): JsonObject? {
    if (!isCatalogEmbed(page.url)) return null
    val uri = URI(page.url)
    val match = embedPath.matchEntire(uri.path) ?: return null
    val token = tokenPattern.find(page.body)?.groupValues?.get(1) ?: return null
    val payload = JsonObject().apply {
        addProperty("type", if (match.groupValues[1] == "serial") "tv" else "movie")
        addProperty("id", match.groupValues[2])
        addProperty("token", token)
    }
    val response = post("https://${uri.host}/api/embed-links", page.url, payload)
    return JsonParser.parseString(response.body).asJsonObject.takeIf { it.firstText("ok") == "true" }
}

internal suspend fun catalogEmbeds(
    page: SiteResponse,
    post: suspend (String, String, JsonObject) -> SiteResponse
): List<Embed> = catalogEmbedData(page, post)?.let { extractEmbeds(it, page.url) }.orEmpty()

internal fun extractEmbeds(data: JsonObject, referer: String): List<Embed> =
    data.objects("sources").mapNotNull { item ->
        val raw = item.string("url").trim()
        val decoded = if (raw.startsWith("https://") || raw.startsWith("//")) raw else
            runCatching { String(Base64.decode(raw), Charsets.UTF_8) }.getOrNull()
        val url = decoded?.let { webAddress(referer, it) } ?: return@mapNotNull null
        if (isTrailer(url) || isCatalogEmbed(url)) return@mapNotNull null
        Embed(url, item.string("name").ifBlank { URI(url).host }, referer)
    }
