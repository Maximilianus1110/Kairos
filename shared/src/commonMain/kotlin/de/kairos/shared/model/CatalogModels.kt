package de.kairos.shared.model

import de.kairos.tv.LibraryItem
import de.kairos.tv.PlaybackSource
import de.kairos.tv.TraktMediaId
import de.kairos.tv.TraktMediaKind

enum class MediaKind(val routeValue: String, val libraryType: String) {
    MOVIE("movie", "movie"),
    SERIES("series", "series");

    companion object {
        fun fromRoute(value: String): MediaKind =
            if (value == "series" || value == "tv") SERIES else MOVIE
    }
}

enum class SourceSelectionMode {
    AUTO_PLAY,
    ALWAYS_ASK
}

/**
 * Wählbare TV-Oberflächenstile in den Kairos-TV-Einstellungen.
 */
enum class TvUiStyle {
    CLASSIC,
    SPOTLIGHT_EXPAND,
    CINEMA_CARD,
    HORIZON
}

/**
 * Konfigurierbare Kategorien für die Startseite (Reihenfolge & Sichtbarkeit anpassbar).
 */
enum class HomeSectionId(val defaultVisible: Boolean) {
    CONTINUE_WATCHING(true),
    RECOMMENDATIONS(true),
    POPULAR_MOVIES(true),
    NEW_MOVIES(true),
    POPULAR_SERIES(true),
    ANIME(true),
    DOCS(true),
    ACTION(true),
    SCIFI(true),
    TOP_RATED_MOVIES(false),
    TOP_RATED_SERIES(false),
    COMEDY(false),
    THRILLER(false),
    HORROR(false),
    DRAMA(false),
    FAMILY(false);

    companion object {
        val DefaultOrder: List<HomeSectionId> = entries.toList()
        val DefaultHidden: Set<HomeSectionId> = entries.filterNot { it.defaultVisible }.toSet()
    }
}

enum class DiscoverSort(val tmdbMovieValue: String, val tmdbTvValue: String) {
    POPULARITY("popularity.desc", "popularity.desc"),
    RATING("vote_average.desc", "vote_average.desc"),
    NEWEST("primary_release_date.desc", "first_air_date.desc")
}

data class DiscoverFilter(
    val kind: MediaKind? = null,
    val genreId: Int? = null,
    val year: Int? = null,
    val sort: DiscoverSort = DiscoverSort.POPULARITY
)

data class GenreOption(
    val id: Int,
    val name: String
)

object TmdbGenres {
    val All: List<GenreOption> = listOf(
        GenreOption(28, "Action"),
        GenreOption(12, "Abenteuer"),
        GenreOption(16, "Animation"),
        GenreOption(35, "Komödie"),
        GenreOption(80, "Krimi"),
        GenreOption(99, "Dokumentation"),
        GenreOption(18, "Drama"),
        GenreOption(10751, "Familie"),
        GenreOption(14, "Fantasy"),
        GenreOption(27, "Horror"),
        GenreOption(9648, "Mystery"),
        GenreOption(10749, "Liebesfilm"),
        GenreOption(878, "Sci-Fi"),
        GenreOption(53, "Thriller"),
        GenreOption(10759, "Action & Abenteuer"),
        GenreOption(10765, "Sci-Fi & Fantasy")
    )

    private val byId: Map<Int, String> = All.associate { it.id to it.name }

    fun namesFor(ids: List<Int>): List<String> =
        ids.mapNotNull(byId::get).distinct()
}

data class TmdbItem(
    val id: Int,
    val kind: MediaKind,
    val title: String,
    val originalTitle: String = title,
    val year: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String = "",
    val voteAverage: Double = 0.0,
    val genreIds: List<Int> = emptyList(),
    val releaseDate: String = ""
) {
    val stableKey: String get() = "${kind.routeValue}:$id"

    fun toLibraryItem(): LibraryItem = LibraryItem(
        provider = "tmdb",
        id = "${kind.routeValue}:$id",
        title = title,
        year = year,
        canonical = TraktMediaId(
            kind = if (kind == MediaKind.SERIES) TraktMediaKind.SHOW else TraktMediaKind.MOVIE,
            tmdb = id
        ),
        mediaType = kind.libraryType,
        artwork = posterUrl
    )
}

data class CastMember(
    val id: Int,
    val name: String,
    val character: String,
    val profileUrl: String?
)

data class TrailerInfo(
    val key: String,
    val name: String,
    val site: String
) {
    val watchUrl: String
        get() = if (site.equals("YouTube", ignoreCase = true)) {
            "https://www.youtube.com/watch?v=$key"
        } else {
            key
        }
}

data class TmdbSeasonSummary(
    val seasonNumber: Int,
    val name: String,
    val episodeCount: Int,
    val airYear: String = "",
    val posterUrl: String? = null
)

