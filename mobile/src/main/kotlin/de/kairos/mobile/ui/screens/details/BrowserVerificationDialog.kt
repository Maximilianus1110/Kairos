package de.kairos.mobile.ui.screens.details

import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.browser.BrowserVerificationHelper

/**
 * Sichtbares In-App-Browser-Fenster, in dem der Nutzer eine Anti-Bot- oder CAPTCHA-Prüfung
 * (z. B. DDoS-Guard, Cloudflare) selbst abschließt. Anschließend übernimmt Kairos die regulären
 * Browser-Cookies für den erneuten Stream-Abruf.
 */
@Composable
fun BrowserVerificationDialog(
    providerLabel: String,
    verificationUrl: String,
    onVerified: () -> Unit,
    onDismiss: () -> Unit
) {
    var statusText by remember { mutableStateOf("Lade Sicherheitsprüfung…") }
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

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = KairosSpacing.Sm, vertical = KairosSpacing.Sm)
                .clip(KairosShapes.Card)
                .background(KairosColors.SurfaceElevated)
                .border(1.dp, KairosColors.Border, KairosShapes.Card)
                .padding(KairosSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Sicherheitsprüfung · $providerLabel",
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
                Text(
                    text = statusText,
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(KairosShapes.Button)
                    .border(1.dp, KairosColors.Border, KairosShapes.Button),
                factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
            ) {
                KairosSecondaryButton(
                    text = "Abbrechen",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                KairosPrimaryButton(
                    text = "Fertig · Erneut suchen",
                    onClick = {
                        captureAction?.invoke()
                        onVerified()
                    },
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }
}
