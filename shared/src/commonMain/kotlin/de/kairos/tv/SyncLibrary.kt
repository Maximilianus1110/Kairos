package de.kairos.tv

enum class TraktMediaKind { MOVIE, SHOW, EPISODE }

data class TraktMediaId(
    val kind: TraktMediaKind,
    val tmdb: Int? = null,
    val imdb: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val showTmdb: Int? = null,
    val showImdb: String? = null,
    val trakt: Int? = null
) {
    val hasDirectId: Boolean
        get() = positive(tmdb) || validImdb(imdb) || positive(trakt)

    val hasEpisodeCoordinates: Boolean
        get() = kind == TraktMediaKind.EPISODE && season != null && season >= 0 &&
            positive(episode) && (positive(showTmdb) || validImdb(showImdb))

    val canSync: Boolean get() = hasDirectId || hasEpisodeCoordinates

    fun matches(other: TraktMediaId): Boolean {
        if (kind != other.kind) return false
        if (positive(tmdb) && positive(other.tmdb)) return tmdb == other.tmdb
        if (positive(trakt) && positive(other.trakt)) return trakt == other.trakt
        if (validImdb(imdb) && validImdb(other.imdb)) return imdb == other.imdb
        if (!hasEpisodeCoordinates || !other.hasEpisodeCoordinates) return false
        if (season != other.season || episode != other.episode) return false
        if (positive(showTmdb) && positive(other.showTmdb)) return showTmdb == other.showTmdb
        return validImdb(showImdb) && validImdb(other.showImdb) && showImdb == other.showImdb
    }
}

internal fun positive(value: Int?) = value != null && value > 0
internal fun validImdb(imdb: String?) = imdb != null && Regex("tt[0-9]+").matches(imdb)

data class LibraryItem(
    val provider: String,
    val id: String,
    val title: String,
    val year: String = "",
    val canonical: TraktMediaId? = null,
    val mediaType: String = "movie",
    val artwork: String? = null,
    val seriesId: String? = null,
    val seriesTitle: String? = null,
    val season: Int? = null,
    val episode: Int? = null
) {
    fun matches(other: LibraryItem): Boolean {
        if (provider.isNotBlank() && id.isNotBlank() && provider == other.provider && id == other.id &&
            mediaType == other.mediaType && season == other.season && episode == other.episode
        ) return true
        return canonical?.let { own -> other.canonical?.let(own::matches) } ?: false
    }

    internal fun preferredOver(previous: LibraryItem): LibraryItem {
        if (provider == "trakt" && previous.provider != "trakt") {
            return previous.copy(canonical = canonical ?: previous.canonical)
        }
        return copy(canonical = canonical ?: previous.canonical, artwork = artwork ?: previous.artwork)
    }
}

enum class SyncPlaybackEvent { LOCAL, START, PAUSE, STOP }

data class LibraryProgress(
    val item: LibraryItem,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
    val seen: Boolean,
    val progressPercent: Double
) {
    /** Remote resume records can contain a percentage without a duration. */
    fun positionFor(duration: Long): Long =
        if (durationMs <= 0L && duration > 0L) (progressPercent / 100.0 * duration).toLong() else positionMs
}

data class LocalLibrary(
    val watchlist: List<LibraryItem> = emptyList(),
    val progress: List<LibraryProgress> = emptyList()
) {
    fun progressFor(item: LibraryItem): LibraryProgress? = progress.firstOrNull { it.item.matches(item) }
    fun contains(item: LibraryItem): Boolean = watchlist.any { it.matches(item) }

    internal fun withProgress(
        item: LibraryItem,
        positionMs: Long,
        durationMs: Long,
        updatedAtMs: Long,
        completed: Boolean
    ): LocalLibrary {
        if (item.mediaType == "series" || durationMs <= 0 || (positionMs <= 0 && !completed)) return this
        val old = progressFor(item)
        val position = if (completed) durationMs else positionMs.coerceIn(0L, durationMs)
        val percent = (position.toDouble() / durationMs) * 100.0
        val enriched = old?.let { item.preferredOver(it.item) } ?: item
        return withProgressRecord(LibraryProgress(enriched, position, durationMs, updatedAtMs, percent >= 80.0, percent))
    }

    internal fun withProgressRecord(entry: LibraryProgress): LocalLibrary {
        val existing = progressFor(entry.item)
        if (existing != null && existing.updatedAtMs > entry.updatedAtMs) return this
        val merged = if (existing == null) entry else entry.copy(item = entry.item.preferredOver(existing.item))
        return copy(progress = (listOf(merged) + progress.filterNot { it.item.matches(entry.item) })
            .sortedByDescending { it.updatedAtMs }.take(MAX_LOCAL_PROGRESS))
    }

    internal fun withWatchlist(item: LibraryItem, listed: Boolean): LocalLibrary {
        val existing = watchlist.firstOrNull(item::matches)
        return if (!listed) copy(watchlist = watchlist.filterNot(item::matches))
        else if (existing == null) copy(watchlist = listOf(item) + watchlist)
        else copy(watchlist = watchlist.map { if (it === existing) item.preferredOver(existing) else it })
    }

    /** Entfernt einen Eintrag aus dem lokalen Wiedergabeverlauf. */
    fun removeProgress(item: LibraryItem): LocalLibrary =
        copy(progress = progress.filterNot { it.item.matches(item) })
}

private const val MAX_LOCAL_PROGRESS = 500
