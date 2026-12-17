package de.kairos.shared.stream

import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.tv.Episode
import de.kairos.tv.Movie
import de.kairos.tv.Series

/**
 * Reiner KMP-Matcher zur Zuordnung von TMDB-Titeln auf xStream-Suchergebnisse
 * sowie zur transparenten Sortierung aufgelöster Hoster-Quellen.
 */
object StreamMatcher {

    private val yearRegex = Regex("\\b(19|20)\\d{2}\\b")
    private val trailingNoiseRegex = Regex("""\b(stream|hd|deutsch|german|film|movie|serie|online|kostenlos)\b""")

    /**
     * Normalisiert Titel plattformunabhängig für fehlertoleranten Abgleich zwischen TMDB und xStream.
     */
    fun normalizeTitle(raw: String): String {
        val lowered = raw.lowercase()
            .replace("ä", "ae")
            .replace("ö", "oe")
            .replace("ü", "ue")
            .replace("ß", "ss")
            .replace("é", "e")
            .replace("è", "e")
            .replace("ê", "e")
            .replace("á", "a")
            .replace("à", "a")
            .replace("ó", "o")
            .replace("ú", "u")
            .replace("ñ", "n")
            .replace("&", " und ")
        val withoutBrackets = lowered.replace(Regex("""\([^)]*\)|\[[^\]]*]"""), " ")
        val cleaned = withoutBrackets
            .replace(Regex("""[^a-z0-9]+"""), " ")
            .replace(trailingNoiseRegex, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned
    }

    /**
     * Erzeugt deduplizierte Suchbegriffe aus deutschem und Originaltitel.
     */
    fun searchQueries(title: String, originalTitle: String): List<String> =
        listOf(title, originalTitle)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy(::normalizeTitle)

    /**
     * Bewertet und filtert passende Film-Treffer aus allen xStream-Anbietern.
     */
    fun matchMovies(
        title: String,
        originalTitle: String,
        year: String,
        imdbId: String?,
        candidates: List<Movie>
    ): List<Movie> {
        val targetTitles = searchQueries(title, originalTitle).map(::normalizeTitle).filter(String::isNotBlank)
        val targetYear = yearRegex.find(year)?.value?.toIntOrNull()
        val validImdb = imdbId?.takeIf { it.startsWith("tt") }

        return candidates
            .distinctBy { it.id }
            .mapNotNull { candidate ->
                val score = scoreCandidate(
                    candidateTitle = candidate.title,
                    candidateYear = candidate.year,
                    candidateImdb = candidate.imdb,
                    targetTitles = targetTitles,
                    targetYear = targetYear,
                    targetImdb = validImdb
                )
                if (score > 0) candidate to score else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    /**
     * Bewertet und filtert passende Serien-Treffer aus allen xStream-Anbietern.
     */
    fun matchSeries(
        title: String,
        originalTitle: String,
        year: String,
        imdbId: String?,
        candidates: List<Series>
    ): List<Series> {
        val targetTitles = searchQueries(title, originalTitle).map(::normalizeTitle).filter(String::isNotBlank)
        val targetYear = yearRegex.find(year)?.value?.toIntOrNull()
        val validImdb = imdbId?.takeIf { it.startsWith("tt") }

        return candidates
            .distinctBy { it.id }
            .mapNotNull { candidate ->
                val score = scoreCandidate(
                    candidateTitle = candidate.title,
                    candidateYear = candidate.year,
                    candidateImdb = candidate.imdb,
                    targetTitles = targetTitles,
                    targetYear = targetYear,
                    targetImdb = validImdb,
                    strictYear = false
                )
                if (score > 0) candidate to score else null
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    /**
     * Findet die passende Episode anhand von Staffel- und Episodennummer.
     */
    fun matchEpisode(episodes: List<Episode>, season: Int, episodeNumber: Int): Episode? =
        episodes.firstOrNull { it.season == season && it.number == episodeNumber }

    /**
     * Extrahiert nur tatsächlich im Hoster-Label oder in der URL erkennbare Sprach- und Format-Hinweise.
     */
    fun extractLanguageLabel(label: String): String? {
        val low = label.lowercase()
        return when {
            "gersub" in low || "omu" in low || "untertitel" in low -> "OmU / GerSub"
            "deutsch" in low || "german" in low || "gerdub" in low || "(de)" in low -> "Deutsch"
            "englisch" in low || "english" in low || "(en)" in low -> "Englisch"
            else -> null
        }
    }

    fun extractFormatLabel(url: String, mimeType: String?): String? {
        val lowUrl = url.lowercase()
        val lowMime = mimeType?.lowercase().orEmpty()
        return when {
            ".m3u8" in lowUrl || "mpegurl" in lowMime -> "HLS"
            ".mpd" in lowUrl || "dash" in lowMime -> "DASH"
            ".mp4" in lowUrl || "video/mp4" in lowMime -> "MP4"
            else -> null
        }
    }

    /**
     * Sortiert aufgelöste Quellen nach Sprachpriorität (Deutsch > OmU > Englisch > Sonstige)
     * und markiert die beste verfügbare Quelle als empfohlen.
     */
    fun rankSources(sources: List<ResolvedMediaSource>): List<ResolvedMediaSource> {
        val deduped = sources.distinctBy { it.url }
        val sorted = deduped.sortedWith(
            compareByDescending<ResolvedMediaSource> { languagePriority(it) }
                .thenByDescending { formatPriority(it) }
                .thenBy { it.providerName.lowercase() }
        )
        return sorted.mapIndexed { index, source ->
            source.copy(isPreferred = index == 0)
        }
    }

    private fun languagePriority(source: ResolvedMediaSource): Int {
        val text = "${source.languageLabel.orEmpty()} ${source.hosterLabel}".lowercase()
        return when {
            "deutsch" in text && "omu" !in text && "sub" !in text -> 4
            "omu" in text || "gersub" in text -> 3
            "englisch" in text || "english" in text -> 2
            else -> 1
        }
    }

    private fun formatPriority(source: ResolvedMediaSource): Int = when (source.formatLabel) {
        "HLS" -> 3
        "MP4" -> 2
        "DASH" -> 2
        else -> 1
    }

    private fun scoreCandidate(
        candidateTitle: String,
        candidateYear: String,
        candidateImdb: String?,
        targetTitles: List<String>,
        targetYear: Int?,
        targetImdb: String?,
        strictYear: Boolean = true
    ): Int {
        if (targetImdb != null && candidateImdb != null) {
            return if (candidateImdb.equals(targetImdb, ignoreCase = true)) 100 else 0
        }
        val normalizedCandidate = normalizeTitle(candidateTitle)
        if (normalizedCandidate.isBlank()) return 0

        val candidateYearInt = yearRegex.find(candidateYear)?.value?.toIntOrNull()
        val yearMatches = targetYear == null || candidateYearInt == null || candidateYearInt == targetYear
        val yearClose = targetYear != null && candidateYearInt != null &&
            kotlin.math.abs(candidateYearInt - targetYear) <= 1

        if (strictYear && targetYear != null && candidateYearInt != null && !yearClose) {
            return 0
        }

        val exactMatch = targetTitles.any { it == normalizedCandidate }
        if (exactMatch) {
            return when {
                targetYear != null && candidateYearInt == targetYear -> 90
                yearMatches -> 80
                yearClose -> 70
                else -> 50
            }
        }

        val prefixOrContained = targetTitles.any { target ->
            target.length >= 4 && (normalizedCandidate.startsWith("$target ") || target.startsWith("$normalizedCandidate "))
        }
        if (prefixOrContained && (yearMatches || yearClose)) {
            return if (targetYear != null && candidateYearInt == targetYear) 65 else 45
        }

        return 0
    }
}
