package de.kairos.shared

import de.kairos.shared.catalog.IntroDbClient
import de.kairos.shared.catalog.TmdbJsonParser
import de.kairos.shared.model.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TmdbJsonParserTest {

    @Test
    fun parsesMovieDetailsWithCastDirectorsTrailerAndFsk() {
        val json = """
            {
              "id": 27205,
              "title": "Inception",
              "original_title": "Inception",
              "overview": "Ein Dieb stiehlt Geheimnisse aus Träumen.",
              "release_date": "2010-07-16",
              "runtime": 148,
              "vote_average": 8.4,
              "poster_path": "/poster.jpg",
              "backdrop_path": "/backdrop.jpg",
              "imdb_id": "tt1375666",
              "genres": [{"id": 28, "name": "Action"}, {"id": 878, "name": "Science Fiction"}],
              "credits": {
                "cast": [{"id": 6193, "name": "Leonardo DiCaprio", "character": "Cobb", "profile_path": "/leo.jpg"}],
                "crew": [{"id": 525, "name": "Christopher Nolan", "job": "Director"}]
              },
              "videos": {
                "results": [{"key": "YoHD9XEInc0", "name": "Offizieller Trailer", "site": "YouTube", "type": "Trailer"}]
              },
              "release_dates": {
                "results": [{"iso_3166_1": "DE", "release_dates": [{"certification": "12"}]}]
              },
              "similar": {
                "results": [{"id": 157336, "title": "Interstellar", "release_date": "2014-11-05", "poster_path": "/inter.jpg"}]
              }
            }
        """.trimIndent()

        val details = TmdbJsonParser.parseDetails(json, MediaKind.MOVIE)
        assertEquals(27205, details.id)
        assertEquals("Inception", details.title)
        assertEquals("2010", details.year)
        assertEquals(148, details.runtimeMinutes)
        assertEquals("FSK 12", details.certification)
        assertEquals("tt1375666", details.imdbId)
        assertEquals(listOf("Christopher Nolan"), details.directors)
        assertEquals(1, details.cast.size)
        assertEquals("Leonardo DiCaprio", details.cast.first().name)
        assertEquals("https://www.youtube.com/watch?v=YoHD9XEInc0", details.trailers.first().watchUrl)
        assertEquals(1, details.similar.size)
        assertEquals("Interstellar", details.similar.first().title)
    }

    @Test
    fun parsesSeasonEpisodesAndIntroSegments() {
        val seasonJson = """
            {
              "episodes": [
                {"id": 100, "season_number": 1, "episode_number": 1, "name": "Pilot", "runtime": 45, "still_path": "/s1e1.jpg"}
              ]
            }
        """.trimIndent()
        val episodes = TmdbJsonParser.parseSeasonEpisodes(seasonJson)
        assertEquals(1, episodes.size)
        assertEquals("Pilot", episodes.first().name)
        assertEquals(45, episodes.first().runtimeMinutes)

        val introJson = """
            {
              "intro": [{"start_ms": 15000, "end_ms": 95000, "confidence": 0.9}],
              "recap": [{"start_ms": 0, "end_ms": 12000, "confidence": 0.8}]
            }
        """.trimIndent()
        val segments = IntroDbClient().parseSegments(introJson)
        assertEquals(2, segments.size)
        assertTrue(segments[0].label.contains("Rückblick"))
        assertTrue(segments[1].label.contains("Intro"))
    }
}
