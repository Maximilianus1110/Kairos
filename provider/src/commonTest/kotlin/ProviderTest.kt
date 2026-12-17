package de.kairos.tv
import kotlin.test.*

class ProviderTest {
    @Test fun categories() {
        val film = Movie("Test", "", "a")
        val service = StreamService { url ->
            assertTrue(url.contains("/categories/actionkino.json"))
            listOf(film, film)
        }
        assertEquals(listOf(film), service.catalog(Category.ACTION, ""))
    }
    @Test fun germanQuery() {
        assertTrue(Netzkino.searchUrl(" Käse & Öl ").contains("K%C3%A4se%20%26%20%C3%96l"))
    }

    @Test fun directMovie() {
        val movie = Netzkino.movie("Film", "2020", "Verleih A/Film", false)
        assertEquals("https://pmd.netzkino-seite.netzkino.de/Verleih%20A/Film.mp4", movie?.url)
    }

    @Test fun exclusions() {
        for (path in listOf("", "plus/test", "../test")) assertNull(Netzkino.movie("Film", "", path, false))
        assertNull(Netzkino.movie("Film", "", "Film", true))
    }
}
