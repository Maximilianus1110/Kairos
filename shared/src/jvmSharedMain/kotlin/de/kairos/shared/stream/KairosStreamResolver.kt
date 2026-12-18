package de.kairos.shared.stream

import de.kairos.shared.model.FallbackStreamGate
import de.kairos.shared.model.ProviderCheckOutcome
import de.kairos.shared.model.ProviderCheckResult
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.SourceResolutionUpdate
import de.kairos.tv.ProviderDescriptor
import de.kairos.tv.StreamGateReason
import de.kairos.tv.StreamProvider
import de.kairos.tv.StreamResolutionResult
import de.kairos.tv.detectGateFromThrowable
import de.kairos.tv.localProviders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Orchestriert alle clientseitigen xStream-Provider parallel, nutzt getrennte Such-/Resolve-Timeouts,
 * liefert aufgelöste Hoster-Quellen sofort live und protokolliert ehrliche Status-Diagnosen je Anbieter.
 */
class KairosStreamResolver(
    private val providers: List<StreamProvider> = localProviders()
) {
    fun availableProviders(): List<ProviderDescriptor> =
        providers.map { ProviderDescriptor(it.id, it.name, it.hasSeries, it.supportsAccountLogin) }

    /**
     * Sucht einen Film parallel bei allen aktivierten xStream-Anbietern (DE- + Originaltitel parallel)
     * und löst passende Hoster-Links mit Live-Updates auf.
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
        val results = mutableListOf<ProviderCheckResult>()
        var checked = 0

        suspend fun emitSnapshot(done: Boolean = false) {
            val ranked = StreamMatcher.rankSources(collected)
            val failed = results.filter { it.outcome == ProviderCheckOutcome.UNREACHABLE }.map { it.providerName }
            val fallbackGate = if (done && ranked.isEmpty()) buildFallbackGate(results) else null
            send(
                SourceResolutionUpdate(
                    sources = ranked,
                    isLoading = !done && checked < activeProviders.size,
                    checkedProviders = checked,
                    totalProviders = activeProviders.size,
                    failedProviders = failed,
                    providerResults = results.sortedBy { it.outcome.ordinal },
                    fallbackGate = fallbackGate
                )
            )
        }

        supervisorScope {
            activeProviders.map { provider ->
                launch {
                    val outcome = resolveMovieOnProvider(
                        provider = provider,
                        queries = queries,
                        title = title,
                        originalTitle = originalTitle,
                        year = year,
                        imdbId = imdbId
                    ) { partial ->
                        if (partial.isNotEmpty()) {
                            lock.withLock {
                                collected.addAll(partial)
                                emitSnapshot()
                            }
                        }
                    }
                    lock.withLock {
                        checked++
                        results.add(outcome)
                        emitSnapshot()
                    }
                }
            }.forEach { it.join() }
        }

        lock.withLock { emitSnapshot(done = true) }
    }.flowOn(Dispatchers.IO)

    /**
     * Sucht eine Serienepisode parallel bei allen serienfähigen xStream-Anbietern
     * und nutzt `episodesForSeason` für schnelles Staffelladen.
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
        val results = mutableListOf<ProviderCheckResult>()
        var checked = 0

        suspend fun emitSnapshot(done: Boolean = false) {
            val ranked = StreamMatcher.rankSources(collected)
            val failed = results.filter { it.outcome == ProviderCheckOutcome.UNREACHABLE }.map { it.providerName }
            val fallbackGate = if (done && ranked.isEmpty()) buildFallbackGate(results) else null
            send(
                SourceResolutionUpdate(
                    sources = ranked,
                    isLoading = !done && checked < activeProviders.size,
                    checkedProviders = checked,
                    totalProviders = activeProviders.size,
                    failedProviders = failed,
                    providerResults = results.sortedBy { it.outcome.ordinal },
                    fallbackGate = fallbackGate
                )
            )
        }

        supervisorScope {
            activeProviders.map { provider ->
                launch {
                    val outcome = resolveEpisodeOnProvider(
                        provider = provider,
                        queries = queries,
                        seriesTitle = seriesTitle,
                        originalSeriesTitle = originalSeriesTitle,
                        seriesYear = seriesYear,
                        seriesImdbId = seriesImdbId,
                        seasonNumber = seasonNumber,
                        episodeNumber = episodeNumber
                    ) { partial ->
                        if (partial.isNotEmpty()) {
                            lock.withLock {
                                collected.addAll(partial)
                                emitSnapshot()
                            }
                        }
                    }
                    lock.withLock {
                        checked++
                        results.add(outcome)
                        emitSnapshot()
                    }
                }
            }.forEach { it.join() }
        }

        lock.withLock { emitSnapshot(done = true) }
    }.flowOn(Dispatchers.IO)

    private suspend fun resolveMovieOnProvider(
        provider: StreamProvider,
        queries: List<String>,
        title: String,
        originalTitle: String,
        year: String,
        imdbId: String?,
        onStreams: suspend (List<ResolvedMediaSource>) -> Unit
    ): ProviderCheckResult {
        var lastError: Throwable? = null
        var anySucceeded = false
        val rawCandidates = supervisorScope {
            queries.take(2).map { query ->
                async {
                    try {
                        withTimeout(SEARCH_TIMEOUT_MS) { provider.search(query) }
                            .also { anySucceeded = true }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) {
                            lastError = e
                            emptyList()
                        } else {
                            throw e
                        }
                    } catch (e: Exception) {
                        lastError = e
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        if (!anySucceeded && lastError != null) {
            return searchFailureResult(provider, lastError!!)
        }

        val matched = StreamMatcher.matchMovies(title, originalTitle, year, imdbId, rawCandidates).take(2)
        if (matched.isEmpty()) {
            return ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.NO_MATCH,
                supportsAccountLogin = provider.supportsAccountLogin
            )
        }

        var totalStreams = 0
        var detectedGate: StreamGateReason? = null
        var detectedUrl: String? = null
        val blockedHosters = mutableSetOf<String>()
        supervisorScope {
            matched.map { movie ->
                launch {
                    val resolution = try {
                        withTimeout(RESOLVE_TIMEOUT_MS) { provider.resolveStreams(movie.id) }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) StreamResolutionResult(emptyList()) else throw e
                    } catch (_: Exception) {
                        StreamResolutionResult(emptyList())
                    }
                    if (resolution.streams.isEmpty() && resolution.blockedBy != null) {
                        if (detectedGate == null || resolution.blockedBy == StreamGateReason.LOGIN_REQUIRED) {
                            detectedGate = resolution.blockedBy
                            if (resolution.blockedUrl != null) detectedUrl = resolution.blockedUrl
                        } else if (detectedUrl == null && resolution.blockedUrl != null) {
                            detectedUrl = resolution.blockedUrl
                        }
                        blockedHosters.addAll(resolution.blockedHosters)
                    }
                    val mapped = resolution.streams.mapIndexed { idx, stream ->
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
                    if (mapped.isNotEmpty()) {
                        totalStreams += mapped.size
                        onStreams(mapped)
                    }
                }
            }.forEach { it.join() }
        }

        return when {
            totalStreams > 0 -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.FOUND,
                streamCount = totalStreams,
                supportsAccountLogin = provider.supportsAccountLogin
            )
            detectedGate == StreamGateReason.LOGIN_REQUIRED -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.LOGIN_REQUIRED,
                detail = "Login erforderlich",
                blockedHosters = blockedHosters.toList(),
                supportsAccountLogin = provider.supportsAccountLogin,
                blockedUrl = detectedUrl
            )
            detectedGate == StreamGateReason.CAPTCHA_REQUIRED -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.CAPTCHA_REQUIRED,
                detail = "Browser-/CAPTCHA-Prüfung erforderlich",
                blockedHosters = blockedHosters.toList(),
                supportsAccountLogin = provider.supportsAccountLogin,
                blockedUrl = detectedUrl
            )
            else -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.MATCH_NO_STREAMS,
                detail = "${matched.size} Treffer, Hoster nicht auflösbar",
                supportsAccountLogin = provider.supportsAccountLogin
            )
        }
    }

    private suspend fun resolveEpisodeOnProvider(
        provider: StreamProvider,
        queries: List<String>,
        seriesTitle: String,
        originalSeriesTitle: String,
        seriesYear: String,
        seriesImdbId: String?,
        seasonNumber: Int,
        episodeNumber: Int,
        onStreams: suspend (List<ResolvedMediaSource>) -> Unit
    ): ProviderCheckResult {
        var lastError: Throwable? = null
        var anySucceeded = false
        val rawSeries = supervisorScope {
            queries.take(2).map { query ->
                async {
                    try {
                        withTimeout(SEARCH_TIMEOUT_MS) { provider.searchSeries(query) }
                            .also { anySucceeded = true }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) {
                            lastError = e
                            emptyList()
                        } else {
                            throw e
                        }
                    } catch (e: Exception) {
                        lastError = e
                        emptyList()
                    }
                }
            }.awaitAll().flatten()
        }

        if (!anySucceeded && lastError != null) {
            return searchFailureResult(provider, lastError!!)
        }

        val matchedSeries = StreamMatcher.matchSeries(
            seriesTitle, originalSeriesTitle, seriesYear, seriesImdbId, rawSeries
        ).take(2)
        if (matchedSeries.isEmpty()) {
            return ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.NO_MATCH,
                supportsAccountLogin = provider.supportsAccountLogin
            )
        }

        var totalStreams = 0
        var matchedEpisodeCount = 0
        var detectedGate: StreamGateReason? = null
        var detectedUrl: String? = null
        val blockedHosters = mutableSetOf<String>()
        supervisorScope {
            matchedSeries.map { series ->
                launch {
                    val episodes = try {
                        withTimeout(SEARCH_TIMEOUT_MS) { provider.episodesForSeason(series.id, seasonNumber) }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) emptyList() else throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val target = StreamMatcher.matchEpisode(episodes, seasonNumber, episodeNumber) ?: return@launch
                    matchedEpisodeCount++
                    val resolution = try {
                        withTimeout(RESOLVE_TIMEOUT_MS) { provider.resolveStreams(target.id) }
                    } catch (e: CancellationException) {
                        if (e is TimeoutCancellationException) StreamResolutionResult(emptyList()) else throw e
                    } catch (_: Exception) {
                        StreamResolutionResult(emptyList())
                    }
                    if (resolution.streams.isEmpty() && resolution.blockedBy != null) {
                        if (detectedGate == null || resolution.blockedBy == StreamGateReason.LOGIN_REQUIRED) {
                            detectedGate = resolution.blockedBy
                            if (resolution.blockedUrl != null) detectedUrl = resolution.blockedUrl
                        } else if (detectedUrl == null && resolution.blockedUrl != null) {
                            detectedUrl = resolution.blockedUrl
                        }
                        blockedHosters.addAll(resolution.blockedHosters)
                    }
                    val mapped = resolution.streams.mapIndexed { idx, stream ->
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
                    if (mapped.isNotEmpty()) {
                        totalStreams += mapped.size
                        onStreams(mapped)
                    }
                }
            }.forEach { it.join() }
        }

        return when {
            totalStreams > 0 -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.FOUND,
                streamCount = totalStreams,
                supportsAccountLogin = provider.supportsAccountLogin
            )
            detectedGate == StreamGateReason.LOGIN_REQUIRED -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.LOGIN_REQUIRED,
                detail = "Login erforderlich",
                blockedHosters = blockedHosters.toList(),
                supportsAccountLogin = provider.supportsAccountLogin,
                blockedUrl = detectedUrl
            )
            detectedGate == StreamGateReason.CAPTCHA_REQUIRED -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.CAPTCHA_REQUIRED,
                detail = "Browser-/CAPTCHA-Prüfung erforderlich",
                blockedHosters = blockedHosters.toList(),
                supportsAccountLogin = provider.supportsAccountLogin,
                blockedUrl = detectedUrl
            )
            matchedEpisodeCount > 0 -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.MATCH_NO_STREAMS,
                detail = "Episode gefunden, Hoster nicht auflösbar",
                supportsAccountLogin = provider.supportsAccountLogin
            )
            else -> ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = ProviderCheckOutcome.NO_MATCH,
                detail = "Serie gefunden, S${seasonNumber.toString().padStart(2, '0')}E${episodeNumber.toString().padStart(2, '0')} fehlt",
                supportsAccountLogin = provider.supportsAccountLogin
            )
        }
    }

    private fun searchFailureResult(provider: StreamProvider, error: Throwable): ProviderCheckResult {
        val gate = detectGateFromThrowable(error, provider.supportsAccountLogin)
        if (gate != null) {
            val (reason, url) = gate
            return ProviderCheckResult(
                providerId = provider.id,
                providerName = provider.name,
                outcome = if (reason == StreamGateReason.LOGIN_REQUIRED) {
                    ProviderCheckOutcome.LOGIN_REQUIRED
                } else {
                    ProviderCheckOutcome.CAPTCHA_REQUIRED
                },
                detail = if (reason == StreamGateReason.LOGIN_REQUIRED) {
                    "Login erforderlich"
                } else {
                    "Browser-/CAPTCHA-Prüfung erforderlich"
                },
                supportsAccountLogin = provider.supportsAccountLogin,
                blockedUrl = url
            )
        }
        return ProviderCheckResult(
            providerId = provider.id,
            providerName = provider.name,
            outcome = ProviderCheckOutcome.UNREACHABLE,
            detail = classifyError(error),
            supportsAccountLogin = provider.supportsAccountLogin
        )
    }

    private fun buildFallbackGate(results: List<ProviderCheckResult>): FallbackStreamGate? {
        val loginBlocked = results.filter { it.outcome == ProviderCheckOutcome.LOGIN_REQUIRED }
        val captchaBlocked = results.filter { it.outcome == ProviderCheckOutcome.CAPTCHA_REQUIRED }
        val relevant = if (loginBlocked.isNotEmpty()) loginBlocked else captchaBlocked
        if (relevant.isEmpty()) return null
        val reason = if (loginBlocked.isNotEmpty()) StreamGateReason.LOGIN_REQUIRED else StreamGateReason.CAPTCHA_REQUIRED
        // Bevorzuge Anbieter, bei denen bereits konkrete Hoster (Episode gefunden!) blockiert sind, vor Suchseiten-Blocks.
        val preferred = relevant.firstOrNull { it.blockedHosters.isNotEmpty() && !it.blockedUrl.isNullOrBlank() }
            ?: relevant.firstOrNull { !it.blockedUrl.isNullOrBlank() }
        return FallbackStreamGate(
            reason = reason,
            providerIds = relevant.map { it.providerId }.distinct(),
            providerNames = relevant.map { it.providerName }.distinct(),
            hosters = relevant.flatMap { it.blockedHosters }.distinct(),
            supportsAccountLogin = relevant.any { it.supportsAccountLogin },
            verificationUrl = preferred?.blockedUrl
        )
    }

    private fun classifyError(error: Throwable): String {
        val msg = error.message.orEmpty()
        return when {
            error is TimeoutCancellationException || error is SocketTimeoutException -> "Zeitüberschreitung"
            error is UnknownHostException -> "DNS / Domain nicht erreichbar"
            error is IllegalArgumentException -> "DNS-Sperre / lokale IP"
            "HTTP 403" in msg -> "Blockiert (HTTP 403)"
            "HTTP 503" in msg -> "Schutzseite (HTTP 503)"
            "HTTP " in msg -> msg.substringAfter("HTTP ").take(12).let { "HTTP $it" }
            else -> "Nicht erreichbar"
        }
    }

    private companion object {
        const val SEARCH_TIMEOUT_MS = 11_000L
        const val RESOLVE_TIMEOUT_MS = 20_000L
    }
}
