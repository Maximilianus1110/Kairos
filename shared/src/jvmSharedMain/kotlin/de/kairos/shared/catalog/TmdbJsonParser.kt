package de.kairos.shared.catalog

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import de.kairos.shared.model.CastMember
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.model.TmdbItem
import de.kairos.shared.model.TmdbSeasonSummary
import de.kairos.shared.model.TrailerInfo

/**
 * Parser für TMDB-v3-JSON-Antworten (funktioniert identisch auf Android und Desktop-JVM).
 */
object TmdbJsonParser {

    private const val IMAGE_BASE = "https://image.tmdb.org/t/p/"

    fun imageUrl(path: String?, size: String): String? =
        path?.takeIf { it.startsWith("/") && it.length > 1 }?.let { "$IMAGE_BASE$size$it" }

    fun parseItemList(rawJson: String, forcedKind: MediaKind? = null): List<TmdbItem> {
        val root = JsonParser.parseString(rawJson).asJsonObject
        return root.objects("results").mapNotNull { obj -> parseItem(obj, forcedKind) }
    }

    /**
     * Wählt das beste transparente PNG-ClearLogo aus TMDB `/images` (bevorzugt DE, dann EN, dann neutral).
     */
    fun parseBestLogoUrl(rawJson: String): String? {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return null
        val logos = root.objects("logos").filter { obj ->
            val path = obj.str("file_path")
            path.startsWith("/") && !path.endsWith(".svg", ignoreCase = true)
        }
        if (logos.isEmpty()) return null

        fun langRank(obj: JsonObject): Int = when (obj.str("iso_639_1").lowercase()) {
            "de" -> 0
            "en" -> 1
            "" -> 2
            else -> 3
        }

        val best = logos.minWithOrNull(
            compareBy<JsonObject> { langRank(it) }
                .thenByDescending { (it.doubleVal("aspect_ratio") ?: 0.0) >= 1.2 }
                .thenByDescending { it.doubleVal("vote_average") ?: 0.0 }
                .thenByDescending { it.intVal("width") ?: 0 }
        ) ?: return null
        return imageUrl(best.str("file_path"), "w500")
    }

    fun parseItem(obj: JsonObject, forcedKind: MediaKind? = null): TmdbItem? {
        val mediaType = obj.str("media_type")
        if (forcedKind == null && mediaType == "person") return null
        val kind = forcedKind ?: when (mediaType) {
            "tv" -> MediaKind.SERIES
            "movie" -> MediaKind.MOVIE
            else -> if (obj.has("first_air_date") || obj.has("name")) MediaKind.SERIES else MediaKind.MOVIE
        }
        val id = obj.intVal("id") ?: return null
        val title = if (kind == MediaKind.SERIES) {
            obj.str("name").ifBlank { obj.str("original_name") }
        } else {
            obj.str("title").ifBlank { obj.str("original_title") }
        }
        if (title.isBlank()) return null

        val originalTitle = if (kind == MediaKind.SERIES) {
            obj.str("original_name").ifBlank { title }
        } else {
            obj.str("original_title").ifBlank { title }
        }
        val date = if (kind == MediaKind.SERIES) obj.str("first_air_date") else obj.str("release_date")
        val year = date.take(4)
        val genreIds = obj.array("genre_ids")?.mapNotNull { it.asIntOrNull() }.orEmpty()

        return TmdbItem(
            id = id,
            kind = kind,
            title = title,
            originalTitle = originalTitle,
            year = year,
            posterUrl = imageUrl(obj.str("poster_path"), "w500"),
            backdropUrl = imageUrl(obj.str("backdrop_path"), "w1280"),
            overview = obj.str("overview"),
            voteAverage = obj.doubleVal("vote_average") ?: 0.0,
            genreIds = genreIds,
            releaseDate = date
        )
    }

