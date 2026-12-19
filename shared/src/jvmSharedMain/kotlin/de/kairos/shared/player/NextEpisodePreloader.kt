package de.kairos.shared.player

import de.kairos.shared.catalog.IntroDbClient
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.SourceResolutionUpdate
import de.kairos.shared.model.TmdbDetails
import de.kairos.shared.stream.KairosStreamResolver
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PreloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

/**
 * Zustand einer im Hintergrund vorbereiteten Folge (Stream-Quellen und IntroDB-Segmente).
 */
data class PreloadedEpisodeState(
    val key: String,
    val target: NextEpisodeTarget,
    val status: PreloadStatus,
    val resolvedSources: List<ResolvedMediaSource> = emptyList(),
    val segments: List<PlaybackSegment> = emptyList(),
    val resolvedAtMs: Long = 0L,
    val isStillCollecting: Boolean = false,
)

/**
 * Verwaltet die Hintergrundvorbereitung (Stream-Auflösung + TheIntroDB-Segmente) der nächsten Episode.
 *
 * - Dedupliziert laufende oder frische Vorbereitungen für denselben Schlüssel (TTL standardmäßig 12 Min.).
 * - Meldet [PreloadStatus.READY] unmittelbar ab der ersten gefundenen Quelle, sammelt aber im Hintergrund
 *   weiter alle Backup-Quellen der übrigen Anbieter ([PreloadedEpisodeState.isStillCollecting]).
 * - Ermöglicht sofortige Übergabe ([consumeOrAttach]) oder nahtloses Anhängen an eine bereits laufende
 *   Auflösung ([awaitReadyOrNull]) inklusive Nachlieferung später eintreffender Backup-Quellen.
 */
