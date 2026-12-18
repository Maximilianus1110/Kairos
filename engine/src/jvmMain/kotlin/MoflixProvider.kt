package de.kairos.tv

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI

internal class MoflixProvider(private val fetch: SiteFetch, private val player: WebPlayer) : StreamProvider {
    override val id = "moflix"
    override val name = "Moflix"
    override val hasSeries = true
    private val lock = Mutex()
    private var lastSearch: Pair<String, Pair<Long, List<JsonObject>>>? = null

    override suspend fun search(query: String) = titles(query).filterNot(::isSeries).mapNotNull { item ->
        val key = item.firstText("id").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        Movie(MediaId(id, key.toString()), item.string("name"), year(item), image(item, "poster"),
            item.string("description"), image(item, "backdrop"),
            item.string("imdb_id").takeIf { it.matches(Regex("tt[0-9]{5,}")) })
    }

    override suspend fun searchSeries(query: String) = titles(query).filter(::isSeries).mapNotNull { item ->
        val key = item.firstText("id").toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
        Series(MediaId(id, key.toString()), item.string("name"), year(item), image(item, "poster"),
            item.string("description"), image(item, "backdrop"),
            item.string("imdb_id").takeIf { it.matches(Regex("tt[0-9]{5,}")) })
    }

    private suspend fun titles(query: String): List<JsonObject> = lock.withLock {
        val term = query.trim().take(150)
        if (term.isBlank()) return@withLock emptyList()
        val now = System.nanoTime()
        lastSearch?.takeIf { it.first == term && (now - it.second.first) / 1_000_000 < 90_000 }
            ?.second?.second?.let { return@withLock it }
        val html = fetch("$BASE/search/${encode(term)}", BASE).body
        val bootstrap = bootstrapPattern.find(html)?.groupValues?.get(1) ?: error("Missing Moflix results")
        val results = JsonParser.parseString(bootstrap).asJsonObject.obj("loaders")?.obj("searchPage")
            ?.objects("results").orEmpty().filter {
                it.string("model_type") == "title" && it.string("name").isNotBlank() && titleContains(it.string("name"), term)
            }.take(30)
        lastSearch = term to (now to results)
        results
    }

    override suspend fun episodes(id: MediaId): List<Episode> = supervisorScope {
        val key = id.value.toIntOrNull()?.takeIf { id.provider == this@MoflixProvider.id && it > 0 }
            ?: return@supervisorScope emptyList()
        val seasons = buildList {
            var page = 1
            repeat(8) {
                val data = json("$BASE/api/v1/titles/$key?load=seasons&page=$page").obj("seasons")
                    ?: return@repeat
                addAll(data.objects("data").mapNotNull { it.firstText("number").toIntOrNull() })
                page = data.firstText("next_page").toIntOrNull()?.takeIf { it > page } ?: return@buildList
            }
        }.distinct().sorted()
        seasons.chunked(5).flatMap { batch ->
            batch.map { season -> async {
                try {
                    json("$BASE/api/v1/titles/$key/seasons/$season/episodes?perPage=100&page=1")
                        .obj("pagination")?.objects("data").orEmpty().mapNotNull { item ->
                            val number = item.firstText("episode_number").toIntOrNull()?.takeIf { it > 0 }
                                ?: return@mapNotNull null
                            if (item.get("primary_video")?.isJsonNull == true) return@mapNotNull null
                            Episode(MediaId(this@MoflixProvider.id, "$key/$season/$number"), id, season, number,
                                item.string("name").ifBlank { "Folge $number" }, image(item, "poster"),
                                item.string("description"))
                        }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            } }.awaitAll().flatten()
        }
    }

    override suspend fun episodesForSeason(id: MediaId, season: Int): List<Episode> {
        val key = id.value.toIntOrNull()?.takeIf { id.provider == this.id && it > 0 } ?: return emptyList()
        return try {
            json("$BASE/api/v1/titles/$key/seasons/$season/episodes?perPage=100&page=1")
                .obj("pagination")?.objects("data").orEmpty().mapNotNull { item ->
                    val number = item.firstText("episode_number").toIntOrNull()?.takeIf { it > 0 }
                        ?: return@mapNotNull null
                    if (item.get("primary_video")?.isJsonNull == true) return@mapNotNull null
                    Episode(MediaId(this.id, "$key/$season/$number"), id, season, number,
                        item.string("name").ifBlank { "Folge $number" }, image(item, "poster"),
                        item.string("description"))
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    override suspend fun resolve(id: MediaId) = streams(id).firstOrNull()?.url

    override suspend fun streams(id: MediaId): List<ResolvedStream> = resolveStreams(id).streams

    override suspend fun resolveStreams(id: MediaId): StreamResolutionResult {
        if (id.provider != this.id) return StreamResolutionResult(emptyList())
        val parts = id.value.split('/')
        if (parts.size !in setOf(1, 3) || parts.any { it.toIntOrNull()?.let { n -> n < 0 } != false }) {
            return StreamResolutionResult(emptyList())
        }
        val path = if (parts.size == 1) "/api/v1/titles/${parts[0]}"
            else "/api/v1/titles/${parts[0]}/seasons/${parts[1]}/episodes/${parts[2]}"
        val result = json("$BASE$path?load=videos,primaryVideo").obj(if (parts.size == 1) "title" else "episode")
            ?: return StreamResolutionResult(emptyList())
        val videos = result.objects("videos") + listOfNotNull(result.obj("primary_video"))
        return player.sourcesDetailed(videos.mapNotNull { item ->
            val url = webAddress(BASE, item.string("src"))?.takeUnless(::isTrailer) ?: return@mapNotNull null
            Embed(url, item.string("name").ifBlank { URI(url).host }, "$BASE/")
        })
    }

    private suspend fun json(url: String) = JsonParser.parseString(fetch(url, url).body).asJsonObject
    private fun isSeries(item: JsonObject) = item.firstText("is_series") in setOf("true", "1")
    private fun year(item: JsonObject) = item.string("release_date").take(4)
    private fun image(item: JsonObject, key: String) = webAddress(BASE, item.string(key))

    private companion object {
        const val BASE = "https://moflix-stream.xyz"
        val bootstrapPattern = Regex("""bootstrapData\s*=\s*(\{.*?\})\s*;?\s*</script>""", RegexOption.DOT_MATCHES_ALL)
    }
}
