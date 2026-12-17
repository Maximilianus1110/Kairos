package de.kairos.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal class SyncLibraryStorage(context: Context) {
    private val preferences = context.getSharedPreferences("kairos-library", Context.MODE_PRIVATE)

    fun read(): SyncSnapshot = try {
        val raw = preferences.getString("state", null)
        if (raw == null) SyncSnapshot() else decode(JSONObject(raw))
    } catch (_: Exception) {
        SyncSnapshot()
    }

    fun write(snapshot: SyncSnapshot) {
        val state = JSONObject()
            .put("watchlist", snapshot.library.watchlist.toJson(LibraryItem::json))
            .put("progress", snapshot.library.progress.toJson(LibraryProgress::json))
            .put("pending", snapshot.pending.toJson(SyncMutation::json))
            .put("remote", snapshot.remoteWatchlist.toJson(TraktMediaId::json))
        preferences.edit().putString("state", state.toString()).apply()
    }

    private fun decode(value: JSONObject) = SyncSnapshot(
        LocalLibrary(
            value.readList("watchlist", ::decodeItem),
            value.readList("progress", ::decodeProgress)
        ),
        value.readList("pending", ::decodeMutation),
        value.readList("remote", ::decodeTraktId)
    )
}

internal data class SyncSnapshot(
    val library: LocalLibrary = LocalLibrary(),
    val pending: List<SyncMutation> = emptyList(),
    val remoteWatchlist: List<TraktMediaId> = emptyList()
)

internal data class SyncMutation(
    val id: String,
    val item: LibraryItem,
    val listed: Boolean? = null,
    val progress: LibraryProgress? = null,
    val event: SyncPlaybackEvent = SyncPlaybackEvent.LOCAL
) {
    fun replaces(other: SyncMutation): Boolean =
        (listed != null) == (other.listed != null) && item.matches(other.item)
}

private fun LibraryItem.json(): JSONObject = JSONObject()
    .put("provider", provider).put("id", id).put("title", title).put("year", year)
    .put("canonical", canonical?.json()).put("mediaType", mediaType).put("artwork", artwork)
    .put("seriesId", seriesId).put("seriesTitle", seriesTitle).put("season", season).put("episode", episode)

private fun decodeItem(value: JSONObject) = LibraryItem(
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

private fun TraktMediaId.json(): JSONObject = JSONObject()
    .put("kind", kind.name).put("tmdb", tmdb).put("imdb", imdb).put("season", season).put("episode", episode)
    .put("showTmdb", showTmdb).put("showImdb", showImdb).put("trakt", trakt)

private fun decodeTraktId(value: JSONObject) = TraktMediaId(
    kind = TraktMediaKind.valueOf(value.getString("kind")),
    tmdb = value.optionalInt("tmdb"), imdb = value.optionalText("imdb"),
    season = value.optionalInt("season"), episode = value.optionalInt("episode"),
    showTmdb = value.optionalInt("showTmdb"), showImdb = value.optionalText("showImdb"),
    trakt = value.optionalInt("trakt")
)

private fun LibraryProgress.json(): JSONObject = JSONObject()
    .put("item", item.json()).put("position", positionMs).put("duration", durationMs)
    .put("updated", updatedAtMs).put("seen", seen).put("percent", progressPercent)

private fun decodeProgress(value: JSONObject) = LibraryProgress(
    item = decodeItem(value.getJSONObject("item")),
    positionMs = value.getLong("position"), durationMs = value.getLong("duration"),
    updatedAtMs = value.getLong("updated"), seen = value.getBoolean("seen"),
    progressPercent = value.getDouble("percent")
)

private fun SyncMutation.json(): JSONObject = JSONObject()
    .put("id", id).put("item", item.json()).put("listed", listed)
    .put("progress", progress?.json()).put("event", event.name)

private fun decodeMutation(value: JSONObject) = SyncMutation(
    id = value.getString("id"), item = decodeItem(value.getJSONObject("item")),
    listed = value.takeUnless { it.isNull("listed") }?.getBoolean("listed"),
    progress = value.optJSONObject("progress")?.let(::decodeProgress),
    event = SyncPlaybackEvent.valueOf(value.getString("event"))
)

private fun JSONObject.optionalInt(key: String) = if (isNull(key)) null else getInt(key)
private fun JSONObject.optionalText(key: String) = if (isNull(key)) null else getString(key)
private fun <T> List<T>.toJson(convert: (T) -> JSONObject) =
    JSONArray().also { result -> forEach { result.put(convert(it)) } }
private fun <T> JSONObject.readList(name: String, decode: (JSONObject) -> T): List<T> {
    val array = optJSONArray(name) ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.let { runCatching { decode(it) }.getOrNull() }
    }
}
