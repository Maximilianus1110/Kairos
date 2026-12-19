package de.kairos.shared

import de.kairos.shared.catalog.IntroDbClient
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PlaybackSegmentKind
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IntroDbClientTest {

    @Test
    fun parsesRecapIntroCreditsAndPreviewIncludingNullBounds() {
        val json = """
            {
              "recap": [
                {"start_ms": null, "end_ms": 22000, "confidence": 0.85}
              ],
              "intro": [
                {"start_ms": 25000, "end_ms": 90000, "confidence": 0.4},
                {"start_ms": 24000, "end_ms": 88000, "confidence": 0.92}
              ],
              "credits": [
                {"start_ms": 2520000, "end_ms": null, "confidence": 0.95}
              ],
              "preview": [
                {"start_ms": 2610000, "end_ms": 2660000, "confidence": 0.78}
              ]
            }
        """.trimIndent()

        val segments = IntroDbClient().parseSegments(json)
        assertEquals(4, segments.size)

        assertEquals(PlaybackSegmentKind.RECAP, segments[0].kind)
        assertEquals(0L, segments[0].startMs)
        assertEquals(22_000L, segments[0].endMs)

        assertEquals(PlaybackSegmentKind.INTRO, segments[1].kind)
        assertEquals(24_000L, segments[1].startMs)
        assertEquals(88_000L, segments[1].endMs)

        assertEquals(PlaybackSegmentKind.CREDITS, segments[2].kind)
        assertEquals(2_520_000L, segments[2].startMs)
        assertNull(segments[2].endMs)

        assertEquals(PlaybackSegmentKind.PREVIEW, segments[3].kind)
        assertEquals(2_610_000L, segments[3].startMs)
        assertEquals(2_660_000L, segments[3].endMs)
    }

    @Test
    fun supportsNullStartForIntroAndNullEndForPreviewWhileRejectingInvalidBounds() {
        val json = """
            {
              "intro": [
                {"start_ms": null, "end_ms": 45000, "confidence": 0.9}
              ],
              "credits": [
                {"start_ms": 0, "end_ms": null, "confidence": 0.99},
                {"start_ms": null, "end_ms": null, "confidence": 0.99}
              ],
              "preview": [
                {"start_ms": 2600000, "end_ms": null, "confidence": 0.8}
              ]
            }
        """.trimIndent()

        val segments = IntroDbClient().parseSegments(json)
        assertEquals(2, segments.size)

        assertEquals(PlaybackSegmentKind.INTRO, segments[0].kind)
        assertEquals(0L, segments[0].startMs)
        assertEquals(45_000L, segments[0].endMs)

        assertEquals(PlaybackSegmentKind.PREVIEW, segments[1].kind)
        assertEquals(2_600_000L, segments[1].startMs)
        assertNull(segments[1].endMs)
    }

    @Test
    fun rejectsIntroWithMissingEndMsAndMalformedJson() {
        val client = IntroDbClient()
        assertTrue(client.parseSegments("not json").isEmpty())
        assertTrue(
            client.parseSegments("""{"intro": [{"start_ms": 1000, "end_ms": null}]}""").isEmpty()
        )
        assertTrue(
            client.parseSegments("""{"recap": [{"start_ms": 5000, "end_ms": 3000}]}""").isEmpty()
        )
    }

    @Test
    fun cachesResultsWithTtlAndDoesNotCacheTransientFailures() = runTest {
        var now = 1_000L
        var calls = 0
        var failNext = false
        val expected = listOf(
            PlaybackSegment("Abspann überspringen", 2_500_000L, null, PlaybackSegmentKind.CREDITS)
        )

        val client = IntroDbClient(
            cacheTtlMs = 30L * 60_000L,
            nowMs = { now },
            networkFetcher = { _, _, _ ->
                calls++
                if (failNext) null else expected
            },
        )

        // Transiente Fehler dürfen nicht im Cache landen
        failNext = true
        assertTrue(client.fetchSegments(70523, 1, 1).isEmpty())
        assertEquals(1, calls)

        // Erfolgreiche Antwort wird gecacht
        failNext = false
        assertEquals(expected, client.fetchSegments(70523, 1, 1))
        assertEquals(2, calls)

        // Innerhalb der 30-Minuten-TTL kein erneuter Aufruf
        now += 15L * 60_000L
        assertEquals(expected, client.fetchSegments(70523, 1, 1))
        assertEquals(2, calls)

        // Nach Ablauf der TTL erfolgt ein frischer Abruf
        now += 16L * 60_000L
        assertEquals(expected, client.fetchSegments(70523, 1, 1))
        assertEquals(3, calls)

        // clearCache erzwingt erneuten Abruf
        client.clearCache()
        assertEquals(expected, client.fetchSegments(70523, 1, 1))
        assertEquals(4, calls)
    }
}
