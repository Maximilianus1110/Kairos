package de.kairos.tv

import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

internal class NetzkinoProvider(
    private val fetch: suspend (String) -> JsonObject = ::getJson,
    private val graph: suspend (query: String, variables: JsonObject) -> JsonObject = ::netzkinoGraph
) : StreamProvider {
    override val id = "netzkino"
    override val name = "Netzkino"
    override val categories = Category.entries.toSet()
    override val hasSeries = true

    override suspend fun catalog(category: Category) = movies(Netzkino.categoryUrl(category))

    override suspend fun search(query: String): List<Movie> = supervisorScope {
        val title = query.trim().take(150)
        if (title.isEmpty()) return@supervisorScope emptyList()
        val cached = async { attempt { movies(Netzkino.searchUrl(title)) } }
        val catalog = async { attempt { graphMovies(title) } }
        val cachedMovies = cached.await()
        val catalogMovies = catalog.await()
        if (cachedMovies.isFailure && catalogMovies.isFailure) {
            throw requireNotNull(cachedMovies.exceptionOrNull())
        }
        mergeMovies(cachedMovies.getOrDefault(emptyList()), catalogMovies.getOrDefault(emptyList()))
    }

    override suspend fun searchSeries(query: String): List<Series> {
        val title = query.trim().take(150)
        val data = if (title.isBlank()) graph(seriesCatalogQuery, JsonObject())
        else graph(seriesSearchQuery, variables("title", title))
        return data.nodes("allCmsSeries").mapNotNull { show ->
            val slug = show.string("slug")
            val seriesTitle = show.string("title")
            if (!slugPattern.matches(slug) || seriesTitle.isBlank() || !show.flag("isActive")) return@mapNotNull null
            Series(
                MediaId(id, "series:$slug"), seriesTitle, show.firstText("productionYear"),
                artwork = show.image("coverImage"),
                overview = show.overview(),
                backdrop = show.image("widescreenImage"),
                imdb = show.string("imdbIdentifier").asImdb()
            )
        }.distinctBy { it.id }
    }

    override suspend fun episodes(id: MediaId): List<Episode> {
        val slug = id.value.removePrefix("series:")
        if (id.provider != this.id || slug == id.value || !slugPattern.matches(slug)) return emptyList()
        val show = graph(episodeQuery, variables("slug", slug)).nodes("allCmsSeries").firstOrNull() ?: return emptyList()
        if (!show.flag("isActive")) return emptyList()
        return show.nodes("cmsSeasonsBySeriesId").flatMapIndexed { seasonIndex, season ->
            val seasonNumber = season.number("seasonInSeries")
                ?: seasonNumberPattern.find(season.string("title"))?.groupValues?.get(1)?.toIntOrNull()
                ?: (seasonIndex + 1)
            season.nodes("cmsEpisodesBySeasonId").mapIndexedNotNull { episodeIndex, episode ->
                val path = episode.obj("videoSource")?.string("pmdUrl").orEmpty().trim()
                val episodeId = MediaId(this.id, path)
                if (!episode.flag("isActive") || !episode.flag("hasDrm", false) || Netzkino.streamUrl(episodeId) == null) {
                    return@mapIndexedNotNull null
                }
                val number = episode.number("episodeInSeason") ?: (episodeIndex + 1)
                Episode(
                    episodeId, id, seasonNumber, number,
                    episode.string("title").ifBlank { "Folge $number" },
                    artwork = episode.image("videoStillImage") ?: episode.image("widescreenImage"),
                    overview = episode.overview()
                )
            }
        }.sortedWith(compareBy(Episode::season, Episode::number)).distinctBy { it.id }
    }

    override suspend fun resolve(id: MediaId) = Netzkino.streamUrl(id)

    private suspend fun movies(url: String): List<Movie> {
        val response = fetch(url)
        val posts = response.array("posts") ?: error("Missing posts")
        return posts.mapNotNull { item ->
            val movie = item as? JsonObject ?: return@mapNotNull null
            val fields = movie.obj("custom_fields") ?: return@mapNotNull null
            Netzkino.movie(
                movie.string("title"), fields.firstText("Jahr"), fields.firstText("Streaming"),
                drm = !fields.flag("drm", false)
            )?.copy(
                artwork = movie.string("thumbnail").asHttpsImage() ?: fields.firstText("Artikelbild").asHttpsImage(),
                overview = movie.string("content").takeIf(String::isNotBlank),
                backdrop = fields.firstText("featured_img_all").asHttpsImage(),
                imdb = imdbPattern.find(fields.firstText("IMDb-Link"))?.value
            )
        }
    }

    private suspend fun graphMovies(query: String): List<Movie> =
        graph(movieSearchQuery, variables("title", query)).nodes("allCmsMovies").mapNotNull { movie ->
            if (!movie.flag("isActive") || !movie.flag("isStreamable") || !movie.flag("hasDrm", false)) return@mapNotNull null
            val path = movie.obj("videoSource")?.string("pmdUrl").orEmpty().trim()
            Netzkino.movie(movie.string("title"), movie.firstText("productionYear"), path, drm = false)?.copy(
                artwork = movie.image("coverImage"),
                overview = movie.overview(),
                backdrop = movie.image("widescreenImage"),
                imdb = movie.string("imdbIdentifier").asImdb()
            )
        }

    private fun mergeMovies(cached: List<Movie>, graphMovies: List<Movie>): List<Movie> {
        val merged = cached.toMutableList()
        for (incoming in graphMovies) {
            val index = merged.indexOfFirst { existing -> existing.sameTitle(incoming) }
            if (index < 0) {
                merged.add(incoming)
                continue
            }
            val existing = merged[index]
            merged[index] = existing.copy(
                year = existing.year.ifBlank { incoming.year },
                artwork = existing.artwork ?: incoming.artwork,
                overview = existing.overview ?: incoming.overview,
                backdrop = existing.backdrop ?: incoming.backdrop,
                imdb = existing.imdb ?: incoming.imdb
            )
        }
        return merged
    }

    private fun Movie.sameTitle(other: Movie): Boolean {
        if (Netzkino.streamUrl(id) == Netzkino.streamUrl(other.id)) return true
        if (imdb != null && other.imdb != null) return imdb == other.imdb
        return year.isNotBlank() && year == other.year && titleKey(title) == titleKey(other.title)
    }

    private fun titleKey(title: String) = title.filter(Char::isLetterOrDigit).lowercase()

    private fun JsonObject.flag(key: String, expected: Boolean = true) =
        firstText(key).equals(expected.toString(), ignoreCase = true)

    private fun JsonObject.image(key: String) = obj(key)?.string("masterUrl")?.asHttpsImage()
    private fun JsonObject.overview() =
        string("longSynopsis").ifBlank { string("shortSynopsis") }.takeIf(String::isNotBlank)
    private fun JsonObject.nodes(key: String) = obj(key)?.objects("nodes").orEmpty()
    private fun JsonObject.number(key: String) = firstText(key).toIntOrNull()?.takeIf { it > 0 }
    private fun String.asImdb() = takeIf { imdbPattern.matches(it) }
    private fun String.asHttpsImage() = takeIf { it.startsWith("https://") && it.length > 8 }

    private suspend fun <T> attempt(operation: suspend () -> T): Result<T> = try {
        Result.success(operation())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private companion object {
        val slugPattern = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}_.-]{0,199}")
        val imdbPattern = Regex("tt[0-9]{7,}")
        val seasonNumberPattern = Regex("(?:Staffel|Season)\\s*(\\d+)", RegexOption.IGNORE_CASE)
        const val seriesFields = "slug title productionYear imdbIdentifier isActive longSynopsis shortSynopsis " +
            "coverImage { masterUrl } widescreenImage { masterUrl }"
        const val seriesCatalogQuery = "query { allCmsSeries(first: 50, orderBy: TITLE_ASC) { nodes { $seriesFields } } }"
        const val seriesSearchQuery = "query (\$title: String!) { allCmsSeries(first: 30, orderBy: TITLE_ASC," +
            "filter: { title: { includesInsensitive: \$title } }) { nodes { $seriesFields } } }"
        const val movieSearchQuery = "query (\$title: String!) { allCmsMovies(first: 40," +
            "filter: { title: { includesInsensitive: \$title } }) { nodes { title productionYear imdbIdentifier " +
            "isActive isStreamable hasDrm longSynopsis shortSynopsis coverImage { masterUrl } " +
            "widescreenImage { masterUrl } videoSource { pmdUrl } } } }"
        const val episodeQuery = "query (\$slug: String!) { allCmsSeries(first: 1, condition: { slug: \$slug }) { " +
            "nodes { isActive cmsSeasonsBySeriesId { nodes { title seasonInSeries cmsEpisodesBySeasonId { nodes { " +
            "title episodeInSeason isActive hasDrm videoSource { pmdUrl } videoStillImage { masterUrl } " +
            "widescreenImage { masterUrl } longSynopsis shortSynopsis } } } } } } }"
    }
}

private fun variables(name: String, value: String) = JsonObject().apply { addProperty(name, value) }

private suspend fun netzkinoGraph(query: String, variables: JsonObject): JsonObject {
    val body = JsonObject().apply {
        addProperty("query", query)
        add("variables", variables)
    }
    val response = fetchJson("https://data.netzkino.de/netzkino/graphql", body)
    return response.obj("data") ?: error("Netzkino returned no GraphQL data")
}
