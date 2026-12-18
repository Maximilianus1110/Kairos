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
    private val trailingNoiseRegex = Regex(
        """\b(stream|hd|4k|uhd|1080p|720p|deutsch|german|gerdub|gersub|omu|film|movie|serie|series|online|kostenlos|uncut|extended)\b"""
    )
    private val leadingArticleRegex = Regex("""^(the|der|die|das|ein|eine|le|la|les)\s+""")
    private val partWordRegex = Regex("""\b(part|teil|kapitel|chapter|vol|volume)\b""")

    private val numeralMap = mapOf(
        "ii" to "2", "two" to "2", "zwei" to "2",
        "iii" to "3", "three" to "3", "drei" to "3",
        "iv" to "4", "four" to "4", "vier" to "4",
        "v" to "5", "five" to "5", "fuenf" to "5",
        "vi" to "6", "six" to "6", "sechs" to "6",
        "vii" to "7", "seven" to "7", "sieben" to "7",
        "viii" to "8", "eight" to "8", "acht" to "8",
        "ix" to "9", "nine" to "9", "neun" to "9",
        "x" to "10", "ten" to "10", "zehn" to "10"
    )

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
     * Kanonische Form ohne führenden Artikel, ohne „Part/Teil“ und mit vereinheitlichten Ziffern
     * (z. B. „Dune: Part Two“ -> „dune 2“, „The Matrix“ -> „matrix“).
     */
    fun canonicalKey(raw: String): String {
        val base = normalizeTitle(raw)
            .replace(leadingArticleRegex, "")
            .replace(partWordRegex, " ")
        return base.split(' ')
            .filter(String::isNotBlank)
            .map { token -> numeralMap[token] ?: token }
            .joinToString(" ")
    }

    /**
     * Erzeugt deduplizierte Suchbegriffe aus deutschem und Originaltitel
     * (inkl. kurzem Haupttitel ohne Doppelpunkt-Untertitel, falls vorhanden).
     */
    fun searchQueries(title: String, originalTitle: String): List<String> {
        val primary = listOf(title, originalTitle)
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val mainWithoutSubtitle = primary
            .mapNotNull { t ->
                val head = t.substringBefore(':').substringBefore(" – ").substringBefore(" - ").trim()
                head.takeIf { it.length >= 3 && !it.equals(t, ignoreCase = true) }
            }
        return (primary + mainWithoutSubtitle)
            .distinctBy(::canonicalKey)
            .take(3)
    }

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
        val targets = buildTargets(title, originalTitle)
        val targetYear = yearRegex.find(year)?.value?.toIntOrNull()
        val validImdb = imdbId?.takeIf { it.startsWith("tt") }

        return candidates
            .distinctBy { it.id }
            .mapNotNull { candidate ->
                val score = scoreCandidate(
                    candidateTitle = candidate.title,
                    candidateYear = candidate.year,
                    candidateImdb = candidate.imdb,
                    targets = targets,
                    targetYear = targetYear,
                    targetImdb = validImdb,
                    strictYear = true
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
        val targets = buildTargets(title, originalTitle)
        val targetYear = yearRegex.find(year)?.value?.toIntOrNull()
        val validImdb = imdbId?.takeIf { it.startsWith("tt") }

        return candidates
            .distinctBy { it.id }
            .mapNotNull { candidate ->
                val score = scoreCandidate(
                    candidateTitle = candidate.title,
                    candidateYear = candidate.year,
                    candidateImdb = candidate.imdb,
                    targets = targets,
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
     * Extrahiert nur tatsächlich im Hoster-Label erkennbare Sprach-Hinweise.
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
     * Sortiert aufgelöste Quellen nach Sprachpriorität (Deutsch > OmU > Englisch > Sonstige),
     * Hoster-Priorität (VOE bevorzugt) sowie Format (HLS > MP4/DASH) und markiert die beste Quelle.
     */
    fun rankSources(sources: List<ResolvedMediaSource>): List<ResolvedMediaSource> {
        val deduped = sources.distinctBy { it.url }
        val sorted = deduped.sortedWith(
            compareByDescending<ResolvedMediaSource> { languagePriority(it) }
                .thenByDescending { hosterPriority(it) }
                .thenByDescending { formatPriority(it) }
                .thenBy { it.providerName.lowercase() }
        )
        return sorted.mapIndexed { index, source ->
            source.copy(isPreferred = index == 0)
        }
    }

    private fun buildTargets(title: String, originalTitle: String): List<String> =
        listOf(title, originalTitle)
            .flatMap { raw -> listOf(normalizeTitle(raw), canonicalKey(raw)) }
            .filter(String::isNotBlank)
            .distinct()

    private fun languagePriority(source: ResolvedMediaSource): Int {
        val text = "${source.languageLabel.orEmpty()} ${source.hosterLabel}".lowercase()
        return when {
            "deutsch" in text && "omu" !in text && "sub" !in text -> 4
            "omu" in text || "gersub" in text -> 3
            "englisch" in text || "english" in text -> 2
            else -> 1
        }
    }

    private fun hosterPriority(source: ResolvedMediaSource): Int {
        val label = source.hosterLabel.lowercase()
        val url = source.url.lowercase()
        return when {
            voeHosterRegex.containsMatchIn(label) || "voe-network" in url || "voe." in url -> 3
            listOf("filemoon", "vidmoly", "streamix", "vidara", "firestream", "vidhide", "streamwish")
                .any { it in label } -> 2
            else -> 1
        }
    }

    private fun formatPriority(source: ResolvedMediaSource): Int = when (source.formatLabel) {
        "HLS" -> 3
        "MP4" -> 2
        "DASH" -> 2
        else -> 1
    }

    private val voeHosterRegex = Regex("""\bvoe\b""")

    private fun scoreCandidate(
        candidateTitle: String,
        candidateYear: String,
        candidateImdb: String?,
        targets: List<String>,
        targetYear: Int?,
        targetImdb: String?,
        strictYear: Boolean
    ): Int {
        if (targetImdb != null && candidateImdb != null) {
            return if (candidateImdb.equals(targetImdb, ignoreCase = true)) 100 else 0
        }
        val normalized = normalizeTitle(candidateTitle)
        val canonical = canonicalKey(candidateTitle)
        if (normalized.isBlank() && canonical.isBlank()) return 0

        val candidateYearInt = yearRegex.find(candidateYear)?.value?.toIntOrNull()
        val yearDiff = if (targetYear != null && candidateYearInt != null) {
            kotlin.math.abs(candidateYearInt - targetYear)
        } else {
            null
        }
        // Toleriert bis zu ±2 Jahre (Festival-/US-Start vs. deutscher Kinostart)
        if (strictYear && yearDiff != null && yearDiff > 2) {
            return 0
        }

        val exactMatch = targets.any { it == normalized || it == canonical }
        if (exactMatch) {
            return when (yearDiff) {
                0 -> 95
                null -> 85
                1 -> 78
                else -> 65
            }
        }

        val prefixMatch = targets.any { target ->
            (canonical.startsWith("$target ") || target.startsWith("$canonical ")) &&
                minOf(canonical.length, target.length) >= 2
        }
        if (prefixMatch && (yearDiff == null || yearDiff <= 2)) {
            return if (yearDiff == 0) 70 else 52
        }

        // Token-Überlappung für Titel mit leicht abweichender Wortstellung / Untertitel
        val candTokens = canonical.split(' ').filter(String::isNotBlank).toSet()
        val bestOverlap = targets.maxOfOrNull { target ->
            val targetTokens = target.split(' ').filter(String::isNotBlank).toSet()
            if (targetTokens.isEmpty() || candTokens.isEmpty()) 0.0
            else {
                val common = targetTokens.intersect(candTokens).size
                val union = targetTokens.union(candTokens).size
                common.toDouble() / union.toDouble()
            }
        } ?: 0.0

        if (bestOverlap >= 0.72 && (yearDiff == null || yearDiff <= 2)) {
            return if (yearDiff == 0) 60 else 45
        }

        return 0
    }
}
