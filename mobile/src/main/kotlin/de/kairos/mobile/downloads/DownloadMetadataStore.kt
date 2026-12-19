package de.kairos.mobile.downloads

import android.content.Context
import de.kairos.shared.model.MediaKind
import de.kairos.tv.LibraryItem
import de.kairos.tv.TraktMediaId
import de.kairos.tv.TraktMediaKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * Thread-sicherer lokaler Metadaten-Speicher für Offline-Downloads in `SharedPreferences("kairos-downloads")`.
 * Speichert Titel-Metadaten, zugehöriges [LibraryItem] und pro Download erforderliche HTTP-Header.
 */
class DownloadMetadataStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val entries = LinkedHashMap<String, DownloadMetadata>()

    init {
        synchronized(lock) {
            readAllFromPrefs().forEach { metadata ->
                entries[metadata.downloadId] = metadata
            }
        }
    }

    fun put(metadata: DownloadMetadata) {
        synchronized(lock) {
            entries[metadata.downloadId] = metadata
            persistLocked()
        }
    }

    fun get(downloadId: String): DownloadMetadata? = synchronized(lock) {
        entries[downloadId]
    }

    fun getAll(): List<DownloadMetadata> = synchronized(lock) {
        entries.values.sortedByDescending { it.addedAtMs }
    }

    fun remove(downloadId: String): Boolean = synchronized(lock) {
        val removed = entries.remove(downloadId) != null
        if (removed) {
            persistLocked()
        }
        removed
    }

    fun clear() {
        synchronized(lock) {
            if (entries.isEmpty() && !preferences.contains(KEY_ENTRIES)) return
            entries.clear()
            preferences.edit().remove(KEY_ENTRIES).apply()
        }
    }

    private fun readAllFromPrefs(): List<DownloadMetadata> {
        val raw = preferences.getString(KEY_ENTRIES, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                array.optJSONObject(index)?.let { item ->
                    runCatching { decodeMetadata(item) }.getOrNull()
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistLocked() {
        val array = JSONArray()
        entries.values.forEach { array.put(encodeMetadata(it)) }
        preferences.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "kairos-downloads"
        private const val KEY_ENTRIES = "entries"
    }
}

private fun encodeMetadata(value: DownloadMetadata): JSONObject = JSONObject()
    .put("downloadId", value.downloadId)
    .put("mediaKind", value.mediaKind.name)
    .put("tmdbId", value.tmdbId)
    .put("showTmdbId", value.showTmdbId)
    .put("seasonNumber", value.seasonNumber)
    .put("episodeNumber", value.episodeNumber)
    .put("title", value.title)
    .put("subtitle", value.subtitle)
    .put("year", value.year)
    .put("artworkUrl", value.artworkUrl)
    .put("sourceUrl", value.sourceUrl)
    .put("sourceLabel", value.sourceLabel)
    .put("mimeType", value.mimeType)
    .put("headers", encodeHeaders(value.headers))
    .put("libraryItem", encodeLibraryItem(value.libraryItem))
    .put("addedAtMs", value.addedAtMs)

private fun decodeMetadata(value: JSONObject): DownloadMetadata = DownloadMetadata(
    downloadId = value.getString("downloadId"),
    mediaKind = runCatching { MediaKind.valueOf(value.getString("mediaKind")) }.getOrDefault(MediaKind.MOVIE),
    tmdbId = value.getInt("tmdbId"),
    showTmdbId = value.optionalInt("showTmdbId"),
    seasonNumber = value.optionalInt("seasonNumber"),
    episodeNumber = value.optionalInt("episodeNumber"),
    title = value.getString("title"),
    subtitle = value.optionalText("subtitle"),
    year = value.optString("year", ""),
    artworkUrl = value.optionalText("artworkUrl"),
    sourceUrl = value.getString("sourceUrl"),
    sourceLabel = value.optString("sourceLabel", ""),
    mimeType = value.optionalText("mimeType"),
    headers = decodeHeaders(value.optJSONObject("headers")),
    libraryItem = decodeLibraryItem(value.getJSONObject("libraryItem")),
    addedAtMs = value.optLong("addedAtMs", 0L)
)

private fun encodeHeaders(headers: Map<String, String>): JSONObject = JSONObject().apply {
    headers.forEach { (k, v) -> put(k, v) }
}

private fun decodeHeaders(obj: JSONObject?): Map<String, String> {
    if (obj == null) return emptyMap()
    val result = LinkedHashMap<String, String>()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (!obj.isNull(key)) {
            result[key] = obj.optString(key, "")
        }
    }
    return result
}

private fun encodeLibraryItem(item: LibraryItem): JSONObject = JSONObject()
    .put("provider", item.provider)
    .put("id", item.id)
    .put("title", item.title)
    .put("year", item.year)
    .put("canonical", item.canonical?.let(::encodeTraktId))
    .put("mediaType", item.mediaType)
    .put("artwork", item.artwork)
    .put("seriesId", item.seriesId)
    .put("seriesTitle", item.seriesTitle)
    .put("season", item.season)
    .put("episode", item.episode)

private fun decodeLibraryItem(value: JSONObject): LibraryItem = LibraryItem(
    provider = value.getString("provider"),
    id = value.getString("id"),
    title = value.getString("title"),
    year = value.optString("year", ""),
    canonical = value.optJSONObject("canonical")?.let(::decodeTraktId),
    mediaType = value.optString("mediaType", "movie"),
    artwork = value.optionalText("artwork"),
    seriesId = value.optionalText("seriesId"),
    seriesTitle = value.optionalText("seriesTitle"),
    season = value.optionalInt("season"),
    episode = value.optionalInt("episode")
)

private fun encodeTraktId(id: TraktMediaId): JSONObject = JSONObject()
    .put("kind", id.kind.name)
    .put("tmdb", id.tmdb)
    .put("imdb", id.imdb)
    .put("season", id.season)
    .put("episode", id.episode)
    .put("showTmdb", id.showTmdb)
    .put("showImdb", id.showImdb)
    .put("trakt", id.trakt)

private fun decodeTraktId(value: JSONObject): TraktMediaId = TraktMediaId(
    kind = TraktMediaKind.valueOf(value.getString("kind")),
    tmdb = value.optionalInt("tmdb"),
    imdb = value.optionalText("imdb"),
    season = value.optionalInt("season"),
    episode = value.optionalInt("episode"),
    showTmdb = value.optionalInt("showTmdb"),
    showImdb = value.optionalText("showImdb"),
    trakt = value.optionalInt("trakt")
)

private fun JSONObject.optionalInt(key: String): Int? =
    if (!has(key) || isNull(key)) null else getInt(key)

private fun JSONObject.optionalText(key: String): String? =
    if (!has(key) || isNull(key)) null else getString(key)
