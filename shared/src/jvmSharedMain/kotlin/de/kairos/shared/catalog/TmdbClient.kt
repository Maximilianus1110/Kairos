package de.kairos.shared.catalog

import de.kairos.shared.model.DiscoverFilter
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.model.TmdbItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class TmdbUnauthorizedException : IOException("TMDB-Token wurde abgelehnt oder fehlt.")

/**
 * TMDB-v3-Katalog- und Metadaten-Client mit kurzem In-Memory-Cache.
 * Unterstützt sowohl v4 API Read Access Tokens (Bearer JWT) als auch klassische 32-stellige v3 API-Keys.
 */
class TmdbClient(
    private val tokenProvider: () -> String?
) {
    private data class CacheEntry(val body: String, val storedAtMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    fun clearCache() {
        cache.clear()
    }

    /**
     * Prüft, ob ein eingegebener TMDB-Token gegen die TMDB-API gültig ist.
     */
    suspend fun validateToken(candidateToken: String): Boolean = withContext(Dispatchers.IO) {
        val cleaned = candidateToken.trim()
        if (cleaned.isBlank()) return@withContext false
        try {
            executeRequest("configuration", cleaned)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun trendingAll(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("trending/all/week?language=de-DE&page=$page"))

    suspend fun trendingMovies(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("trending/movie/week?language=de-DE&page=$page"), MediaKind.MOVIE)

    suspend fun trendingSeries(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("trending/tv/week?language=de-DE&page=$page"), MediaKind.SERIES)

    suspend fun recommendations(kind: MediaKind, tmdbId: Int, page: Int = 1): List<TmdbItem> {
        if (tmdbId <= 0) return emptyList()
        val endpoint = if (kind == MediaKind.SERIES) "tv/$tmdbId/recommendations" else "movie/$tmdbId/recommendations"
        return TmdbJsonParser.parseItemList(
            getCached("$endpoint?language=de-DE&page=$page"),
            kind
        )
    }

    /**
     * Personalisierte Vorschläge auf Basis zuletzt gesehener/gemerkter Titel (mit Trending-Fallback)
     * und voller Unterstützung für Endlos-Pagination.
     */
    suspend fun personalizedRecommendations(
        seeds: List<Pair<MediaKind, Int>>,
        page: Int = 1
    ): List<TmdbItem> = coroutineScope {
        val uniqueSeeds = seeds.distinct().filter { it.second > 0 }.take(3)
        val seedKeys = uniqueSeeds.mapTo(HashSet()) { "${it.first.routeValue}:${it.second}" }
        val recLists = uniqueSeeds.map { (kind, id) ->
            async { runCatching { recommendations(kind, id, page) }.getOrDefault(emptyList()) }
        }
        val trendingJob = async { runCatching { trendingAll(page) }.getOrDefault(emptyList()) }

        val combined = mutableListOf<TmdbItem>()
        val perSeed = recLists.map { it.await() }
        val maxLen = perSeed.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            perSeed.forEach { list ->
                list.getOrNull(i)?.let { item ->
                    if (item.stableKey !in seedKeys) combined.add(item)
                }
            }
        }
        if (combined.size < 12) {
            trendingJob.await().forEach { item ->
                if (item.stableKey !in seedKeys) combined.add(item)
            }
        }
        combined.distinctBy { it.stableKey }
    }

    suspend fun popularMovies(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("movie/popular?language=de-DE&region=DE&page=$page"), MediaKind.MOVIE)

    suspend fun nowPlayingMovies(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("movie/now_playing?language=de-DE&region=DE&page=$page"), MediaKind.MOVIE)

    suspend fun topRatedMovies(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("movie/top_rated?language=de-DE&region=DE&page=$page"), MediaKind.MOVIE)

    suspend fun popularSeries(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("tv/popular?language=de-DE&page=$page"), MediaKind.SERIES)

    suspend fun onTheAirSeries(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("tv/on_the_air?language=de-DE&page=$page"), MediaKind.SERIES)

    suspend fun topRatedSeries(page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(getCached("tv/top_rated?language=de-DE&page=$page"), MediaKind.SERIES)

    suspend fun animeCatalog(page: Int = 1): List<TmdbItem> = coroutineScope {
        val series = async {
            TmdbJsonParser.parseItemList(
                getCached("discover/tv?language=de-DE&with_genres=16&with_original_language=ja&sort_by=popularity.desc&page=$page"),
                MediaKind.SERIES
            )
        }
        val movies = async {
            TmdbJsonParser.parseItemList(
                getCached("discover/movie?language=de-DE&with_genres=16&with_original_language=ja&sort_by=popularity.desc&page=$page"),
                MediaKind.MOVIE
            )
        }
        (series.await() + movies.await())
            .sortedByDescending { it.voteAverage }
            .distinctBy { it.stableKey }
    }

    suspend fun documentariesCatalog(page: Int = 1): List<TmdbItem> = coroutineScope {
        val movies = async {
            TmdbJsonParser.parseItemList(
                getCached("discover/movie?language=de-DE&with_genres=99&sort_by=popularity.desc&page=$page"),
                MediaKind.MOVIE
            )
        }
        val series = async {
            TmdbJsonParser.parseItemList(
                getCached("discover/tv?language=de-DE&with_genres=99&sort_by=popularity.desc&page=$page"),
                MediaKind.SERIES
            )
        }
        (movies.await() + series.await()).distinctBy { it.stableKey }
    }

    suspend fun moviesByGenre(genreId: Int, page: Int = 1): List<TmdbItem> =
        TmdbJsonParser.parseItemList(
            getCached("discover/movie?language=de-DE&with_genres=$genreId&sort_by=popularity.desc&page=$page"),
            MediaKind.MOVIE
        )

    suspend fun discover(filter: DiscoverFilter, page: Int = 1): List<TmdbItem> = coroutineScope {
        when (filter.kind) {
            MediaKind.MOVIE -> discoverKind(MediaKind.MOVIE, filter, page)
            MediaKind.SERIES -> discoverKind(MediaKind.SERIES, filter, page)
            null -> {
                val movies = async { discoverKind(MediaKind.MOVIE, filter, page) }
                val series = async { discoverKind(MediaKind.SERIES, filter, page) }
                interleave(movies.await(), series.await())
            }
        }
    }

    suspend fun search(query: String, kind: MediaKind? = null, page: Int = 1): List<TmdbItem> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        if (encoded.isBlank()) return emptyList()
        return when (kind) {
            MediaKind.MOVIE -> TmdbJsonParser.parseItemList(
                getCached("search/movie?language=de-DE&include_adult=false&query=$encoded&page=$page"),
                MediaKind.MOVIE
            )
            MediaKind.SERIES -> TmdbJsonParser.parseItemList(
                getCached("search/tv?language=de-DE&include_adult=false&query=$encoded&page=$page"),
                MediaKind.SERIES
            )
            null -> TmdbJsonParser.parseItemList(
                getCached("search/multi?language=de-DE&include_adult=false&query=$encoded&page=$page")
            )
        }
    }

    suspend fun details(kind: MediaKind, tmdbId: Int): TmdbDetails {
        val path = if (kind == MediaKind.SERIES) {
            "tv/$tmdbId?language=de-DE&append_to_response=credits,videos,similar,external_ids,content_ratings"
        } else {
            "movie/$tmdbId?language=de-DE&append_to_response=credits,videos,similar,external_ids,release_dates"
        }
        return TmdbJsonParser.parseDetails(getCached(path), kind)
    }

    suspend fun seasonEpisodes(tvId: Int, seasonNumber: Int): List<TmdbEpisode> =
        TmdbJsonParser.parseSeasonEpisodes(getCached("tv/$tvId/season/$seasonNumber?language=de-DE"))

    /** Lädt das beste transparente ClearLogo (DE -> EN) für Hero-Bühne und Detailseiten. */
    suspend fun logoUrl(kind: MediaKind, tmdbId: Int): String? {
        if (tmdbId <= 0) return null
        val endpoint = if (kind == MediaKind.SERIES) "tv/$tmdbId/images" else "movie/$tmdbId/images"
        return runCatching {
            TmdbJsonParser.parseBestLogoUrl(getCached("$endpoint?include_image_language=de,en,null"))
        }.getOrNull()
    }

    private suspend fun discoverKind(kind: MediaKind, filter: DiscoverFilter, page: Int): List<TmdbItem> {
        val params = buildList {
            add("language=de-DE")
            add("include_adult=false")
            add("page=$page")
            val sortParam = if (kind == MediaKind.SERIES) filter.sort.tmdbTvValue else filter.sort.tmdbMovieValue
            add("sort_by=$sortParam")
            if (filter.sort.name == "RATING") add("vote_count.gte=150")
            filter.genreId?.let { add("with_genres=$it") }
            filter.year?.let { year ->
                if (kind == MediaKind.SERIES) add("first_air_date_year=$year")
                else add("primary_release_year=$year")
            }
        }.joinToString("&")
        val endpoint = if (kind == MediaKind.SERIES) "discover/tv" else "discover/movie"
        return TmdbJsonParser.parseItemList(getCached("$endpoint?$params"), kind)
    }

    private suspend fun getCached(path: String): String = withContext(Dispatchers.IO) {
        val token = tokenProvider()?.trim().orEmpty()
        if (token.isBlank()) throw TmdbUnauthorizedException()
        val now = System.currentTimeMillis()
        cache[path]?.takeIf { now - it.storedAtMs < CACHE_TTL_MS }?.let { return@withContext it.body }
        val response = executeRequest(path, token)
        if (cache.size > 160) cache.clear()
        cache[path] = CacheEntry(response, now)
        response
    }

    private fun executeRequest(path: String, token: String): String {
        val isLegacyV3Key = token.length == 32 && token.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        val fullUrl = if (isLegacyV3Key) {
            val separator = if ('?' in path) '&' else '?'
            "https://api.themoviedb.org/3/$path${separator}api_key=${URLEncoder.encode(token, "UTF-8")}"
        } else {
            "https://api.themoviedb.org/3/$path"
        }
        val connection = URL(fullUrl).openConnection() as HttpURLConnection
        connection.connectTimeout = 7_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "Kairos-Mobile/0.1")
        if (!isLegacyV3Key) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val status = connection.responseCode
            if (status == 401 || status == 403) throw TmdbUnauthorizedException()
            if (status !in 200..299) throw IOException("TMDB-Anfrage fehlgeschlagen (HTTP $status)")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun <T> interleave(first: List<T>, second: List<T>): List<T> {
        val max = maxOf(first.size, second.size)
        return buildList(first.size + second.size) {
            for (index in 0 until max) {
                first.getOrNull(index)?.let(::add)
                second.getOrNull(index)?.let(::add)
            }
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 10 * 60 * 1000L
    }
}
