package de.kairos.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private val artworkCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

private fun loadArtwork(address: String, size: Int): Bitmap? {
    val url = URL(address)
    if (url.protocol != "https") return null
    val cacheKey = "$size:$address"
    artworkCache.get(cacheKey)?.let { return it }
    val connection = url.openConnection() as HttpURLConnection
    connection.connectTimeout = 5_000
    connection.readTimeout = 8_000
    try {
        if (connection.contentType?.startsWith("image/") != true) return null
        val bytes = connection.inputStream.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > 6 * 1024 * 1024) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val edge = maxOf(bounds.outWidth, bounds.outHeight)
        while (edge / sample > size * 2) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also {
            artworkCache.put(cacheKey, it)
        }
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun TvArtwork(address: String?, modifier: Modifier, wide: Boolean = false) {
    val resolved by produceState<Pair<String, Bitmap>?>(null, address, wide) {
        value = null
        if (address != null) {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    loadArtwork(address, if (wide) 1_280 else 360)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            value = bitmap?.let { address to it }
        }
    }
    resolved?.takeIf { it.first == address }?.second?.let {
        Image(it.asImageBitmap(), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    }
}
