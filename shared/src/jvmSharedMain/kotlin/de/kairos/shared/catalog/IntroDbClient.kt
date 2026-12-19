package de.kairos.shared.catalog

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PlaybackSegmentKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Client für TheIntroDB v4 zum Erkennen von Rückblicken, Intros, Abspännen und Vorschauen
 * im Videoplayer – inklusive thread-sicherem In-Memory-TTL-Cache zur Einhaltung der Rate-Limits.
 */
class IntroDbClient internal constructor(
    private val cacheTtlMs: Long,
    private val nowMs: () -> Long,
    private val networkFetcher: (suspend (Int, Int, Int) -> List<PlaybackSegment>?)?,
) {
    constructor(
        cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
        nowMs: () -> Long = System::currentTimeMillis,
    ) : this(cacheTtlMs = cacheTtlMs, nowMs = nowMs, networkFetcher = null)

    private data class CacheEntry(
        val segments: List<PlaybackSegment>,
        val cachedAtMs: Long,
    )

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun fetchSegments(showTmdbId: Int, season: Int, episode: Int): List<PlaybackSegment> {
        if (showTmdbId <= 0 || season < 0 || episode <= 0) return emptyList()
        val key = cacheKey(showTmdbId, season, episode)
        val now = nowMs()
        cache[key]?.let { entry ->
            if (now - entry.cachedAtMs < cacheTtlMs) {
                return entry.segments
            }
            cache.remove(key, entry)
        }

        val fetched = if (networkFetcher != null) {
            networkFetcher.invoke(showTmdbId, season, episode)
        } else {
            fetchFromNetwork(showTmdbId, season, episode)
        }
        if (fetched != null) {
            cache[key] = CacheEntry(segments = fetched, cachedAtMs = nowMs())
            return fetched
        }
        return emptyList()
    }

    /**
     * Leert den In-Memory-Segment-Cache vollständig.
     */
    fun clearCache() {
        cache.clear()
    }

    private suspend fun fetchFromNetwork(
        showTmdbId: Int,
        season: Int,
        episode: Int,
    ): List<PlaybackSegment>? = withContext(Dispatchers.IO) {
        val url = "https://api.theintrodb.org/v4/media?tmdb_id=$showTmdbId&season=$season&episode=$episode&details=true"
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 3_000
        connection.readTimeout = 4_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "Kairos")
        try {
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return@withContext emptyList()
            if (code !in 200..299) return@withContext null
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            parseSegments(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Parst eine TheIntroDB-v4-JSON-Antwort in sortierte [PlaybackSegment]-Einträge
     * für `recap`, `intro`, `credits` und `preview`.
     */
    fun parseSegments(rawJson: String): List<PlaybackSegment> {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return emptyList()
        val specs = listOf(
            SegmentSpec("recap", "Rückblick überspringen", PlaybackSegmentKind.RECAP, allowNullStart = true, allowNullEnd = false),
            SegmentSpec("intro", "Intro überspringen", PlaybackSegmentKind.INTRO, allowNullStart = true, allowNullEnd = false),
            SegmentSpec("credits", "Abspann überspringen", PlaybackSegmentKind.CREDITS, allowNullStart = false, allowNullEnd = true),
            SegmentSpec("preview", "Vorschau überspringen", PlaybackSegmentKind.PREVIEW, allowNullStart = false, allowNullEnd = true),
        )
        return specs.mapNotNull { spec ->
            val array = root.get(spec.jsonKey)?.takeIf { it.isJsonArray }?.asJsonArray ?: return@mapNotNull null
            val best = array
                .mapNotNull { if (it.isJsonObject) it.asJsonObject else null }
                .mapNotNull { seg -> parseSingleSegment(seg, spec) }
                .maxByOrNull { it.second }
                ?: return@mapNotNull null
            best.first
        }.sortedBy { it.startMs }
    }

    private data class SegmentSpec(
        val jsonKey: String,
        val label: String,
        val kind: PlaybackSegmentKind,
        val allowNullStart: Boolean,
        val allowNullEnd: Boolean,
    )

    private fun parseSingleSegment(
        obj: JsonObject,
        spec: SegmentSpec,
    ): Pair<PlaybackSegment, Double>? {
        val rawStart = obj.nullableLongVal("start_ms")
        val rawEnd = obj.nullableLongVal("end_ms")

        val startMs = when {
            rawStart != null -> rawStart.coerceAtLeast(0L)
            spec.allowNullStart -> 0L
            else -> return null
        }

        val endMs: Long? = when {
            rawEnd != null -> {
                if (rawEnd <= startMs) return null
                rawEnd
            }
            spec.allowNullEnd -> {
                if (startMs <= 0L) return null
                null
            }
            else -> return null
        }

        val confidence = obj.doubleVal("confidence") ?: 0.5
        val segment = PlaybackSegment(
            label = spec.label,
            startMs = startMs,
            endMs = endMs,
            kind = spec.kind,
        )
        return segment to confidence
    }

    private fun JsonObject.nullableLongVal(key: String): Long? {
        val element = get(key) ?: return null
        if (element.isJsonNull) return null
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isNumber) {
            element.asLong
        } else {
            null
        }
    }

    private fun JsonObject.doubleVal(key: String): Double? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble

    companion object {
        const val DEFAULT_CACHE_TTL_MS: Long = 30L * 60_000L

        internal fun cacheKey(showTmdbId: Int, season: Int, episode: Int): String =
            "$showTmdbId:$season:$episode"
    }
}
