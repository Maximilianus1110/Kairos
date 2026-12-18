import de.kairos.shared.stream.StreamMatcher
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.tv.*

// Keep Kotlin generics and nullable numbers out of the Swift-facing API.
object AppleRules {
    fun netzkino(path: String) = Netzkino.streamUrl(MediaId("netzkino", path))
    fun queries(title: String, original: String) = StreamMatcher.searchQueries(title, original).take(2)

    fun matches(title: String, original: String, year: String, imdb: String,
                name: String, date: String, candidateImdb: String, series: Boolean): Boolean {
        val id = MediaId("ios", "candidate")
        val external = candidateImdb.takeIf { it.isNotBlank() }
        return if (series) StreamMatcher.matchSeries(title, original, year, imdb,
            listOf(Series(id, name, date, imdb = external))).isNotEmpty()
        else StreamMatcher.matchMovies(title, original, year, imdb,
            listOf(Movie(id, name, date, imdb = external))).isNotEmpty()
    }

    fun rank(urls: List<String>, names: List<String>, labels: List<String>): List<String> =
        StreamMatcher.rankSources(urls.mapIndexed { i, url ->
            ResolvedMediaSource(url, names[i], names[i], labels[i],
                StreamMatcher.extractLanguageLabel(labels[i]), StreamMatcher.extractFormatLabel(url, null), url)
        }).map { it.url }

    fun seen(position: Long, duration: Long): Boolean =
        LocalLibrary().withProgress(LibraryItem("ios", "item", ""), position, duration, 0, false)
            .progress.firstOrNull()?.seen == true
}
