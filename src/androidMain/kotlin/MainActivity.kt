package de.kairos.tv

import android.os.Bundle
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContent {
            var playing by remember { mutableStateOf<String?>(null) }
            var error by remember { mutableStateOf<String?>(null) }
            Catalog(remember { localStreamService() }, error, { checkUpdate() }, { editUpdateToken() }) {
                error = null
                playing = it
            }
            playing?.let { url ->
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
                        setVideoPath(url)
                        requestFocus()
                        start()
                    }
                }, modifier = Modifier.fillMaxSize().background(Color.Black), onReset = null, onRelease = { it.stopPlayback() })
            }
        }
    }
}
