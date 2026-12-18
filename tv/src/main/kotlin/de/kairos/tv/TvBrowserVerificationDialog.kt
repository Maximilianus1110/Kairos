package de.kairos.tv

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.kairos.shared.browser.BrowserVerificationHelper

/**
 * Sichtbares Browser-Prüfungsfenster für Kairos TV: Der Nutzer schließt eine Anti-Bot-
 * oder CAPTCHA-Prüfung selbst ab; danach übernimmt Kairos die regulären Browser-Cookies.
 */
@Composable
internal fun TvBrowserVerificationDialog(
    providerLabel: String,
    verificationUrl: String,
    onVerified: () -> Unit,
    onDismiss: () -> Unit
) {
    val doneFocus = remember { FocusRequester() }
    var statusText by remember { mutableStateOf("Lade Sicherheitsprüfung …") }
    var captureAction by remember { mutableStateOf<(() -> Boolean)?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.destroy()
                }
            }
            webViewRef = null
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        doneFocus.tryFocus()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.80f))
                .padding(horizontal = 42.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .widthIn(max = 920.dp)
                    .fillMaxWidth(0.92f)
                    .fillMaxHeight(0.90f)
                    .shadow(24.dp, RoundedCornerShape(20.dp), ambientColor = tvPrimary, spotColor = tvPrimaryDeep)
                    .clip(RoundedCornerShape(20.dp))
                    .background(tvSurface)
                    .border(1.dp, tvBorder, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TvLabel("Sicherheitsprüfung · $providerLabel", 24, weight = FontWeight.Bold)
                    TvLabel(statusText, 13, color = tvMuted, lines = 2)
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, tvBorder, RoundedCornerShape(12.dp)),
                    factory = { context ->
                        WebView(context).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isFocusable = true
                            isFocusableInTouchMode = true
                            webViewRef = this
                            captureAction = BrowserVerificationHelper.attach(
                                webView = this,
                                targetUrl = verificationUrl,
                                onStatusChanged = { msg -> statusText = msg },
                                onVerificationRedirectCompleted = { onVerified() }
                            )
                        }
                    }
                )

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvButton(
                        text = "Fertig · Erneut suchen",
                        modifier = Modifier.focusRequester(doneFocus),
                        primary = true,
                        symbol = TvSymbol.REFRESH,
                        onClick = {
                            captureAction?.invoke()
                            onVerified()
                        }
                    )
                    TvButton(
                        text = "Abbrechen",
                        symbol = TvSymbol.CLOSE,
                        onClick = onDismiss
                    )
                }
            }
        }
    }
}
