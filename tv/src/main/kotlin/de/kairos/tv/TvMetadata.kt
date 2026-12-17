package de.kairos.tv

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

internal class TvMetadata(context: Context) {
    private val token = UpdateToken(context, "tmdb-token")
    private val cache = ConcurrentHashMap<String, TvEntry>()

    fun setToken(value: String) {
        if (value.isBlank()) token.clear() else token.save(value.trim())
        cache.clear()
    }

    private suspend fun tmdb(path: String): JSONObject? = withContext(Dispatchers.IO) {
        val key = token.read() ?: return@withContext null
        request("https://api.themoviedb.org/3/$path", key)
    }

    suspend fun enrich(raw: TvEntry, parent: TvEntry? = null): TvEntry {
        val entry = raw.withProviderIdentity()
        val entryCanonical = entry.item.canonical
        cache[entry.key]?.takeIf { hit ->
            entryCanonical == null || hit.item.canonical?.matches(entryCanonical) == true
        }?.let { return it.copy(progress = entry.progress) }
        return try {
            val result = if (entry.item.mediaType == "episode") {
                val show = parent?.let { enrich(it) }
                val showId = show?.item?.canonical?.tmdb
                val season = entry.item.season
                val episode = entry.item.episode
                if (showId != null && season != null && episode != null) {
                    val details = tmdb("tv/$showId/season/$season/episode/$episode?language=de-DE")
                    val name = details?.optString("name").orEmpty()
                    // Kodi and TMDB numbering can diverge. Confirm the title before sharing history.
                    if (entry.item.canonical == null && details != null && episodeTitlesMatch(entry.item.title, name)) {
                        entry.copy(item = entry.item.copy(canonical = TraktMediaId(
                            TraktMediaKind.EPISODE, tmdb = details.optInt("id").takeIf { it > 0 },
                            season = season, episode = episode, showTmdb = showId, showImdb = show?.item?.canonical?.imdb
                        )))
                    } else entry
                } else entry
            } else {
                val isSeries = entry.item.mediaType == "series"
                val type = if (isSeries) "tv" else "movie"
                val kind = if (isSeries) TraktMediaKind.SHOW else TraktMediaKind.MOVIE
                val id = entry.imdb?.takeIf { it.matches(Regex("tt[0-9]{5,}")) }
                val fallback = if (id == null) entry else entry.copy(
                    item = entry.item.copy(canonical = entry.item.canonical ?: TraktMediaId(kind, imdb = id))
                )
                val hits = if (id != null) {
                    tmdb("find/$id?external_source=imdb_id&language=de-DE")?.optJSONArray("${type}_results")
                } else {
                    val query = URLEncoder.encode(entry.item.title, "UTF-8")
                    tmdb("search/$type?query=$query&language=de-DE")?.optJSONArray("results")
                }
                val match = hits.objects().singleOrNull { candidate ->
                    if (id != null) return@singleOrNull true
                    val fields = if (isSeries) listOf("name", "original_name") else listOf("title", "original_title")
                    val year = candidate.optString(if (isSeries) "first_air_date" else "release_date").take(4)
                    fields.any { tvNormalizedTitle(candidate.optString(it)) == tvNormalizedTitle(entry.item.title) } &&
                        (entry.item.year.isBlank() || entry.item.year == year)
                }
                val candidateId = match?.optInt("id")?.takeIf { it > 0 }
                val expected = entry.item.canonical?.tmdb
                if (match == null || candidateId == null || (expected != null && expected != candidateId)) fallback
                else fallback.copy(
                    item = fallback.item.copy(
                        canonical = (fallback.item.canonical ?: TraktMediaId(kind)).copy(tmdb = candidateId,
                            imdb = fallback.item.canonical?.imdb ?: id),
                        artwork = image(match.optString("poster_path"), "w500") ?: entry.item.artwork
                    ),
                    overview = match.optString("overview").takeIf { it.isNotBlank() } ?: entry.overview,
                    backdrop = image(match.optString("backdrop_path"), "w1280") ?: entry.backdrop
                )
            }
            if (result != entry && cache.size < 512) cache[entry.key] = result.copy(progress = null)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            entry
        }
    }

    suspend fun localizedTitle(id: TraktMediaId?, forEpisode: Boolean): String? {
        val tmdbId = if (forEpisode) id?.showTmdb else id?.tmdb
        if (tmdbId == null || tmdbId <= 0) return null
        val type = if (forEpisode || id?.kind == TraktMediaKind.SHOW) "tv" else "movie"
        return try {
            tmdb("$type/$tmdbId?language=de-DE")?.optString(if (type == "tv") "name" else "title")
                ?.takeIf(String::isNotBlank)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun segments(item: LibraryItem): List<PlaybackSegment> {
        val id = item.canonical ?: return emptyList()
        val show = id.showTmdb ?: return emptyList()
        val season = id.season ?: return emptyList()
        val episode = id.episode ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val query = "tmdb_id=$show&season=$season&episode=$episode&details=true"
            try {
                val result = request("https://api.theintrodb.org/v4/media?$query", null)
                listOf("recap" to "Rückblick überspringen", "intro" to "Intro überspringen").mapNotNull { (kind, label) ->
                    val segment = result.optJSONArray(kind).objects()
                        .filter { it.optLong("end_ms") > it.optLong("start_ms").coerceAtLeast(0) }
                        .maxByOrNull { it.optDouble("confidence", 0.5) } ?: return@mapNotNull null
                    PlaybackSegment(label, segment.optLong("start_ms").coerceAtLeast(0), segment.optLong("end_ms"))
                }.sortedBy { it.startMs }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

private fun request(address: String, token: String?): JSONObject {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 3_000
    connection.readTimeout = 4_000
    connection.instanceFollowRedirects = false
    connection.setRequestProperty("Accept", "application/json")
    connection.setRequestProperty("User-Agent", "Kairos")
    if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
    try {
        return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
    } finally { connection.disconnect() }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

private fun image(path: String, size: String): String? =
    path.takeIf { it.startsWith("/") && it.length > 1 }?.let { "https://image.tmdb.org/t/p/$size$it" }

internal fun tvNormalizedTitle(text: String): String =
    Normalizer.normalize(text.lowercase().replace("ß", "ss"), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

internal fun episodeTitlesMatch(providerTitle: String, catalogTitle: String): Boolean {
    val provider = tvNormalizedTitle(providerTitle)
    val catalog = tvNormalizedTitle(catalogTitle)
    if (catalog.isBlank() || catalog.matches(Regex("(folge|episode) [0-9]+"))) return false
    return provider == catalog || (catalog.length >= 8 && " $catalog " in " $provider ")
}
