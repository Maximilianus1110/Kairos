package de.kairos.mobile

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.kairos.mobile.ui.navigation.KairosAppNavHost
import de.kairos.mobile.ui.theme.KairosTheme
import de.kairos.shared.model.TvSetupLink

/**
 * Einstiegspunkt für Kairos Android Mobile mit Edge-to-Edge, Picture-in-Picture (PiP)
 * und Deep-Link-Unterstützung für die lokale WLAN-Übertragung an Kairos TV.
 */
class MainActivity : ComponentActivity() {

    private lateinit var container: KairosAppContainer
    private var inPipMode by mutableStateOf(false)
    private var playerCurrentlyPlaying by mutableStateOf(false)
    private var pendingTvSetupUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        container = KairosAppContainer(applicationContext)
        handleIncomingIntent(intent)

        setContent {
            KairosTheme {
                KairosAppNavHost(
                    container = container,
                    inPipMode = inPipMode,
                    pendingTvSetupUrl = pendingTvSetupUrl,
                    onDismissTvSetup = { pendingTvSetupUrl = null },
                    onEnterPip = ::triggerPipMode,
                    onPlayerPlayingChanged = { playing ->
                        playerCurrentlyPlaying = playing
                        updateAutoPipParams(playing)
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val url = TvSetupLink.extractTvSetupUrl(intent?.dataString)
        if (url != null) {
            pendingTvSetupUrl = url
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (playerCurrentlyPlaying && container.playback.value != null) {
            triggerPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode = isInPictureInPictureMode
    }

    private fun triggerPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    private fun updateAutoPipParams(playing: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .setAutoEnterEnabled(playing && container.playback.value != null)
                .build()
            runCatching { setPictureInPictureParams(params) }
        }
    }
}
