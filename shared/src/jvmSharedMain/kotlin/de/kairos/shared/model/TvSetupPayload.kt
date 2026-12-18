package de.kairos.shared.model

import com.google.gson.Gson
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

data class TraktTransferCredentials(
    val clientId: String,
    val clientSecret: String = "",
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMs: Long
)

data class ProviderAccountTransfer(
    val providerId: String,
    val email: String,
    val password: String
)

/**
 * Vollständiges Übertragungspaket (Tokens, Trakt, Anbieter-Logins & Einstellungen)
 * für die lokale WLAN-Synchronisation von Kairos Mobile auf Kairos TV.
 */
data class TvSetupTransferPayload(
    val tmdbToken: String? = null,
    val githubToken: String? = null,
    val traktCredentials: TraktTransferCredentials? = null,
    val traktClientId: String? = null,
    val traktClientSecret: String? = null,
    val providerAccounts: List<ProviderAccountTransfer> = emptyList(),
    val updateBranch: String? = null,
    val dnsMode: String? = null,
    val autoPlayNext: Boolean? = null,
    val nightMode: Boolean? = null,
    val playbackSpeed: Float? = null,
    val sourceSelectionMode: String? = null,
    val disabledProviderIds: List<String>? = null
) {
    fun toJson(): String = gson.toJson(this)

    companion object {
        private val gson = Gson()

        fun fromJson(raw: String): TvSetupTransferPayload? =
            runCatching { gson.fromJson(raw, TvSetupTransferPayload::class.java) }.getOrNull()
    }
}

data class TvSetupApiResponse(
    val ok: Boolean,
    val messages: List<String> = emptyList()
) {
    fun toJson(): String = gson.toJson(this)

    companion object {
        private val gson = Gson()

        fun fromJson(raw: String): TvSetupApiResponse? =
            runCatching { gson.fromJson(raw, TvSetupApiResponse::class.java) }.getOrNull()
    }
}

/**
 * Hilfsfunktionen für den QR-Code-Handoff zwischen Browser und Kairos Mobile App
 * inkl. strikter LAN-Validierung, damit Zugangsdaten niemals das lokale WLAN verlassen.
 */
object TvSetupLink {
    private val setupPathRegex = Regex("""^/s/[a-z0-9]{4,16}$""")
    private val privateIpv4Regex = Regex(
        """^(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[0-1])\.\d{1,3}\.\d{1,3})$"""
    )

    fun buildAndroidIntentUrl(tvSetupUrl: String): String {
        val manualFallback = if ("?" in tvSetupUrl) "$tvSetupUrl&manual=1" else "$tvSetupUrl?manual=1"
        val encodedTarget = URLEncoder.encode(tvSetupUrl, "UTF-8")
        val encodedFallback = URLEncoder.encode(manualFallback, "UTF-8")
        return "intent://tv-setup?url=$encodedTarget#Intent;scheme=kairos;package=de.kairos.mobile;S.browser_fallback_url=$encodedFallback;end"
    }

    fun isValidLocalTvSetupUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val host = uri.host ?: return false
        val port = uri.port
        val path = uri.path ?: return false
        return uri.scheme == "http" &&
            port in 1024..65535 &&
            privateIpv4Regex.matches(host) &&
            setupPathRegex.matches(path)
    }

    /**
     * Liest die Ziel-TV-URL entweder direkt (z. B. `http://192.168.1.20:43210/s/abc123`)
     * oder aus einem `kairos://tv-setup?url=...`-Deep-Link aus und validiert sie als lokale LAN-URL.
     */
    fun extractTvSetupUrl(rawInput: String?): String? {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        if (trimmed.startsWith("http://", ignoreCase = true)) {
            val clean = trimmed.substringBefore("?").trimEnd('/')
            return clean.takeIf(::isValidLocalTvSetupUrl)
        }
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals("kairos", ignoreCase = true) || !uri.host.equals("tv-setup", ignoreCase = true)) {
            return null
        }
        val query = uri.rawQuery.orEmpty()
        val urlParam = query.split("&").firstNotNullOfOrNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) return@firstNotNullOfOrNull null
            val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
            if (key == "url") URLDecoder.decode(pair.substring(idx + 1), "UTF-8") else null
        }?.substringBefore("?")?.trimEnd('/') ?: return null
        return urlParam.takeIf(::isValidLocalTvSetupUrl)
    }
}
