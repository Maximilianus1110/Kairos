package de.kairos.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope

data class MediaId(val provider: String, val value: String)

data class Movie(val id: MediaId, val title: String, val year: String)

data class CatalogResult(val movies: List<Movie>, val unavailable: List<String>)

interface StreamProvider {
    val id: String
    val name: String
    val categories: Set<Category>
        get() = emptySet()

    suspend fun catalog(category: Category): List<Movie> = emptyList()
    suspend fun search(query: String): List<Movie>
    suspend fun resolve(id: MediaId): String?
}

class StreamService(private val providers: List<StreamProvider>) {
    init {
        require(providers.map { it.id }.distinct().size == providers.size)
    }

    suspend fun catalog(category: Category?, query: String): CatalogResult = supervisorScope {
        val sources = if (category == null) providers else providers.filter { category in it.categories }
        val results = sources.map { provider ->
            async {
                try {
                    val movies = if (category == null) provider.search(query) else provider.catalog(category)
                    CatalogResult(movies, emptyList())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    CatalogResult(emptyList(), listOf(provider.name))
                }
            }
        }.awaitAll()
        CatalogResult(results.flatMap { it.movies }.distinctBy { it.id }, results.flatMap { it.unavailable })
    }

    suspend fun resolve(id: MediaId): String? =
        providers.firstOrNull { it.id == id.provider }?.resolve(id)

    fun sourceName(id: MediaId): String =
        providers.firstOrNull { it.id == id.provider }?.name.orEmpty()
}
