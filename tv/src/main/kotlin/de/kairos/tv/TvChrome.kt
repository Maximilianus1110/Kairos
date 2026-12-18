package de.kairos.tv

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import de.kairos.shared.model.HomeSectionId
import de.kairos.shared.model.MediaKind
import de.kairos.shared.model.TmdbItem

// Figtree- und Font-Awesome-Free-Ressourcen (Lizenzen in third-party/).
internal val ArcticTypeface = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_bold, FontWeight.Bold),
)
private val awesome = FontFamily(Font(R.font.awesome_solid))

// Kairos Design System Tokens (DESIGN.md Abschnitt 4)
internal val tvBackground = Color(0xFF070B12)
internal val tvSurface = Color(0xFF101722)
internal val tvPanel = Color(0xFF1A2330)
internal val tvBorder = Color(0xFF293544)
internal val tvPrimary = Color(0xFF329BFF)
internal val tvPrimaryLight = Color(0xFF72D9FF)
internal val tvPrimaryDeep = Color(0xFF2454DB)
internal val tvText = Color(0xFFF5F7FC)
internal val tvMuted = Color(0xFFB4BDCB)
internal val tvSubtle = Color(0xFF8793A5)
internal val tvPlayFill = Color(0xFFF0F3FA)
internal val tvOnPlay = Color(0xFF080C13)
internal val tvSuccess = Color(0xFF43D19E)
internal val tvWarning = Color(0xFFF4BD60)
internal val tvError = Color(0xFFFF6B78)

internal enum class TvSymbol(val glyph: String) {
    HOME("\uf015"),
    MOVIE("\uf008"),
    SERIES("\uf26c"),
    SEARCH("\uf002"),
    BOOKMARK("\uf02e"),
    SETTINGS("\uf013"),
    PLAY("\uf04b"),
    PAUSE("\uf04c"),
    REPLAY("\uf2f9"),
    REWIND("\uf049"),
    FORWARD("\uf050"),
    NEXT("\uf051"),
    EPISODES("\uf03a"),
    AUDIO("\uf028"),
    SUBTITLES("\uf20a"),
    SOURCES("\uf0c5"),
    MOON("\uf186"),
    CLOSE("\uf00d"),
    SPEED("\uf625"),
    STAR("\uf005"),
    CHECK("\uf00c"),
    TRASH("\uf1f8"),
    ARROW_UP("\uf062"),
    ARROW_DOWN("\uf063"),
    SHIELD("\uf3ed"),
    HISTORY("\uf1da"),
    EYE("\uf06e"),
    EYE_SLASH("\uf070"),
    REFRESH("\uf021"),
}

@Composable
internal fun ArcticIcon(
    symbol: TvSymbol,
    color: Color,
    modifier: Modifier = Modifier,
    size: Int = 17
) {
    BasicText(
        text = symbol.glyph,
        modifier = modifier.clearAndSetSemantics { },
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontFamily = awesome
        )
    )
}

internal fun HomeSectionId.tvLabel(): String = when (this) {
    HomeSectionId.CONTINUE_WATCHING -> "Weiterschauen"
    HomeSectionId.RECOMMENDATIONS -> "Vorschläge"
    HomeSectionId.POPULAR_MOVIES -> "Beliebte Filme"
    HomeSectionId.NEW_MOVIES -> "Neu im Kino"
    HomeSectionId.POPULAR_SERIES -> "Beliebte Serien"
    HomeSectionId.ANIME -> "Anime"
    HomeSectionId.DOCS -> "Dokumentationen"
    HomeSectionId.ACTION -> "Action"
    HomeSectionId.SCIFI -> "Sci-Fi"
    HomeSectionId.TOP_RATED_MOVIES -> "Bestbewertete Filme"
    HomeSectionId.TOP_RATED_SERIES -> "Bestbewertete Serien"
    HomeSectionId.COMEDY -> "Komödie"
    HomeSectionId.THRILLER -> "Thriller"
    HomeSectionId.HORROR -> "Horror"
    HomeSectionId.DRAMA -> "Drama"
    HomeSectionId.FAMILY -> "Familie"
}

/**
 * Einheitliches Kachel-Modell für alle TV-Regale (TMDB-Katalog, Weiterschauen, Bibliothek, Suche).
 */
internal data class TvCardItem(
    val key: String,
    val tmdbId: Int?,
    val kind: MediaKind,
    val title: String,
    val originalTitle: String = title,
    val year: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val overview: String = "",
    val voteAverage: Double = 0.0,
    val subtitle: String? = null,
    val progress: Float? = null,
    val seen: Boolean = false,
    val libraryItem: LibraryItem? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val resumeDirect: Boolean = false
)

internal fun TmdbItem.toTvCard(
    progress: Float? = null,
    seen: Boolean = false,
    subtitle: String? = null
): TvCardItem = TvCardItem(
    key = stableKey,
    tmdbId = id,
    kind = kind,
    title = title,
    originalTitle = originalTitle,
    year = year,
    posterUrl = posterUrl,
    backdropUrl = backdropUrl,
    overview = overview,
    voteAverage = voteAverage,
    subtitle = subtitle ?: year.takeIf(String::isNotBlank),
    progress = progress,
    seen = seen,
    libraryItem = toLibraryItem()
)

internal fun formatSpeedLabel(speed: Float): String {
    val rounded = (speed * 100).toInt()
    return when (rounded) {
        50 -> "0,5×"
        75 -> "0,75×"
        95 -> "0,95×"
        100 -> "1,0×"
        125 -> "1,25×"
        150 -> "1,5×"
        175 -> "1,75×"
        200 -> "2,0×"
        else -> String.format(java.util.Locale.GERMAN, "%.2f×", speed)
    }
}
