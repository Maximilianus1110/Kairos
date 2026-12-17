package de.kairos.mobile

import de.kairos.mobile.ui.navigation.KairosRoutes
import de.kairos.mobile.ui.navigation.KairosTab
import de.kairos.mobile.ui.screens.player.formatSpeedBadge
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KairosRoutesTest {

    @Test
    fun hasExactlyFourPrimaryTabsWithDistinctRoutes() {
        assertEquals(4, KairosTab.entries.size)
        assertEquals(4, KairosTab.entries.map { it.route }.distinct().size)
    }

    @Test
    fun buildsDetailsRouteAndParsesMediaKind() {
        assertEquals("details/movie/27205", KairosRoutes.details(MediaKind.MOVIE.routeValue, 27205))
        assertEquals("details/series/1396", KairosRoutes.details(MediaKind.SERIES.routeValue, 1396))
        assertEquals(MediaKind.SERIES, MediaKind.fromRoute("series"))
        assertEquals(MediaKind.MOVIE, MediaKind.fromRoute("movie"))
    }

    @Test
    fun formatsPlaybackSpeedBadgesAndHomeSectionDefaults() {
        assertEquals("1,0×", formatSpeedBadge(1.0f))
        assertEquals("0,95×", formatSpeedBadge(0.95f))
        assertEquals("1,25×", formatSpeedBadge(1.25f))
        assertEquals("2,0×", formatSpeedBadge(2.0f))
        assertTrue(HomeSectionId.CONTINUE_WATCHING !in HomeSectionId.DefaultHidden)
        assertTrue(HomeSectionId.HORROR in HomeSectionId.DefaultHidden)
    }
}
