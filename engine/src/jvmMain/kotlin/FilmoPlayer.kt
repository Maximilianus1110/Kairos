package de.kairos.tv

import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import java.net.URI

// Filmo uses the page's CSRF value and cookies for its normal external-player request.
internal suspend fun filmoEmbeds(movieUrl: String): List<Embed> {
    val session = PlayerSiteSession()
    val page = session.get(movieUrl)
    if (URI(page.url).host.removePrefix("www.") != "filmo.to") return emptyList()
    val doc = page.document()
    val token = doc.selectFirst("meta[name=csrf-token]")?.attr("content")?.takeIf(String::isNotBlank)
        ?: return emptyList()
    val picks = doc.select(".provider-row .provider-chip[data-p]").sortedBy {
        val row = it.closest(".provider-row")
        if (row?.selectFirst(".fi-de") != null || row?.text()?.contains("Deutsch") == true) 0 else 1
    }.distinctBy { it.attr("data-p") }.take(6)

    return picks.mapNotNull { chip ->
        try {
            val form = "p=${encode(chip.attr("data-p"))}"
            val response = session.postForm("https://filmo.to/n", page.url, form,
                mapOf("X-CSRF-TOKEN" to token, "X-Requested-With" to "XMLHttpRequest", "Accept" to "application/json"))
            val signed = JsonParser.parseString(response.body).asJsonObject.string("x")
                .takeIf { it.isNotBlank() && it.length <= 8192 } ?: return@mapNotNull null
            val label = chip.selectFirst(".provider-chip__name")?.text().orEmpty().ifBlank { "Filmo" }
            val destination = session.get("https://filmo.to/n/${encode(signed)}", page.url)
            if (URI(destination.url).host.removePrefix("www.") != "filmo.to") {
                Embed(destination.url, label, page.url)
            } else {
                destination.document().select("a[href]").mapNotNull { webAddress(destination.url, it.attr("href")) }
                    .firstOrNull { !isTrailer(it) && URI(it).host.removePrefix("www.") != "filmo.to" }
                    ?.let { Embed(it, label, page.url) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
