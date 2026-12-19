package de.kairos.tv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackModelsTest {
    @Test
    fun skipIsOnlyShownInsidePlayableSegment() {
        val recap = PlaybackSegment("Recap überspringen", 3_000, 10_000)
        assertNull(findActiveSegment(listOf(recap), 2_999, 90_000))
        assertEquals(recap, findActiveSegment(listOf(recap), 3_000, 90_000))
        assertEquals(recap, findActiveSegment(listOf(recap), 9_999, 0))
        assertNull(findActiveSegment(listOf(recap), 10_000, 90_000))
        assertNull(findActiveSegment(listOf(recap), 3_000, 8_000))
    }

    @Test
    fun findActiveSegmentExcludesCreditsAndUnboundedSegments() {
        val credits = PlaybackSegment("Abspann überspringen", 2_400_000, null, PlaybackSegmentKind.CREDITS)
        val boundedCredits = PlaybackSegment("Abspann überspringen", 2_400_000, 2_500_000, PlaybackSegmentKind.CREDITS)
        val unboundedPreview = PlaybackSegment("Vorschau überspringen", 2_510_000, null, PlaybackSegmentKind.PREVIEW)
        val boundedPreview = PlaybackSegment("Vorschau überspringen", 2_510_000, 2_560_000, PlaybackSegmentKind.PREVIEW)
        val recap = PlaybackSegment("Rückblick überspringen", 0, 25_000, PlaybackSegmentKind.RECAP)

        assertNull(findActiveSegment(listOf(credits), 2_410_000, 2_600_000))
        assertNull(findActiveSegment(listOf(boundedCredits), 2_410_000, 2_600_000))
        assertNull(findActiveSegment(listOf(unboundedPreview), 2_520_000, 2_600_000))
        assertEquals(boundedPreview, findActiveSegment(listOf(boundedPreview), 2_520_000, 2_600_000))
        assertEquals(recap, findActiveSegment(listOf(recap), 10_000))
    }

    @Test
    fun resolveCreditsStartMsChecksKindAndPlausibility() {
        val durationMs = 45L * 60_000L // 2_700_000 ms
        val intro = PlaybackSegment("Intro überspringen", 15_000, 95_000, PlaybackSegmentKind.INTRO)
        val implausiblyEarlyCredits = PlaybackSegment("Abspann", 600_000, null, PlaybackSegmentKind.CREDITS)
        val tooCloseToEndCredits = PlaybackSegment("Abspann", durationMs - 1_000L, null, PlaybackSegmentKind.CREDITS)
        val validCredits = PlaybackSegment("Abspann", 2_580_000, null, PlaybackSegmentKind.CREDITS)

        assertNull(resolveCreditsStartMs(listOf(intro), durationMs))
        assertNull(resolveCreditsStartMs(listOf(implausiblyEarlyCredits), durationMs))
        assertNull(resolveCreditsStartMs(listOf(tooCloseToEndCredits), durationMs))
        assertEquals(2_580_000L, resolveCreditsStartMs(listOf(intro, validCredits), durationMs))
        // Bei unbekannter Dauer (0) wird ein positiver Credits-Start akzeptiert
        assertEquals(600_000L, resolveCreditsStartMs(listOf(implausiblyEarlyCredits), 0L))
    }

    @Test
    fun resolveUpNextTriggerMsPrefersCreditsAndUsesBoundedFallbackWindow() {
        val credits = PlaybackSegment("Abspann", 2_500_000, null, PlaybackSegmentKind.CREDITS)
        val episode45Min = 45L * 60_000L // 2_700_000 ms -> 6% = 162s -> clamped to 60s
        val sitcom22Min = 22L * 60_000L  // 1_320_000 ms -> 6% = 79.2s -> clamped to 60s
        val short10Min = 10L * 60_000L   // 600_000 ms -> 6% = 36s
        val clip6Min = 6L * 60_000L      // 360_000 ms -> 6% = 21.6s -> clamped to 25s
        val clip4Min = 4L * 60_000L      // < 5 Min -> null

        assertEquals(2_500_000L, resolveUpNextTriggerMs(listOf(credits), episode45Min))
        assertEquals(episode45Min - 60_000L, resolveUpNextTriggerMs(emptyList(), episode45Min))
        assertEquals(sitcom22Min - 60_000L, resolveUpNextTriggerMs(emptyList(), sitcom22Min))
        assertEquals(short10Min - 36_000L, resolveUpNextTriggerMs(emptyList(), short10Min))
        assertEquals(clip6Min - 25_000L, resolveUpNextTriggerMs(emptyList(), clip6Min))
        assertNull(resolveUpNextTriggerMs(emptyList(), clip4Min))
        assertNull(resolveUpNextTriggerMs(emptyList(), 0L))
    }

    @Test
    fun shouldStartNextEpisodePreloadEvaluatesAllThreeThresholds() {
        val durationMs = 45L * 60_000L // 2_700_000 ms (70% = 1_890_000 ms)
        val normalTriggerMs = 2_640_000L

        assertFalse(shouldStartNextEpisodePreload(positionMs = 0L, durationMs = 0L, upNextTriggerMs = null))
        assertFalse(shouldStartNextEpisodePreload(positionMs = -1L, durationMs = durationMs, upNextTriggerMs = normalTriggerMs))
        assertFalse(shouldStartNextEpisodePreload(positionMs = 1_000_000L, durationMs = durationMs, upNextTriggerMs = normalTriggerMs))

        // Regel 1: >= 70%
        assertTrue(shouldStartNextEpisodePreload(positionMs = 1_890_000L, durationMs = durationMs, upNextTriggerMs = null))

        // Regel 2: <= 180s vor Ende (z. B. kurzer 5-Min-Clip bei 125s -> 175s Restzeit < 180s, obwohl < 70%)
        val fiveMin = 5L * 60_000L
        assertTrue(shouldStartNextEpisodePreload(positionMs = 125_000L, durationMs = fiveMin, upNextTriggerMs = null))

        // Regel 3: <= 90s vor frühem Credits-Trigger (z. B. 60% = 1_620_000 ms, 80s davor = 1_540_000 ms < 70%)
        val earlyTriggerMs = 1_620_000L
        assertFalse(shouldStartNextEpisodePreload(positionMs = 1_520_000L, durationMs = durationMs, upNextTriggerMs = earlyTriggerMs))
        assertTrue(shouldStartNextEpisodePreload(positionMs = 1_530_000L, durationMs = durationMs, upNextTriggerMs = earlyTriggerMs))
    }

    @Test
    fun fallbackRespectsFailedSourcesAndNewlyAppendedSources() {
        val one = PlaybackSource("one", "Quelle 1", "https://example.test/one")
        val two = PlaybackSource("two", "Quelle 2", "https://example.test/two")
        assertNull(nextPlaybackSource(listOf(one), setOf(one.id)))
        assertEquals(two, nextPlaybackSource(listOf(one, two), setOf(one.id)))
        assertNull(nextPlaybackSource(listOf(one, two), setOf(one.id, two.id)))
    }
}