data class TmdbEpisode(
    val id: Int,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val overview: String = "",
    val runtimeMinutes: Int? = null,
    val stillUrl: String? = null,
    val airDate: String = ""
) {
    fun toLibraryItem(series: TmdbDetails): LibraryItem = LibraryItem(
        provider = "tmdb",
        id = "episode:${series.id}:${seasonNumber}:${episodeNumber}",
        title = name.ifBlank { "Folge $episodeNumber" },
        year = series.year,
        canonical = TraktMediaId(
            kind = TraktMediaKind.EPISODE,
            tmdb = id.takeIf { it > 0 },
            season = seasonNumber,
            episode = episodeNumber,
            showTmdb = series.id,
            showImdb = series.imdbId
        ),
        mediaType = "episode",
        artwork = stillUrl ?: series.backdropUrl ?: series.posterUrl,
        seriesId = "series:${series.id}",
        seriesTitle = series.title,
        season = seasonNumber,
        episode = episodeNumber
    )
}

data class TmdbDetails(
    val id: Int,
    val kind: MediaKind,
    val title: String,
    val originalTitle: String = title,
    val tagline: String = "",
    val overview: String = "",
    val year: String = "",
    val runtimeMinutes: Int? = null,
    val certification: String? = null,
    val voteAverage: Double = 0.0,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val imdbId: String? = null,
    val genres: List<String> = emptyList(),
    val genreIds: List<Int> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val directors: List<String> = emptyList(),
    val trailers: List<TrailerInfo> = emptyList(),
    val similar: List<TmdbItem> = emptyList(),
    val seasons: List<TmdbSeasonSummary> = emptyList()
) {
    fun toLibraryItem(): LibraryItem = LibraryItem(
        provider = "tmdb",
        id = "${kind.routeValue}:$id",
        title = title,
        year = year,
        canonical = TraktMediaId(
            kind = if (kind == MediaKind.SERIES) TraktMediaKind.SHOW else TraktMediaKind.MOVIE,
            tmdb = id,
            imdb = imdbId
        ),
        mediaType = kind.libraryType,
        artwork = posterUrl
    )
}

/**
 * Aufgelöste Stream-Quelle aus einem xStream-Anbieter mit ehrlichen Metadaten (ohne erfundene Qualitätsangaben).
 */
data class ResolvedMediaSource(
    val id: String,
    val providerId: String,
    val providerName: String,
    val hosterLabel: String,
    val languageLabel: String? = null,
    val formatLabel: String? = null,
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val isPreferred: Boolean = false
) {
    val displayLabel: String
        get() = listOfNotNull(
            providerName.takeIf(String::isNotBlank),
            hosterLabel.takeIf(String::isNotBlank),
            languageLabel?.takeIf(String::isNotBlank)
        ).distinct().joinToString(" · ")

    fun toPlaybackSource(): PlaybackSource = PlaybackSource(
        id = id,
        label = displayLabel,
        url = url,
        mimeType = mimeType,
        headers = headers
    )
}

enum class ProviderCheckOutcome {
    FOUND,
    LOGIN_REQUIRED,
    CAPTCHA_REQUIRED,
    NO_MATCH,
    MATCH_NO_STREAMS,
    UNREACHABLE
}

data class ProviderCheckResult(
    val providerId: String,
    val providerName: String,
    val outcome: ProviderCheckOutcome,
    val streamCount: Int = 0,
    val detail: String? = null,
    val blockedHosters: List<String> = emptyList(),
    val supportsAccountLogin: Boolean = false
)

/**
 * Wird ausschließlich gesetzt, wenn alle Anbieter geprüft wurden, kein freier Hoster
 * aufgelöst werden konnte und als letzter möglicher Weg nur noch Login- oder CAPTCHA-geschützte Hoster vorliegen.
 */
data class FallbackStreamGate(
    val reason: de.kairos.tv.StreamGateReason,
    val providerIds: List<String>,
    val providerNames: List<String>,
    val hosters: List<String> = emptyList(),
    val supportsAccountLogin: Boolean = false
) {
    fun userMessage(): String {
        val providersText = providerNames.distinct().joinToString(", ")
        val hostersSuffix = hosters.distinct().takeIf { it.isNotEmpty() }
            ?.let { " (${it.joinToString(", ")})" }.orEmpty()
        return when (reason) {
            de.kairos.tv.StreamGateReason.LOGIN_REQUIRED ->
                "Kein frei auflösbarer Hoster gefunden. $providersText$hostersSuffix benötigt einen Account-Login in den Einstellungen."
            de.kairos.tv.StreamGateReason.CAPTCHA_REQUIRED ->
                if (supportsAccountLogin) {
                    "Kein frei auflösbarer Hoster gefunden. $providersText$hostersSuffix verlangt ein CAPTCHA – ein Account-Login in den Einstellungen kann helfen."
                } else {
                    "Kein frei auflösbarer Hoster gefunden. $providersText$hostersSuffix verlangt ein CAPTCHA bzw. Bot-Schutz."
                }
        }
    }
}

/**
 * Fortschritts-Update während der parallelen Quellen-Auflösung.
 */
data class SourceResolutionUpdate(
    val sources: List<ResolvedMediaSource>,
    val isLoading: Boolean,
    val checkedProviders: Int,
    val totalProviders: Int,
    val failedProviders: List<String> = emptyList(),
    val providerResults: List<ProviderCheckResult> = emptyList(),
    val fallbackGate: FallbackStreamGate? = null
)
