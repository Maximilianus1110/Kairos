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

// These are the Figtree and Font Awesome Free resources shipped with Arctic Fuse 2.
// The respective font licenses are reproduced in third-party/.
internal val ArcticTypeface = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_bold, FontWeight.Bold),
)
private val awesome = FontFamily(Font(R.font.awesome_solid))

internal enum class TvSymbol(val glyph: String) {
    HOME("\uf015"), MOVIE("\uf008"), SERIES("\uf26c"), SEARCH("\uf002"), BOOKMARK("\uf02e"), SETTINGS("\uf013"),
    PLAY("\uf04b"), PAUSE("\uf04c"), REPLAY("\uf2f9"), REWIND("\uf049"), FORWARD("\uf050"), NEXT("\uf051"),
    EPISODES("\uf03a"), AUDIO("\uf028"), SUBTITLES("\uf20a"), SOURCES("\uf0c5"), MOON("\uf186"),
    CLOSE("\uf00d")
}

@Composable
internal fun ArcticIcon(symbol: TvSymbol, color: Color, modifier: Modifier = Modifier, size: Int = 17) {
    BasicText(symbol.glyph, modifier.clearAndSetSemantics { }, style = TextStyle(color = color, fontSize = size.sp, fontFamily = awesome))
}
