package de.kairos.tv

import android.os.Bundle
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.*

private fun loadMovies(url: String): List<Movie> {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 8000
    connection.readTimeout = 12000
    try {
        val posts = JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONArray("posts")
        return (0 until posts.length()).mapNotNull { i ->
            val item = posts.optJSONObject(i) ?: return@mapNotNull null
            val fields = item.optJSONObject("custom_fields") ?: return@mapNotNull null
            Netzkino.movie(item.optString("title"), fields.optJSONArray("Jahr")?.optString(0).orEmpty(),
                fields.optJSONArray("Streaming")?.optString(0).orEmpty(), fields.optBoolean("drm", true))
        }.distinctBy { it.url }
    } finally { connection.disconnect() }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent {
            var playing by remember { mutableStateOf<Movie?>(null) }
            var error by remember { mutableStateOf<String?>(null) }
            Catalog(remember { StreamService(::loadMovies) }, error, { checkUpdate() }, { editUpdateToken() }) { error = null; playing = it }
            playing?.let { movie ->
                BackHandler { playing = null }
                AndroidView(factory = { context ->
                    VideoView(context).apply {
                        setMediaController(MediaController(context))
                        setOnErrorListener { _, _, _ ->
                            error = "Wiedergabe fehlgeschlagen. Anderen Film wählen."
                            playing = null
                            true
                        }
                        setOnCompletionListener { playing = null }
                        setVideoPath(movie.url)
                        requestFocus()
                        start()
                    }
                }, modifier = Modifier.fillMaxSize().background(Color.Black), onReset = null, onRelease = { it.stopPlayback() })
            }
        }
    }
}
