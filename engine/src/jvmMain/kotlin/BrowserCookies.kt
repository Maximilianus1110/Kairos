package de.kairos.tv

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Speichert reguläre Browser-Session-Cookies (z. B. nach sichtbarer WebView-Prüfung durch den Nutzer)
 * inklusive des zugehörigen User-Agents je Host, damit OkHttp dieselbe Session für diesen Host nutzt.
 */
data class BrowserSessionSnapshot(
    val cookieHeader: String,
    val userAgent: String
)

object KairosBrowserCookies {
    private val sessions = ConcurrentHashMap<String, BrowserSessionSnapshot>()

    fun save(urlOrHost: String, cookieHeader: String, userAgent: String) {
        val host = normalizeHost(urlOrHost) ?: return
        val cleanCookie = cookieHeader.trim()
        val cleanUa = userAgent.trim().ifBlank { PLAYER_AGENT }
        if (cleanCookie.isBlank()) {
            sessions.remove(host)
            return
        }
        sessions[host] = BrowserSessionSnapshot(cleanCookie, cleanUa)
    }

    fun forHost(host: String): BrowserSessionSnapshot? {
        val normalized = normalizeHost(host) ?: return null
        sessions[normalized]?.let { return it }
        // Subdomain-Fallback (z. B. sub.serienstream.to -> serienstream.to)
        var current = normalized
        while ('.' in current) {
            current = current.substringAfter('.')
            if ('.' !in current) break
            sessions[current]?.let { return it }
        }
        return null
    }

    fun clear(urlOrHost: String? = null) {
        if (urlOrHost == null) {
            sessions.clear()
        } else {
            normalizeHost(urlOrHost)?.let(sessions::remove)
        }
    }

    internal fun mergeCookieHeader(
        sessionCookieHeaders: List<String>,
        browserCookieHeader: String?
    ): String? {
        val ordered = LinkedHashMap<String, String>()
        fun parseInto(raw: String) {
            raw.split(';').forEach { part ->
                val trimmed = part.trim()
                val idx = trimmed.indexOf('=')
                if (idx > 0) {
                    val key = trimmed.substring(0, idx).trim()
                    val value = trimmed.substring(idx + 1).trim()
                    if (key.isNotEmpty()) ordered[key] = value
                }
            }
        }
        sessionCookieHeaders.forEach(::parseInto)
        // Browser-Cookies (nach Nutzer-Prüfung) überschreiben ggf. ältere gleichnamige Einträge
        if (!browserCookieHeader.isNullOrBlank()) parseInto(browserCookieHeader)
        if (ordered.isEmpty()) return null
        return ordered.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    internal fun normalizeHost(urlOrHost: String): String? {
        val trimmed = urlOrHost.trim()
        if (trimmed.isBlank()) return null
        val host = if ("://" in trimmed) {
            runCatching { URI(trimmed).host }.getOrNull()
        } else {
            trimmed.substringBefore('/').substringBefore(':')
        }
        return host?.lowercase()?.removePrefix("www.")?.takeIf { '.' in it }
    }
}

/**
 * Prüft eine Netzwerk-Exception aus der Engine (z. B. HTTP 403/503 bei Suche),
 * ob dahinter eine Login- oder Browser-/CAPTCHA-Prüfung steckt, und liefert Grund + betroffene URL.
 */
fun detectGateFromThrowable(
    error: Throwable,
    supportsAccountLogin: Boolean = false
): Pair<StreamGateReason, String>? {
    val http = error as? SiteHttpException ?: return null
    val gate = detectStreamGate(http.url, http.status, http.body, supportsAccountLogin) ?: return null
    return gate to http.url
}