class NextEpisodePreloader(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val lock = Any()
    private val _state = MutableStateFlow<PreloadedEpisodeState?>(null)
    val state: StateFlow<PreloadedEpisodeState?> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var attachedKey: String? = null
    private var segmentsFetchInFlightKey: String? = null
    private var lateSourcesListener: ((List<ResolvedMediaSource>) -> Unit)? = null
    private var lateSegmentsListener: ((List<PlaybackSegment>) -> Unit)? = null

    /**
     * Startet die parallele Vorab-Auflösung von Stream-Quellen und IntroDB-Segmenten für [target].
     */
    fun prepare(
        seriesDetails: TmdbDetails,
        target: NextEpisodeTarget,
        enabledProviderIds: Set<String>,
        resolver: KairosStreamResolver,
        introDb: IntroDbClient,
        scope: CoroutineScope,
    ) {
        if (seriesDetails.id <= 0 || enabledProviderIds.isEmpty()) return
        prepare(
            seriesId = seriesDetails.id,
            target = target,
            enabledProviderIds = enabledProviderIds,
            scope = scope,
            resolveFlow = {
                resolver.resolveEpisode(
                    seriesTitle = seriesDetails.title,
                    originalSeriesTitle = seriesDetails.originalTitle,
                    seriesYear = seriesDetails.year,
                    seriesImdbId = seriesDetails.imdbId,
                    seasonNumber = target.episode.seasonNumber,
                    episodeNumber = target.episode.episodeNumber,
                    enabledProviderIds = enabledProviderIds,
                )
            },
            fetchSegments = {
                introDb.fetchSegments(
                    showTmdbId = seriesDetails.id,
                    season = target.episode.seasonNumber,
                    episode = target.episode.episodeNumber,
                )
            },
        )
    }

    /**
     * Generische Überladung für deterministische Tests oder benutzerdefinierte Quellen-Flows.
     */
    fun prepare(
        seriesId: Int,
        target: NextEpisodeTarget,
        enabledProviderIds: Set<String>,
        scope: CoroutineScope,
        resolveFlow: () -> Flow<SourceResolutionUpdate>,
        fetchSegments: suspend () -> List<PlaybackSegment>,
    ) {
        if (seriesId <= 0) return
        val key = buildKey(
            seriesId = seriesId,
            seasonNumber = target.episode.seasonNumber,
            episodeNumber = target.episode.episodeNumber,
            enabledProviderIds = enabledProviderIds,
        )

        synchronized(lock) {
            val existing = _state.value
            if (existing != null && existing.key == key) {
                val jobActive = activeJob?.isActive == true
                if (existing.status == PreloadStatus.RESOLVING && jobActive) {
                    return
                }
                if (existing.status == PreloadStatus.READY && isFreshLocked(existing)) {
                    return
                }
            }

            activeJob?.cancel()
            activeJob = null
            attachedKey = null
            segmentsFetchInFlightKey = key
            lateSourcesListener = null
            lateSegmentsListener = null

            _state.value = PreloadedEpisodeState(
                key = key,
                target = target,
                status = PreloadStatus.RESOLVING,
                isStillCollecting = true,
            )

            activeJob = scope.launch(ioDispatcher) {
                supervisorScope {
                    launch {
                        var segmentsCallback: ((List<PlaybackSegment>) -> Unit)? = null
                        var resolvedSegments: List<PlaybackSegment> = emptyList()
                        try {
                            resolvedSegments = try {
                                fetchSegments()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                emptyList()
                            }
                            if (resolvedSegments.isNotEmpty()) {
                                synchronized(lock) {
                                    val current = _state.value
                                    if (current != null && current.key == key) {
                                        _state.value = current.copy(segments = resolvedSegments)
                                        if (attachedKey == key) {
                                            segmentsCallback = lateSegmentsListener
                                        }
                                    }
                                }
                            }
                        } finally {
                            synchronized(lock) {
                                if (segmentsFetchInFlightKey == key) {
                                    segmentsFetchInFlightKey = null
                                }
                                if (attachedKey == key) {
                                    lateSegmentsListener = null
                                    if (lateSourcesListener == null) {
                                        attachedKey = null
                                    }
                                }
                            }
                        }
                        segmentsCallback?.invoke(resolvedSegments)
                    }

                    launch {
                        collectStreamUpdates(key, resolveFlow)
                    }
                }
            }
        }
    }

    private suspend fun collectStreamUpdates(
        key: String,
        resolveFlow: () -> Flow<SourceResolutionUpdate>,
    ) {
        try {
            resolveFlow().collect { update ->
                if (update.sources.isNotEmpty()) {
                    var listenerToNotify: ((List<ResolvedMediaSource>) -> Unit)? = null
                    synchronized(lock) {
                        val current = _state.value
                        if (current != null && current.key == key) {
                            val previousSources = current.resolvedSources
                            val resolvedAt = if (current.resolvedAtMs > 0L) current.resolvedAtMs else nowMs()
                            _state.value = current.copy(
                                status = PreloadStatus.READY,
                                resolvedSources = update.sources,
                                resolvedAtMs = resolvedAt,
                                isStillCollecting = update.isLoading,
                            )
                            if (attachedKey == key && update.sources != previousSources) {
                                listenerToNotify = lateSourcesListener
                            }
                        }
                    }
                    listenerToNotify?.invoke(update.sources)
                }
            }

            finishStreamCollectionLocked(key)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            finishStreamCollectionLocked(key)
        }
    }

    private fun finishStreamCollectionLocked(key: String) {
        synchronized(lock) {
            val current = _state.value
            if (current != null && current.key == key) {
                val hasSources = current.resolvedSources.isNotEmpty()
                _state.value = current.copy(
                    status = if (hasSources) PreloadStatus.READY else PreloadStatus.FAILED,
                    isStillCollecting = false,
                )
                if (attachedKey == key) {
                    lateSourcesListener = null
                    if (lateSegmentsListener == null) {
                        attachedKey = null
                    }
                }
            }
        }
    }

    /**
     * Übergibt sofort eine frische, bereits bereite Vorbereitung ([PreloadStatus.READY]) für [target].
     * Läuft die Sammlung weiterer Backup-Provider noch ([PreloadedEpisodeState.isStillCollecting])
     * oder steht der IntroDB-Abruf noch aus, werden [onLateSources] bzw. [onLateSegments] registriert.
     * Gibt `null` zurück, falls kein passender, frischer Zustand bereitliegt.
     */
    fun consumeOrAttach(
        seriesDetailsId: Int,
        target: NextEpisodeTarget,
        onLateSources: (List<ResolvedMediaSource>) -> Unit = {},
        enabledProviderIds: Set<String>? = null,
        onLateSegments: ((List<PlaybackSegment>) -> Unit)? = null,
    ): PreloadedEpisodeState? {
        synchronized(lock) {
            val current = _state.value ?: return null
            if (!matchesTarget(current, seriesDetailsId, target, enabledProviderIds)) return null
            if (current.status != PreloadStatus.READY || !isFreshLocked(current)) return null

            val attachSources = if (current.isStillCollecting) onLateSources else null
            val attachSegments = if (segmentsFetchInFlightKey == current.key) onLateSegments else null
            if (attachSources != null || attachSegments != null) {
                attachedKey = current.key
                lateSourcesListener = attachSources
                lateSegmentsListener = attachSegments
            } else {
                attachedKey = null
                lateSourcesListener = null
                lateSegmentsListener = null
            }
            return current
        }
    }

    /**
     * Wartet auf eine bereits laufende Vorbereitung ([PreloadStatus.RESOLVING]) für [target]
     * oder liefert sofort das fertige Ergebnis ([PreloadStatus.READY]), ohne eine doppelte
     * Netzwerk-Auflösung anzustoßen. Bei `FAILED`, abgelaufener TTL oder fehlendem Treffer
     * wird `null` zurückgegeben.
     */
    suspend fun awaitReadyOrNull(
        seriesDetailsId: Int,
        target: NextEpisodeTarget,
        onLateSources: (List<ResolvedMediaSource>) -> Unit = {},
        enabledProviderIds: Set<String>? = null,
        onLateSegments: ((List<PlaybackSegment>) -> Unit)? = null,
    ): PreloadedEpisodeState? {
        consumeOrAttach(
            seriesDetailsId = seriesDetailsId,
            target = target,
            onLateSources = onLateSources,
            enabledProviderIds = enabledProviderIds,
            onLateSegments = onLateSegments,
        )?.let { return it }

        val matchingKey = synchronized(lock) {
            val current = _state.value ?: return null
            if (!matchesTarget(current, seriesDetailsId, target, enabledProviderIds)) return null
            if (current.status != PreloadStatus.RESOLVING) return null
            if (activeJob?.isActive != true) return null
            current.key
        }

        _state.first { s ->
            s == null || s.key != matchingKey || s.status != PreloadStatus.RESOLVING
        }

        return consumeOrAttach(
            seriesDetailsId = seriesDetailsId,
            target = target,
            onLateSources = onLateSources,
            enabledProviderIds = enabledProviderIds,
            onLateSegments = onLateSegments,
        )
    }

    /**
     * Liefert den aktuellen [PreloadStatus] für ein konkretes [target] (oder [PreloadStatus.IDLE],
     * falls für diese Episode nichts aktiv oder die TTL abgelaufen ist).
     */
    fun statusFor(
        seriesDetailsId: Int,
        target: NextEpisodeTarget,
        enabledProviderIds: Set<String>? = null,
    ): PreloadStatus {
        synchronized(lock) {
            val current = _state.value ?: return PreloadStatus.IDLE
            if (!matchesTarget(current, seriesDetailsId, target, enabledProviderIds)) {
                return PreloadStatus.IDLE
            }
            if (current.status == PreloadStatus.READY && !isFreshLocked(current)) {
                return PreloadStatus.IDLE
            }
            return current.status
        }
    }

    /**
     * Bricht eine laufende Hintergrundvorbereitung ab und leert den Zustand.
     */
    fun cancel() {
        clear()
    }

    /**
     * Bricht laufende Jobs ab, löst registrierte Listener und setzt [state] auf `null` zurück.
     */
    fun clear() {
        synchronized(lock) {
            activeJob?.cancel()
            activeJob = null
            attachedKey = null
            segmentsFetchInFlightKey = null
            lateSourcesListener = null
            lateSegmentsListener = null
            _state.value = null
        }
    }

    private fun isFreshLocked(state: PreloadedEpisodeState): Boolean {
        if (state.resolvedSources.isEmpty()) return false
        if (state.resolvedAtMs <= 0L) return false
        val age = nowMs() - state.resolvedAtMs
        return age < ttlMs
    }

    private fun matchesTarget(
        state: PreloadedEpisodeState,
        seriesDetailsId: Int,
        target: NextEpisodeTarget,
        enabledProviderIds: Set<String>?,
    ): Boolean {
        if (enabledProviderIds != null) {
            val expectedKey = buildKey(
                seriesId = seriesDetailsId,
                seasonNumber = target.episode.seasonNumber,
                episodeNumber = target.episode.episodeNumber,
                enabledProviderIds = enabledProviderIds,
            )
            return state.key == expectedKey
        }
        val prefix = "$seriesDetailsId:${target.episode.seasonNumber}:${target.episode.episodeNumber}:"
        return state.key.startsWith(prefix)
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 12L * 60_000L

        fun buildKey(
            seriesId: Int,
            seasonNumber: Int,
            episodeNumber: Int,
            enabledProviderIds: Set<String>,
        ): String {
            val providers = enabledProviderIds.sorted().joinToString(",")
            return "$seriesId:$seasonNumber:$episodeNumber:$providers"
        }
    }
}
