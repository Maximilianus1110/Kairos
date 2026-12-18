package de.kairos.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest

@Composable
internal fun TvArtwork(
    address: String?,
    modifier: Modifier,
    wide: Boolean = false,
    contentDescription: String? = null
) {
    if (address.isNullOrBlank()) {
        Box(
            modifier.background(
                Brush.linearGradient(listOf(tvSurface, tvPanel))
            )
        )
        return
    }
    val context = LocalContext.current
    SubcomposeAsyncImage(
        model = ImageRequest.Builder(context)
            .data(address)
            .crossfade(if (wide) 320 else 220)
            .build(),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        loading = {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(tvSurface, tvPanel)))
            )
        },
        error = {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(tvSurface, tvPanel)))
            )
        }
    )
}
