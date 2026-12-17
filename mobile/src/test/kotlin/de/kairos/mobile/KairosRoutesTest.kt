package de.kairos.mobile

import de.kairos.mobile.ui.navigation.KairosRoutes
import de.kairos.mobile.ui.navigation.KairosTab
import de.kairos.shared.model.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals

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
}
