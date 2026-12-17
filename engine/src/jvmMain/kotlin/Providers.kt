package de.kairos.tv

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.HttpURLConnection
import java.net.URL

fun localStreamService(): StreamService = StreamService(listOf(NetzkinoProvider(), InternetArchiveProvider()))

private suspend fun getJson(url: String): JsonObject = runInterruptible(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 8_000
    connection.readTimeout = 12_000
    connection.setRequestProperty("User-Agent", "Kairos")
    try {
        connection.inputStream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    } finally {
        connection.disconnect()
    }
}

private fun JsonObject.string(key: String) =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
private fun JsonObject.obj(key: String) = get(key) as? JsonObject
private fun JsonObject.array(key: String) = get(key) as? JsonArray
private fun JsonObject.firstText(key: String) =
    array(key)?.firstOrNull()?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

internal class NetzkinoProvider(private val fetch: suspend (String) -> JsonObject = ::getJson) : StreamProvider {
    override val id = "netzkino"
    override val name = "Netzkino"
    override val categories = Category.entries.toSet()

    override suspend fun catalog(category: Category) = movies(Netzkino.categoryUrl(category))
    override suspend fun search(query: String) = movies(Netzkino.searchUrl(query))
    override suspend fun resolve(id: MediaId) = Netzkino.streamUrl(id)

    private suspend fun movies(url: String): List<Movie> {
        val posts = fetch(url).array("posts") ?: error("Missing posts")
        return posts.mapNotNull { item ->
            val movie = item as? JsonObject ?: return@mapNotNull null
            val fields = movie.obj("custom_fields") ?: return@mapNotNull null
            val drm = fields.get("drm")?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive
            Netzkino.movie(movie.string("title"), fields.firstText("Jahr"), fields.firstText("Streaming"),
                drm?.asString?.equals("false", ignoreCase = true) != true)
        }
    }
}

internal class InternetArchiveProvider(private val fetch: suspend (String) -> JsonObject = ::getJson) : StreamProvider {
    override val id = "internet-archive"
    override val name = "Internet Archive"

    override suspend fun search(query: String): List<Movie> {
        val terms = Regex("[\\p{L}\\p{N}]+").findAll(query.take(150)).map { it.value }.toList()
        if (terms.isEmpty()) return emptyList()
        val filter = "mediatype:movies AND collection:prelinger AND licenseurl:*publicdomain* AND " +
            "title:(${terms.joinToString(" AND ") { "\"$it\"" }})"
        val response = fetch("https://archive.org/advancedsearch.php?q=${encode(filter)}" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&fl%5B%5D=licenseurl&rows=25&output=json")
            .obj("response")?.array("docs") ?: error("Missing archive search results")
        return response.mapNotNull {
            val item = it as? JsonObject ?: return@mapNotNull null
            val identifier = item.string("identifier")
            val title = item.string("title")
            if (!identifierPattern.matches(identifier) || title.isBlank() || !publicDomain(item)) return@mapNotNull null
            val year = item.get("year")?.takeIf { year -> year.isJsonPrimitive }?.asString.orEmpty()
            Movie(MediaId(id, identifier), title, year)
        }
    }

    override suspend fun resolve(id: MediaId): String? {
        if (id.provider != this.id || !identifierPattern.matches(id.value)) return null
        val root = fetch("https://archive.org/metadata/${id.value}")
        if (root.get("is_dark")?.toString() == "true" || root.obj("metadata")?.let(::publicDomain) != true) return null
        val video = root.array("files")?.mapNotNull { it as? JsonObject }?.firstOrNull { file ->
            val name = file.string("name")
            val visibility = file.get("private")?.toString()
            name.endsWith(".mp4", ignoreCase = true) && '/' !in name && '\\' !in name &&
                visibility in listOf(null, "false", "\"false\"")
        } ?: return null
        return "https://archive.org/download/${id.value}/${encode(video.string("name"))}"
    }

    private fun publicDomain(item: JsonObject): Boolean {
        val licenses = item.array("licenseurl")?.mapNotNull {
            it.takeIf { value -> value.isJsonPrimitive }?.asString
        } ?: listOf(item.string("licenseurl"))
        return licenses.isNotEmpty() && licenses.all { license ->
            license.replaceFirst("http://", "https://").trimEnd('/') in publicDomainLicenses
        }
    }

    private companion object {
        val identifierPattern = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}")
        val publicDomainLicenses = setOf(
            "https://creativecommons.org/licenses/publicdomain",
            "https://creativecommons.org/publicdomain/zero/1.0",
            "https://creativecommons.org/publicdomain/mark/1.0"
        )
    }
}
