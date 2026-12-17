package de.kairos.tv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
    fun fallbackRespectsFailedSourcesAndNewlyAppendedSources() {
        val one = PlaybackSource("one", "Quelle 1", "https://example.test/one")
        val two = PlaybackSource("two", "Quelle 2", "https://example.test/two")
        assertNull(nextPlaybackSource(listOf(one), setOf(one.id)))
        assertEquals(two, nextPlaybackSource(listOf(one, two), setOf(one.id)))
        assertNull(nextPlaybackSource(listOf(one, two), setOf(one.id, two.id)))
    }
}
