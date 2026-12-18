package de.kairos.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope

data class MediaId(val provider: String, val value: String)

data class Movie(
    val id: MediaId,
    val title: String,
    val year: String,
    val artwork: String? = null,
    val overview: String? = null,
    val backdrop: String? = null,
    val imdb: String? = null
)

data class Series(
    val id: MediaId,
    val title: String,
    val year: String,
    val artwork: String? = null,
    val overview: String? = null,
    val backdrop: String? = null,
    val imdb: String? = null
)

data class Episode(
    val id: MediaId,
    val seriesId: MediaId,
    val season: Int,
    val number: Int,
    val title: String,
    val artwork: String? = null,
    val overview: String? = null
)

data class CatalogResult(
    val movies: List<Movie>,
    val unavailable: List<String>,
    val series: List<Series> = emptyList()
)

data class ResolvedStream(
    val url: String,
    val label: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap()
)

enum class StreamGateReason {
    LOGIN_REQUIRED,
    CAPTCHA_REQUIRED
}

data class StreamResolutionResult(
    val streams: List<ResolvedStream>,
    val blockedBy: StreamGateReason? = null,
    val blockedHosters: List<String> = emptyList(),
    val blockedUrl: String? = null
)

interface StreamProvider {
    val id: String
    val name: String
    val categories: Set<Category>
        get() = emptySet()
    val hasSeries: Boolean
        get() = false
    val supportsAccountLogin: Boolean
        get() = false

    suspend fun catalog(category: Category): List<Movie> = emptyList()
    suspend fun search(query: String): List<Movie>
    suspend fun searchSeries(query: String): List<Series> = emptyList()
    suspend fun episodes(id: MediaId): List<Episode> = emptyList()
    /** Lädt gezielt nur eine Staffel, sofern der Anbieter Staffelseiten getrennt abruft. */
    suspend fun episodesForSeason(id: MediaId, season: Int): List<Episode> = episodes(id)
    suspend fun resolve(id: MediaId): String?
    suspend fun streams(id: MediaId): List<ResolvedStream> =
        resolve(id)?.let { listOf(ResolvedStream(it, name)) }.orEmpty()
    suspend fun resolveStreams(id: MediaId): StreamResolutionResult =
        StreamResolutionResult(streams(id))
}

data class ProviderDescriptor(
    val id: String,
    val name: String,
    val hasSeries: Boolean,
    val supportsAccountLogin: Boolean = false
)

class StreamService(private val providers: List<StreamProvider>) {
    init {
        require(providers.map { it.id }.distinct().size == providers.size)
    }

    /** Liefert alle eingebundenen Anbieter samt Serien- und Login-Unterstützung. */
    fun providerDescriptors(): List<ProviderDescriptor> =
        providers.map { ProviderDescriptor(it.id, it.name, it.hasSeries, it.supportsAccountLogin) }

    /** Erzeugt eine gefilterte Service-Instanz für die aktivierten Anbieter-IDs. */
    fun filtered(enabledIds: Set<String>): StreamService =
        StreamService(providers.filter { it.id in enabledIds })

    suspend fun catalog(category: Category?, query: String): CatalogResult = supervisorScope {
        if (category != null) {
            load(providers.filter { category in it.categories }) {
                CatalogResult(catalog(category), emptyList())
            }
        } else {
            if (query.isBlank()) return@supervisorScope CatalogResult(emptyList(), emptyList())
            val movies = async { searchMovies(query, providers) }
            val shows = async { seriesCatalog(query) }
            val filmResult = movies.await()
            val seriesResult = shows.await()
            CatalogResult(filmResult.movies, (filmResult.unavailable + seriesResult.unavailable).distinct(), seriesResult.series)
        }
    }

    suspend fun series(query: String = ""): List<Series> = seriesCatalog(query).series

    suspend fun seriesCatalog(query: String = ""): CatalogResult = load(providers.filter { it.hasSeries }) {
        CatalogResult(emptyList(), emptyList(), searchSeries(query))
    }

    suspend fun episodes(id: MediaId): List<Episode> =
        providers.firstOrNull { it.id == id.provider && it.hasSeries }?.episodes(id).orEmpty()

    suspend fun movieSources(movie: Movie): List<Movie> {
        val others = searchMovies(movie.title, providers.filter { it.id != movie.id.provider })
        return listOf(movie) + others.movies.filter { movie.matches(it) }
    }

    suspend fun resolve(id: MediaId): String? =
        providers.firstOrNull { it.id == id.provider }?.resolve(id)

    suspend fun streams(id: MediaId): List<ResolvedStream> =
        providers.firstOrNull { it.id == id.provider }?.streams(id).orEmpty().distinctBy(ResolvedStream::url)

    fun sourceName(id: MediaId): String =
        providers.firstOrNull { it.id == id.provider }?.name.orEmpty()

    private suspend fun searchMovies(query: String, sources: List<StreamProvider>) = load(sources) {
        CatalogResult(search(query), emptyList())
    }

    private suspend fun load(
        sources: List<StreamProvider>,
        fetch: suspend StreamProvider.() -> CatalogResult
    ): CatalogResult = supervisorScope {
        val results = sources.map { provider ->
            async {
                try {
                    provider.fetch()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    CatalogResult(emptyList(), listOf(provider.name))
                }
            }
        }.awaitAll()
        CatalogResult(
            results.flatMap { it.movies }.distinctBy { it.id },
            results.flatMap { it.unavailable }.distinct(),
            results.flatMap { it.series }.distinctBy { it.id }
        )
    }

    private fun Movie.matches(other: Movie): Boolean {
        if (imdb != null && other.imdb != null) return imdb == other.imdb
        val normalized = title.filter(Char::isLetterOrDigit).lowercase()
        return year.matches(Regex("[0-9]{4}")) && year == other.year && normalized.isNotEmpty() &&
            normalized == other.title.filter(Char::isLetterOrDigit).lowercase()
    }
}
