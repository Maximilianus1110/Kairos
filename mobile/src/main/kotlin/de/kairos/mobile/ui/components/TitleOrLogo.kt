package de.kairos.mobile.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * Zeigt ein transparentes TMDB-ClearLogo mit sanftem Crossfade (300 ms) an und fällt
 * bei fehlender URL, während des Ladens oder bei Ladefehlern nahtlos auf skalierbare
 * Display-Typografie zurück (DESIGN.md Abschnitt 3 & 10).
 */
@Composable
fun MobileTitleOrLogo(
    title: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    maxLogoWidth: Dp = 260.dp,
    maxLogoHeight: Dp = 72.dp,
    textStyle: TextStyle = KairosTextStyles.Hero,
    maxLines: Int = 2,
    textAlign: TextAlign = TextAlign.Start,
    contentAlignment: Alignment = Alignment.BottomStart
) {
    Box(
        modifier = modifier
            .semantics { heading() }
            .animateContentSize(animationSpec = tween(durationMillis = 220)),
        contentAlignment = contentAlignment
    ) {
        if (logoUrl.isNullOrBlank()) {
            TitleFallbackText(
                title = title,
                textStyle = textStyle,
                maxLines = maxLines,
                textAlign = textAlign
            )
        } else {
            val context = LocalContext.current
            val imageRequest = remember(context, logoUrl) {
                ImageRequest.Builder(context)
                    .data(logoUrl)
                    .crossfade(300)
                    .build()
            }
            SubcomposeAsyncImage(
                model = imageRequest,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = contentAlignment,
                loading = {
                    TitleFallbackText(
                        title = title,
                        textStyle = textStyle,
                        maxLines = maxLines,
                        textAlign = textAlign
                    )
                },
                error = {
                    TitleFallbackText(
                        title = title,
                        textStyle = textStyle,
                        maxLines = maxLines,
                        textAlign = textAlign
                    )
                },
                success = { state ->
                    val drawable = state.result.drawable
                    val intrinsicWidth = drawable.intrinsicWidth
                    val intrinsicHeight = drawable.intrinsicHeight
                    val logoModifier = if (intrinsicWidth > 0 && intrinsicHeight > 0) {
                        val ratio = (intrinsicWidth.toFloat() / intrinsicHeight.toFloat()).coerceIn(0.5f, 8f)
                        Modifier
                            .widthIn(max = maxLogoWidth)
                            .heightIn(max = maxLogoHeight)
                            .aspectRatio(ratio)
                    } else {
                        Modifier
                            .widthIn(max = maxLogoWidth)
                            .heightIn(max = maxLogoHeight)
                    }
                    SubcomposeAsyncImageContent(modifier = logoModifier)
                }
            )
        }
    }
}

@Composable
private fun TitleFallbackText(
    title: String,
    textStyle: TextStyle,
    maxLines: Int,
    textAlign: TextAlign
) {
    Text(
        text = title,
        style = textStyle,
        color = if (textStyle.color != Color.Unspecified) textStyle.color else KairosColors.TextPrimary,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = textAlign
    )
}
