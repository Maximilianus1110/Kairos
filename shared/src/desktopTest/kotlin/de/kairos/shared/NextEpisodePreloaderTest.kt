package de.kairos.shared

import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.SourceResolutionUpdate
import de.kairos.shared.model.TmdbEpisode
import de.kairos.shared.player.NextEpisodePreloader
import de.kairos.shared.player.NextEpisodeTarget
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PlaybackSegmentKind
import de.kairos.tv.PreloadStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NextEpisodePreloaderTest {

    private fun target(season: Int = 1, episode: Int = 2): NextEpisodeTarget {
        val ep = TmdbEpisode(
            id = season * 100 + episode,
            seasonNumber = season,
            episodeNumber = episode,
            name = "Folge $episode",
        )
        return NextEpisodeTarget(
            episode = ep,
            seasonEpisodes = listOf(ep),
            isSeasonTransition = season > 1,
        )
    }

    private fun source(id: String): ResolvedMediaSource = ResolvedMediaSource(
        id = id,
        providerId = id,
        providerName = "Provider $id",
        hosterLabel = "VOE",
        url = "https://cdn.example/$id.m3u8",
    )

    @Test
    fun marksReadyOnFirstSourceAndDeliversLateBackupSources() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val preloader = NextEpisodePreloader(nowMs = { 10_000L }, ioDispatcher = dispatcher)
        val secondProviderGate = CompletableDeferred<Unit>()
        val s1 = source("p1")
        val s2 = source("p2")
        val introSeg = PlaybackSegment("Intro überspringen", 10_000L, 80_000L, PlaybackSegmentKind.INTRO)
        val nextTarget = target(1, 2)

        preloader.prepare(
            seriesId = 70523,
            target = nextTarget,
            enabledProviderIds = setOf("p1", "p2"),
            scope = this,
            resolveFlow = {
                flow {
                    emit(SourceResolutionUpdate(emptyList(), isLoading = true, checkedProviders = 0, totalProviders = 2))
                    emit(SourceResolutionUpdate(listOf(s1), isLoading = true, checkedProviders = 1, totalProviders = 2))
                    secondProviderGate.await()
                    emit(SourceResolutionUpdate(listOf(s1, s2), isLoading = false, checkedProviders = 2, totalProviders = 2))
                }
            },
            fetchSegments = { listOf(introSeg) },
        )

        val readyState = preloader.state.first { it?.status == PreloadStatus.READY }
        assertNotNull(readyState)
        assertEquals(listOf(s1), readyState.resolvedSources)
        assertTrue(readyState.isStillCollecting)
        assertEquals(listOf(introSeg), readyState.segments)

        // Sofortige Übergabe + Nachlieferung der Backup-Quellen
        val lateUpdates = mutableListOf<List<ResolvedMediaSource>>()
        val handedOff = preloader.consumeOrAttach(
            seriesDetailsId = 70523,
            target = nextTarget,
            onLateSources = { lateUpdates += it },
        )
        assertNotNull(handedOff)
        assertEquals(listOf(s1), handedOff.resolvedSources)

        secondProviderGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, lateUpdates.size)
        assertEquals(listOf(s1, s2), lateUpdates.single())
        assertEquals(PreloadStatus.READY, preloader.state.value?.status)
        assertFalse(preloader.state.value!!.isStillCollecting)
        assertEquals(listOf(s1, s2), preloader.state.value!!.resolvedSources)
    }

    @Test
    fun deduplicatesFreshPreloadAndRePreparesAfterTtlExpiration() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var now = 1_000L
        var resolveStarts = 0
        val preloader = NextEpisodePreloader(
            ttlMs = 12L * 60_000L,
            nowMs = { now },
            ioDispatcher = dispatcher,
        )
        val nextTarget = target(1, 3)
        val s1 = source("p1")

        fun triggerPrepare() {
            preloader.prepare(
                seriesId = 70523,
                target = nextTarget,
                enabledProviderIds = setOf("p1"),
                scope = this,
                resolveFlow = {
                    resolveStarts++
                    flow {
                        emit(SourceResolutionUpdate(listOf(s1), isLoading = false, checkedProviders = 1, totalProviders = 1))
                    }
                },
                fetchSegments = { emptyList() },
            )
        }

        triggerPrepare()
        // Zweiter Aufruf während noch RESOLVING -> dedupliziert
        triggerPrepare()
        advanceUntilIdle()
        assertEquals(1, resolveStarts)

        // Dritter Aufruf innerhalb der TTL -> dedupliziert
        now += 5L * 60_000L
        triggerPrepare()
        advanceUntilIdle()
        assertEquals(1, resolveStarts)
        assertNotNull(preloader.consumeOrAttach(70523, nextTarget))

        // Nach Ablauf der 12-Minuten-TTL gilt der Eintrag als veraltet -> consume liefert null & prepare lädt neu
        now += 8L * 60_000L
        assertNull(preloader.consumeOrAttach(70523, nextTarget))
        assertEquals(PreloadStatus.IDLE, preloader.statusFor(70523, nextTarget))

        triggerPrepare()
        advanceUntilIdle()
        assertEquals(2, resolveStarts)
        assertNotNull(preloader.consumeOrAttach(70523, nextTarget))
    }

    @Test
    fun awaitReadyOrNullAttachesToInFlightResolutionWithoutDuplication() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val preloader = NextEpisodePreloader(nowMs = { 5_000L }, ioDispatcher = dispatcher)
        val gate = CompletableDeferred<Unit>()
        val s1 = source("p1")
        val nextTarget = target(2, 1)

        preloader.prepare(
            seriesId = 70523,
            target = nextTarget,
            enabledProviderIds = setOf("p1"),
            scope = this,
            resolveFlow = {
                flow {
                    emit(SourceResolutionUpdate(emptyList(), isLoading = true, checkedProviders = 0, totalProviders = 1))
                    gate.await()
                    emit(SourceResolutionUpdate(listOf(s1), isLoading = false, checkedProviders = 1, totalProviders = 1))
                }
            },
            fetchSegments = { emptyList() },
        )

        val waiter = async {
            preloader.awaitReadyOrNull(70523, nextTarget)
        }

        gate.complete(Unit)
        advanceUntilIdle()

        val result = waiter.await()
        assertNotNull(result)
        assertEquals(PreloadStatus.READY, result.status)
        assertEquals(listOf(s1), result.resolvedSources)
    }

    @Test
    fun marksFailedOnEmptySourcesAndClearsOnCancel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val preloader = NextEpisodePreloader(nowMs = { 1_000L }, ioDispatcher = dispatcher)
        val nextTarget = target(1, 4)

        preloader.prepare(
            seriesId = 70523,
            target = nextTarget,
            enabledProviderIds = setOf("p1"),
            scope = this,
            resolveFlow = {
                flow {
                    emit(SourceResolutionUpdate(emptyList(), isLoading = true, checkedProviders = 0, totalProviders = 1))
                    emit(SourceResolutionUpdate(emptyList(), isLoading = false, checkedProviders = 1, totalProviders = 1))
                }
            },
            fetchSegments = { emptyList() },
        )
        advanceUntilIdle()

        assertEquals(PreloadStatus.FAILED, preloader.state.value?.status)
        assertFalse(preloader.state.value!!.isStillCollecting)
        assertNull(preloader.consumeOrAttach(70523, nextTarget))
        assertNull(preloader.awaitReadyOrNull(70523, nextTarget))

        // Laufenden Job abbrechen -> Zustand wird vollständig geleert
        val neverCompletes = CompletableDeferred<Unit>()
        preloader.prepare(
            seriesId = 70523,
            target = target(1, 5),
            enabledProviderIds = setOf("p1"),
            scope = this,
            resolveFlow = {
                flow {
                    neverCompletes.await()
                    emit(SourceResolutionUpdate(listOf(source("p1")), isLoading = false, checkedProviders = 1, totalProviders = 1))
                }
            },
            fetchSegments = { emptyList() },
        )
        assertEquals(PreloadStatus.RESOLVING, preloader.state.value?.status)

        preloader.cancel()
        advanceUntilIdle()
        assertNull(preloader.state.value)
    }

    @Test
    fun deliversLateSegmentsEvenAfterStreamResolutionHasCompleted() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val preloader = NextEpisodePreloader(nowMs = { 10_000L }, ioDispatcher = dispatcher)
        val segmentsGate = CompletableDeferred<Unit>()
        val s1 = source("p1")
        val creditsSeg = PlaybackSegment("Abspann überspringen", 2_500_000L, null, PlaybackSegmentKind.CREDITS)
        val nextTarget = target(1, 6)

        preloader.prepare(
            seriesId = 70523,
            target = nextTarget,
            enabledProviderIds = setOf("p1"),
            scope = this,
            resolveFlow = {
                flow {
                    emit(SourceResolutionUpdate(listOf(s1), isLoading = false, checkedProviders = 1, totalProviders = 1))
                }
            },
            fetchSegments = {
                segmentsGate.await()
                listOf(creditsSeg)
            },
        )

        // Warten, bis resolveFlow vollständig beendet ist (isStillCollecting == false),
        // während fetchSegments noch an segmentsGate hängt.
        val readyState = preloader.state.first {
            it?.status == PreloadStatus.READY && !it.isStillCollecting
        }
        assertNotNull(readyState)
        assertTrue(readyState.segments.isEmpty())

        val lateSegments = mutableListOf<List<PlaybackSegment>>()
        val handedOff = preloader.consumeOrAttach(
            seriesDetailsId = 70523,
            target = nextTarget,
            onLateSegments = { lateSegments += it },
        )
        assertNotNull(handedOff)
        assertTrue(handedOff.segments.isEmpty())

        // Jetzt beendet fetchSegments -> onLateSegments muss aufgerufen werden!
        segmentsGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, lateSegments.size)
        assertEquals(listOf(creditsSeg), lateSegments.single())
        assertEquals(listOf(creditsSeg), preloader.state.value?.segments)
    }

    @Test
    fun preservesLateSegmentsListenerAttachedBeforeStreamResolutionCompletes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val preloader = NextEpisodePreloader(nowMs = { 10_000L }, ioDispatcher = dispatcher)
        val streamFinishGate = CompletableDeferred<Unit>()
        val segmentsGate = CompletableDeferred<Unit>()
        val s1 = source("p1")
        val s2 = source("p2")
        val introSeg = PlaybackSegment("Intro überspringen", 15_000L, 90_000L, PlaybackSegmentKind.INTRO)
        val nextTarget = target(1, 7)

        preloader.prepare(
            seriesId = 70523,
            target = nextTarget,
            enabledProviderIds = setOf("p1", "p2"),
            scope = this,
            resolveFlow = {
                flow {
                    emit(SourceResolutionUpdate(listOf(s1), isLoading = true, checkedProviders = 1, totalProviders = 2))
                    streamFinishGate.await()
                    emit(SourceResolutionUpdate(listOf(s1, s2), isLoading = false, checkedProviders = 2, totalProviders = 2))
                }
            },
            fetchSegments = {
                segmentsGate.await()
                listOf(introSeg)
            },
        )

        // Sobald erste Quelle da ist, attach während BEIDE (Streams & Segmente) noch laufen
        preloader.state.first { it?.status == PreloadStatus.READY && it.isStillCollecting }

        val lateSources = mutableListOf<List<ResolvedMediaSource>>()
        val lateSegments = mutableListOf<List<PlaybackSegment>>()
        val handedOff = preloader.consumeOrAttach(
            seriesDetailsId = 70523,
            target = nextTarget,
            onLateSources = { lateSources += it },
            onLateSegments = { lateSegments += it },
        )
        assertNotNull(handedOff)

        // Zuerst endet der Stream-Flow komplett -> attachedKey darf lateSegmentsListener NICHT löschen
        streamFinishGate.complete(Unit)
        preloader.state.first { it != null && !it.isStillCollecting }
        assertEquals(listOf(listOf(s1, s2)), lateSources)

        // Danach endet fetchSegments -> lateSegmentsListener muss noch feuern
        segmentsGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(listOf(introSeg)), lateSegments)
    }
}
