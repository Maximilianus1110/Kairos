package de.kairos.tv

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.net.HttpURLConnection
import java.net.URL

fun localProviders(): List<StreamProvider> =
    listOf(NetzkinoProvider(), InternetArchiveProvider()) + xStreamSites()

fun localStreamService(): StreamService = StreamService(localProviders())

internal suspend fun getJson(url: String): JsonObject = fetchJson(url)

internal suspend fun fetchJson(url: String, payload: JsonObject? = null): JsonObject = runInterruptible(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 8_000
    connection.readTimeout = 12_000
    connection.setRequestProperty("User-Agent", "Kairos")
    try {
        if (payload != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.bufferedWriter().use { it.write(payload.toString()) }
        }
        connection.inputStream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    } finally {
        connection.disconnect()
    }
}

internal fun JsonObject.string(key: String) =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
internal fun JsonObject.obj(key: String) = get(key) as? JsonObject
internal fun JsonObject.array(key: String) = get(key) as? JsonArray
internal fun JsonObject.firstText(key: String) =
    (array(key)?.firstOrNull() ?: get(key)).primitiveText()

internal fun JsonElement?.primitiveText() = this?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

internal fun JsonObject.objects(key: String): List<JsonObject> = array(key)?.mapNotNull { it as? JsonObject }.orEmpty()

internal class InternetArchiveProvider(private val fetch: suspend (String) -> JsonObject = ::getJson) : StreamProvider {
    override val id = "internet-archive"
    override val name = "Internet Archive"

    override suspend fun search(query: String): List<Movie> {
        val terms = Regex("[\\p{L}\\p{N}]+").findAll(query.take(150)).map { it.value }.toList()
        if (terms.isEmpty()) return emptyList()
        val filter = "mediatype:movies AND collection:prelinger AND licenseurl:*publicdomain* AND " +
            "title:(${terms.joinToString(" AND ") { "\"$it\"" }})"
        val response = fetch("https://archive.org/advancedsearch.php?q=${encode(filter)}" +
            "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&fl%5B%5D=description&fl%5B%5D=licenseurl&rows=25&output=json")
            .obj("response")?.array("docs") ?: error("Missing archive search results")
        return response.mapNotNull {
            val item = it as? JsonObject ?: return@mapNotNull null
            val identifier = item.string("identifier")
            val title = item.string("title")
            if (!identifierPattern.matches(identifier) || title.isBlank() || !publicDomain(item)) return@mapNotNull null
            val year = item.get("year")?.takeIf { year -> year.isJsonPrimitive }?.asString.orEmpty()
            Movie(
                MediaId(id, identifier), title, year,
                artwork = "https://archive.org/services/img/$identifier",
                overview = item.firstText("description").replace(Regex("<[^>]+>"), " ").trim().takeIf(String::isNotEmpty)
            )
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
