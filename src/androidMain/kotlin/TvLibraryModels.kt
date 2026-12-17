package de.kairos.tv

internal data class TvEntry(
    val item: LibraryItem,
    val overview: String? = null,
    val backdrop: String? = null,
    val detail: String? = null,
    val progress: Float? = null,
    val imdb: String? = null,
    val seriesImdb: String? = null
) {
    val id get() = MediaId(item.provider, item.id)
    val key get() = "${item.provider}:${item.mediaType}:${item.id}"
}

internal fun Movie.tvEntry() = TvEntry(
    LibraryItem(id.provider, id.value, title, year, mediaType = "movie", artwork = artwork),
    overview = overview, backdrop = backdrop, imdb = imdb
)

internal fun Series.tvEntry() = TvEntry(
    LibraryItem(id.provider, id.value, title, year, mediaType = "series", artwork = artwork),
    overview = overview, backdrop = backdrop, imdb = imdb
)

internal fun Episode.tvEntry(series: TvEntry) = TvEntry(
    LibraryItem(
        id.provider, id.value, title, series.item.year, mediaType = "episode", artwork = artwork ?: series.item.artwork,
        seriesId = seriesId.value, seriesTitle = series.item.title, season = season, episode = number
    ),
    overview = overview, backdrop = series.backdrop,
    detail = "Staffel $season · Folge $number",
    seriesImdb = series.imdb ?: series.item.canonical?.imdb
)

internal fun TvEntry.withProviderIdentity(): TvEntry {
    val id = imdb?.takeIf { it.matches(Regex("tt[0-9]{5,}")) } ?: return this
    if (item.mediaType == "episode" || item.canonical != null) return this
    val kind = if (item.mediaType == "series") TraktMediaKind.SHOW else TraktMediaKind.MOVIE
    return copy(item = item.copy(canonical = TraktMediaId(kind, imdb = id)))
}
