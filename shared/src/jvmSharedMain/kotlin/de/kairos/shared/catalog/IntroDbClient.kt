package de.kairos.shared.catalog

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import de.kairos.tv.PlaybackSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client für TheIntroDB v4 zum Überspringen von Rückblicken und Intros im Videoplayer.
 */
class IntroDbClient {

    suspend fun fetchSegments(showTmdbId: Int, season: Int, episode: Int): List<PlaybackSegment> =
        withContext(Dispatchers.IO) {
            if (showTmdbId <= 0 || season < 0 || episode <= 0) return@withContext emptyList()
            val url = "https://api.theintrodb.org/v4/media?tmdb_id=$showTmdbId&season=$season&episode=$episode&details=true"
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 3_000
            connection.readTimeout = 4_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Kairos")
            try {
                if (connection.responseCode !in 200..299) return@withContext emptyList()
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                parseSegments(text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            } finally {
                connection.disconnect()
            }
        }

    internal fun parseSegments(rawJson: String): List<PlaybackSegment> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        return listOf("recap" to "Rückblick überspringen", "intro" to "Intro überspringen")
            .mapNotNull { (kind, label) ->
                val array = root.get(kind)?.takeIf { it.isJsonArray }?.asJsonArray ?: return@mapNotNull null
                val best = array
                    .mapNotNull { if (it.isJsonObject) it.asJsonObject else null }
                    .filter { seg -> seg.longVal("end_ms") > seg.longVal("start_ms").coerceAtLeast(0L) }
                    .maxByOrNull { seg -> seg.doubleVal("confidence") ?: 0.5 }
                    ?: return@mapNotNull null
                PlaybackSegment(
                    label = label,
                    startMs = best.longVal("start_ms").coerceAtLeast(0L),
                    endMs = best.longVal("end_ms")
                )
            }
            .sortedBy { it.startMs }
    }

    private fun JsonObject.longVal(key: String): Long =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: 0L

    private fun JsonObject.doubleVal(key: String): Double? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
}
