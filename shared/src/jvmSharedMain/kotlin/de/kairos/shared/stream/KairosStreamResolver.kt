package de.kairos.shared.stream

import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.SourceResolutionUpdate
import de.kairos.tv.ProviderDescriptor
import de.kairos.tv.StreamProvider
import de.kairos.tv.localProviders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Orchestriert alle clientseitigen xStream-Provider parallel und liefert aufgelöste Hoster-Quellen
 * schrittweise als Flow zurück (für Live-Quellenliste im Bottom-Sheet und schnellen Direktstart).
 */
class KairosStreamResolver(
    private val providers: List<StreamProvider> = localProviders()
) {
    fun availableProviders(): List<ProviderDescriptor> =
        providers.map { ProviderDescriptor(it.id, it.name, it.hasSeries) }

    /**
     * Sucht einen Film parallel bei allen aktivierten xStream-Anbietern (DE- + Originaltitel)
     * und löst passende Hoster-Links auf.
     */
    fun resolveMovie(
        title: String,
        originalTitle: String,
        year: String,
        imdbId: String?,
        enabledProviderIds: Set<String>
    ): Flow<SourceResolutionUpdate> = channelFlow {
        val activeProviders = providers.filter { it.id in enabledProviderIds }
        val queries = StreamMatcher.searchQueries(title, originalTitle)
        if (activeProviders.isEmpty() || queries.isEmpty()) {
            send(SourceResolutionUpdate(emptyList(), isLoading = false, checkedProviders = 0, totalProviders = 0))
            return@channelFlow
        }

        send(SourceResolutionUpdate(emptyList(), isLoading = true, checkedProviders = 0, totalProviders = activeProviders.size))

        val lock = Mutex()
        val collected = mutableListOf<ResolvedMediaSource>()
        val failed = mutableListOf<String>()
        var checked = 0

        supervisorScope {
            activeProviders.map { provider ->
                launch {
                    try {
                        val found = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                            val rawCandidates = queries.flatMap { query ->
                                runCatching { provider.search(query) }.getOrDefault(emptyList())
                            }
                            val matched = StreamMatcher.matchMovies(title, originalTitle, year, imdbId, rawCandidates)
                                .take(2)
                            matched.map { movie ->
                                async {
                                    runCatching { provider.streams(movie.id) }.getOrDefault(emptyList())
                                        .mapIndexed { idx, stream ->
                                            ResolvedMediaSource(
                                                id = "${provider.id}:${movie.id.value}:$idx",
                                                providerId = provider.id,
                                                providerName = provider.name,
                                                hosterLabel = stream.label.ifBlank { provider.name },
                                                languageLabel = StreamMatcher.extractLanguageLabel(stream.label),
                                                formatLabel = StreamMatcher.extractFormatLabel(stream.url, stream.mimeType),
                                                url = stream.url,
                                                mimeType = stream.mimeType,
                                                headers = stream.headers
                                            )
                                        }
                                }
                            }.awaitAll().flatten()
                        }
                        lock.withLock {
                            checked++
                            if (found == null) {
                                failed.add(provider.name)
                            } else {
                                collected.addAll(found)
                            }
                            send(
                                SourceResolutionUpdate(
                                    sources = StreamMatcher.rankSources(collected),
                                    isLoading = checked < activeProviders.size,
                                    checkedProviders = checked,
                                    totalProviders = activeProviders.size,
                                    failedProviders = failed.toList()
                                )
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        lock.withLock {
                            checked++
                            failed.add(provider.name)
                            send(
                                SourceResolutionUpdate(
                                    sources = StreamMatcher.rankSources(collected),
                                    isLoading = checked < activeProviders.size,
                                    checkedProviders = checked,
                                    totalProviders = activeProviders.size,
                                    failedProviders = failed.toList()
                                )
                            )
                        }
                    }
                }
            }.forEach { it.join() }
        }

        send(
            SourceResolutionUpdate(
                sources = StreamMatcher.rankSources(collected),
                isLoading = false,
                checkedProviders = activeProviders.size,
                totalProviders = activeProviders.size,
                failedProviders = failed.toList()
            )
        )
    }.flowOn(Dispatchers.IO)

    /**
     * Sucht eine Serienepisode parallel bei allen serienfähigen xStream-Anbietern
     * und löst die Hoster-Links für Staffel/Folge auf.
     */
    fun resolveEpisode(
        seriesTitle: String,
        originalSeriesTitle: String,
        seriesYear: String,
        seriesImdbId: String?,
        seasonNumber: Int,
        episodeNumber: Int,
        enabledProviderIds: Set<String>
    ): Flow<SourceResolutionUpdate> = channelFlow {
        val activeProviders = providers.filter { it.hasSeries && it.id in enabledProviderIds }
        val queries = StreamMatcher.searchQueries(seriesTitle, originalSeriesTitle)
        if (activeProviders.isEmpty() || queries.isEmpty()) {
            send(SourceResolutionUpdate(emptyList(), isLoading = false, checkedProviders = 0, totalProviders = 0))
            return@channelFlow
        }

        send(SourceResolutionUpdate(emptyList(), isLoading = true, checkedProviders = 0, totalProviders = activeProviders.size))

        val lock = Mutex()
        val collected = mutableListOf<ResolvedMediaSource>()
        val failed = mutableListOf<String>()
        var checked = 0

        supervisorScope {
            activeProviders.map { provider ->
                launch {
                    try {
                        val found = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                            val rawSeries = queries.flatMap { query ->
                                runCatching { provider.searchSeries(query) }.getOrDefault(emptyList())
                            }
                            val matchedSeries = StreamMatcher.matchSeries(
                                seriesTitle, originalSeriesTitle, seriesYear, seriesImdbId, rawSeries
                            ).take(2)
                            matchedSeries.map { series ->
                                async {
                                    val episodes = runCatching { provider.episodes(series.id) }.getOrDefault(emptyList())
                                    val target = StreamMatcher.matchEpisode(episodes, seasonNumber, episodeNumber)
                                        ?: return@async emptyList()
                                    runCatching { provider.streams(target.id) }.getOrDefault(emptyList())
                                        .mapIndexed { idx, stream ->
                                            ResolvedMediaSource(
                                                id = "${provider.id}:${target.id.value}:$idx",
                                                providerId = provider.id,
                                                providerName = provider.name,
                                                hosterLabel = stream.label.ifBlank { provider.name },
                                                languageLabel = StreamMatcher.extractLanguageLabel(stream.label),
                                                formatLabel = StreamMatcher.extractFormatLabel(stream.url, stream.mimeType),
                                                url = stream.url,
                                                mimeType = stream.mimeType,
                                                headers = stream.headers
                                            )
                                        }
                                }
                            }.awaitAll().flatten()
                        }
                        lock.withLock {
                            checked++
                            if (found == null) {
                                failed.add(provider.name)
                            } else {
                                collected.addAll(found)
                            }
                            send(
                                SourceResolutionUpdate(
                                    sources = StreamMatcher.rankSources(collected),
                                    isLoading = checked < activeProviders.size,
                                    checkedProviders = checked,
                                    totalProviders = activeProviders.size,
                                    failedProviders = failed.toList()
                                )
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        lock.withLock {
                            checked++
                            failed.add(provider.name)
                            send(
                                SourceResolutionUpdate(
                                    sources = StreamMatcher.rankSources(collected),
                                    isLoading = checked < activeProviders.size,
                                    checkedProviders = checked,
                                    totalProviders = activeProviders.size,
                                    failedProviders = failed.toList()
                                )
                            )
                        }
                    }
                }
            }.forEach { it.join() }
        }

        send(
            SourceResolutionUpdate(
                sources = StreamMatcher.rankSources(collected),
                isLoading = false,
                checkedProviders = activeProviders.size,
                totalProviders = activeProviders.size,
                failedProviders = failed.toList()
            )
        )
    }.flowOn(Dispatchers.IO)

    private companion object {
        const val PROVIDER_TIMEOUT_MS = 14_000L
    }
}
