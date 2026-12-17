package de.kairos.tv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncLibraryTest {
    private val movie = LibraryItem("netzkino", "one", "Film")

    @Test
    fun savesResumeAndMarksSeenAtEightyPercent() {
        val afterPause = LocalLibrary().withProgress(movie, 79_999, 100_000, 1, false)
        val paused = assertNotNull(afterPause.progressFor(movie))
        assertEquals(79_999L, paused.positionMs)
        assertFalse(paused.seen)

        val afterFinish = afterPause.withProgress(movie, 80_000, 100_000, 2, false)
        val finished = assertNotNull(afterFinish.progressFor(movie))
        assertTrue(finished.seen)
        assertEquals(80.0, finished.progressPercent)
    }

    @Test
    fun mergesCanonicalResumeWithoutReplacingThePlayableLocalId() {
        val canonical = TraktMediaId(TraktMediaKind.MOVIE, tmdb = 5)
        val local = movie.copy(canonical = canonical)
        val remote = LibraryItem("trakt", "movie/3", "Other title", canonical = canonical.copy(trakt = 3))
        val library = LocalLibrary().withProgress(local, 10_000, 100_000, 1, false)
            .withProgressRecord(LibraryProgress(remote, 0, 0, 2, false, 50.0))
        val merged = assertNotNull(library.progressFor(local))
        assertEquals(1, library.progress.size)
        assertEquals("netzkino", merged.item.provider)
        assertEquals(50_000L, merged.positionFor(100_000))
    }

    @Test
    fun matchesOnlyCompatibleCanonicalEpisodeCoordinates() {
        val localId = TraktMediaId(TraktMediaKind.EPISODE, showTmdb = 123, season = 2, episode = 3)
        val remoteId = localId.copy(tmdb = 456, trakt = 789)
        assertTrue(localId.matches(remoteId))
        assertFalse(localId.matches(remoteId.copy(episode = 4)))
        assertFalse(localId.matches(remoteId.copy(showTmdb = 321)))
        assertFalse(remoteId.matches(remoteId.copy(tmdb = 111)))
    }

    @Test
    fun titleAloneNeverMergesDifferentProvidersAndSeriesAreNotResumeItems() {
        val distinct = movie.copy(provider = "archive")
        val series = movie.copy(mediaType = "series")
        val library = LocalLibrary().withWatchlist(movie, true)
            .withProgress(series, 10_000, 100_000, 1, false)
        assertFalse(library.contains(distinct))
        assertNull(library.progressFor(series))
        assertTrue(library.contains(movie))
    }
}