    fun parseDetails(rawJson: String, kind: MediaKind): TmdbDetails {
        val obj = JsonParser.parseString(rawJson).asJsonObject
        val id = obj.intVal("id") ?: error("Fehlende TMDB-ID")
        val title = if (kind == MediaKind.SERIES) {
            obj.str("name").ifBlank { obj.str("original_name") }
        } else {
            obj.str("title").ifBlank { obj.str("original_title") }
        }
        val originalTitle = if (kind == MediaKind.SERIES) {
            obj.str("original_name").ifBlank { title }
        } else {
            obj.str("original_title").ifBlank { title }
        }
        val date = if (kind == MediaKind.SERIES) obj.str("first_air_date") else obj.str("release_date")
        val runtime = if (kind == MediaKind.SERIES) {
            obj.array("episode_run_time")?.firstOrNull()?.asIntOrNull()?.takeIf { it > 0 }
        } else {
            obj.intVal("runtime")?.takeIf { it > 0 }
        }
        val genreObjects = obj.objects("genres")
        val genres = genreObjects.mapNotNull { it.str("name").takeIf(String::isNotBlank) }
        val genreIds = genreObjects.mapNotNull { it.intVal("id") }
        val imdbId = obj.str("imdb_id").takeIf { it.startsWith("tt") }
            ?: obj.obj("external_ids")?.str("imdb_id")?.takeIf { it.startsWith("tt") }

        val credits = obj.obj("credits")
        val cast = credits?.objects("cast").orEmpty().take(16).mapNotNull { person ->
            val personId = person.intVal("id") ?: return@mapNotNull null
            val name = person.str("name").takeIf(String::isNotBlank) ?: return@mapNotNull null
            CastMember(
                id = personId,
                name = name,
                character = person.str("character"),
                profileUrl = imageUrl(person.str("profile_path"), "w185")
            )
        }
        val directors = if (kind == MediaKind.SERIES) {
            obj.objects("created_by").mapNotNull { it.str("name").takeIf(String::isNotBlank) }
        } else {
            credits?.objects("crew").orEmpty()
                .filter { it.str("job").equals("Director", ignoreCase = true) }
                .mapNotNull { it.str("name").takeIf(String::isNotBlank) }
                .distinct()
        }

        val trailers = obj.obj("videos")?.objects("results").orEmpty()
            .filter { video ->
                video.str("site").equals("YouTube", ignoreCase = true) &&
                    video.str("key").isNotBlank() &&
                    video.str("type") in setOf("Trailer", "Teaser")
            }
            .sortedByDescending { it.str("type") == "Trailer" }
            .take(3)
            .map { video ->
                TrailerInfo(
                    key = video.str("key"),
                    name = video.str("name").ifBlank { "Trailer" },
                    site = video.str("site")
                )
            }

        val similar = obj.obj("similar")?.objects("results").orEmpty()
            .mapNotNull { parseItem(it, kind) }
            .filter { it.id != id }
            .take(15)

        val seasons = if (kind == MediaKind.SERIES) {
            obj.objects("seasons")
                .filter { (it.intVal("season_number") ?: -1) > 0 && (it.intVal("episode_count") ?: 0) > 0 }
                .mapNotNull { season ->
                    val number = season.intVal("season_number") ?: return@mapNotNull null
                    TmdbSeasonSummary(
                        seasonNumber = number,
                        name = season.str("name").ifBlank { "Staffel $number" },
                        episodeCount = season.intVal("episode_count") ?: 0,
                        airYear = season.str("air_date").take(4),
                        posterUrl = imageUrl(season.str("poster_path"), "w342")
                    )
                }
        } else {
            emptyList()
        }

        val certification = if (kind == MediaKind.SERIES) {
            extractTvCertification(obj)
        } else {
            extractMovieCertification(obj)
        }

        return TmdbDetails(
            id = id,
            kind = kind,
            title = title,
            originalTitle = originalTitle,
            tagline = obj.str("tagline"),
            overview = obj.str("overview"),
            year = date.take(4),
            runtimeMinutes = runtime,
            certification = certification,
            voteAverage = obj.doubleVal("vote_average") ?: 0.0,
            posterUrl = imageUrl(obj.str("poster_path"), "w500"),
            backdropUrl = imageUrl(obj.str("backdrop_path"), "w1280"),
            imdbId = imdbId,
            genres = genres,
            genreIds = genreIds,
            cast = cast,
            directors = directors,
            trailers = trailers,
            similar = similar,
            seasons = seasons
        )
    }

    fun parseSeasonEpisodes(rawJson: String): List<TmdbEpisode> {
        val root = JsonParser.parseString(rawJson).asJsonObject
        return root.objects("episodes").mapNotNull { ep ->
            val number = ep.intVal("episode_number") ?: return@mapNotNull null
            val season = ep.intVal("season_number") ?: 1
            TmdbEpisode(
                id = ep.intVal("id") ?: (season * 10_000 + number),
                seasonNumber = season,
                episodeNumber = number,
                name = ep.str("name").ifBlank { "Folge $number" },
                overview = ep.str("overview"),
                runtimeMinutes = ep.intVal("runtime")?.takeIf { it > 0 },
                stillUrl = imageUrl(ep.str("still_path"), "w500"),
                airDate = ep.str("air_date")
            )
        }
    }

    private fun extractMovieCertification(obj: JsonObject): String? {
        val countries = obj.obj("release_dates")?.objects("results").orEmpty()
        val preferred = listOf("DE", "AT", "US")
        for (iso in preferred) {
            val match = countries.firstOrNull { it.str("iso_3166_1").equals(iso, ignoreCase = true) }
            val cert = match?.objects("release_dates").orEmpty()
                .map { it.str("certification").trim() }
                .firstOrNull { it.isNotBlank() }
            if (cert != null) {
                return if (iso == "DE" && cert.all(Char::isDigit)) "FSK $cert" else cert
            }
        }
        return null
    }

    private fun extractTvCertification(obj: JsonObject): String? {
        val ratings = obj.obj("content_ratings")?.objects("results").orEmpty()
        for (iso in listOf("DE", "AT", "US")) {
            val cert = ratings.firstOrNull { it.str("iso_3166_1").equals(iso, ignoreCase = true) }
                ?.str("rating")?.trim()?.takeIf { it.isNotBlank() }
            if (cert != null) {
                return if (iso == "DE" && cert.all(Char::isDigit)) "FSK $cert" else cert
            }
        }
        return null
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()

    private fun JsonObject.intVal(key: String): Int? = get(key)?.asIntOrNull()

    private fun JsonObject.doubleVal(key: String): Double? =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.array(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.objects(key: String): List<JsonObject> =
        array(key)?.mapNotNull { if (it.isJsonObject) it.asJsonObject else null }.orEmpty()

    private fun JsonElement.asIntOrNull(): Int? =
        if (isJsonPrimitive && asJsonPrimitive.isNumber) runCatching { asInt }.getOrNull() else null
}
