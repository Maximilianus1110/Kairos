package de.kairos.shared.browser

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import de.kairos.tv.KairosBrowserCookies
import java.net.URI

/**
 * Konfiguriert eine für den Nutzer sichtbare WebView, um eine Browser- oder CAPTCHA-Prüfung
 * (z. B. DDoS-Guard, Cloudflare) selbst abzuschließen und danach die regulären Sitzungs-Cookies
 * inklusive User-Agent an KairosBrowserCookies zu übergeben.
 */
object BrowserVerificationHelper {

    @SuppressLint("SetJavaScriptEnabled")
    fun attach(
        webView: WebView,
        targetUrl: String,
        onStatusChanged: (String) -> Unit,
        onVerificationRedirectCompleted: () -> Unit
    ): () -> Boolean {
        val parsedTarget = runCatching { URI(targetUrl.trim()) }.getOrNull()
        val expectedHost = parsedTarget?.host?.lowercase()?.removePrefix("www.")
            ?.takeIf { parsedTarget.scheme.equals("https", ignoreCase = true) && '.' in it }
        if (expectedHost == null) {
            onStatusChanged("Ungültige Prüfungs-URL.")
            return { false }
        }
        val targetPath = parsedTarget.path.orEmpty().lowercase()
        val isRedirectEndpoint = targetPath == "/r" || targetPath.startsWith("/redirect")

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            loadWithOverviewMode = true
            useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }

        val userAgent = webView.settings.userAgentString.orEmpty()
        var completed = false

        fun captureCookiesForExpectedHost(): Boolean {
            cookieManager.flush()
            val rootUrl = "https://$expectedHost/"
            val wwwUrl = "https://www.$expectedHost/"
            val cookies = listOfNotNull(
                cookieManager.getCookie(targetUrl)?.takeIf(String::isNotBlank),
                cookieManager.getCookie(rootUrl)?.takeIf(String::isNotBlank),
                cookieManager.getCookie(wwwUrl)?.takeIf(String::isNotBlank)
            ).distinct().joinToString("; ")
            if (cookies.isBlank()) return false
            KairosBrowserCookies.save(expectedHost, cookies, userAgent)
            return true
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri: Uri = request.url
                if (!uri.scheme.equals("https", ignoreCase = true)) {
                    return true
                }
                val nextHost = uri.host?.lowercase()?.removePrefix("www.").orEmpty()
                if (nextHost.isBlank()) return true

                // Wenn ein Redirect-Link (z. B. serienstream.to/r?t=...) nach bestandener Prüfung
                // auf den Video-Hoster weiterleitet, übernehmen wir die Cookies und schließen sauber.
                if (isRedirectEndpoint && nextHost != expectedHost && !nextHost.endsWith(".$expectedHost") && !isChallengeDomain(nextHost)) {
                    if (!completed) {
                        completed = true
                        captureCookiesForExpectedHost()
                        onStatusChanged("Prüfung bestanden – übernehme Sitzung …")
                        onVerificationRedirectCompleted()
                    }
                    return true
                }

                // Fremde Werbe-Weiterleitungen außerhalb der geprüften Domain & Challenge-Hosts blockieren.
                val allowed = nextHost == expectedHost || nextHost.endsWith(".$expectedHost") || isChallengeDomain(nextHost)
                return !allowed
            }

            override fun onPageFinished(view: WebView, url: String?) {
                cookieManager.flush()
                if (!completed) {
                    val hasCookies = !cookieManager.getCookie("https://$expectedHost/").isNullOrBlank()
                    onStatusChanged(
                        if (hasCookies) {
                            "Seite geladen ($expectedHost). Falls die Prüfung abgeschlossen ist, tippe unten auf „Fertig · Erneut suchen“."
                        } else {
                            "Prüfung auf $expectedHost wird angezeigt …"
                        }
                    )
                }
            }
        }

        onStatusChanged("Lade Sicherheitsprüfung für $expectedHost …")
        webView.loadUrl(targetUrl)

        return {
            captureCookiesForExpectedHost()
        }
    }

    private fun isChallengeDomain(host: String): Boolean {
        val h = host.lowercase()
        return h == "ddos-guard.net" || h.endsWith(".ddos-guard.net") ||
            h == "cloudflare.com" || h.endsWith(".cloudflare.com") ||
            h == "hcaptcha.com" || h.endsWith(".hcaptcha.com") ||
            h == "recaptcha.net" || h.endsWith(".recaptcha.net") ||
            h == "google.com" || h.endsWith(".google.com") ||
            h == "gstatic.com" || h.endsWith(".gstatic.com")
    }
}
