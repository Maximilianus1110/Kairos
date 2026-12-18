package de.kairos.tv

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.CookieManager
import java.net.CookiePolicy
import java.util.concurrent.ConcurrentHashMap

/**
 * Benutzer-Zugangsdaten für xStream-Anbieter, die einen optionalen oder erforderlichen Login unterstützen
 * (z. B. Serienstream, AniWorld).
 */
data class ProviderCredentials(
    val email: String,
    val password: String
) {
    val isValid: Boolean get() = email.isNotBlank() && password.isNotBlank()
}

internal data class ProviderLoginSpec(
    val loginUrl: String,
    val emailField: String = "email",
    val passwordField: String = "password",
    val successMarkers: List<String> = listOf("/logout", "abmelden", "mein account", "profil"),
    val failureMarkers: List<String> = listOf(
        "passwort ist falsch",
        "falsche zugangsdaten",
        "ungültig",
        "fehler bei der anmeldung",
        "login fehlgeschlagen",
        "invalid credentials",
        "incorrect password"
    )
)

/**
 * Zentrale In-Memory-Verwaltung für Provider-Zugangsdaten und Cookie-Sessions.
 * Zugangsdaten werden auf Android verschlüsselt über KairosPreferences geladen und hier registriert.
 */
object KairosProviderAccounts {

    private class ProviderSession {
        val mutex = Mutex()
        val cookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)
        @Volatile
        var authenticatedFingerprint: String? = null
    }

    private val credentials = ConcurrentHashMap<String, ProviderCredentials>()
    private val sessions = ConcurrentHashMap<String, ProviderSession>()

    fun setCredentials(providerId: String, creds: ProviderCredentials?) {
        val cleaned = creds?.takeIf { it.isValid }
        if (cleaned == null) {
            credentials.remove(providerId)
        } else {
            credentials[providerId] = cleaned
        }
        // Session-Cookies zurücksetzen, damit der nächste Abruf die neuen/entfernten Daten nutzt.
        sessions.remove(providerId)
    }

    fun getCredentials(providerId: String): ProviderCredentials? = credentials[providerId]

    fun hasCredentials(providerId: String): Boolean = credentials[providerId]?.isValid == true

    fun configuredProviderIds(): Set<String> = credentials.keys.toSet()

    fun clearAll() {
        credentials.clear()
        sessions.clear()
    }

    internal fun cookieManagerFor(providerId: String): CookieManager =
        sessions.computeIfAbsent(providerId) { ProviderSession() }.cookies

    internal suspend fun ensureLoggedIn(
        providerId: String,
        spec: ProviderLoginSpec,
        postForm: suspend (String, String, String, CookieManager) -> SiteResponse = { url, referer, body, jar ->
            requestSite(
                url = url,
                referer = referer,
                form = body,
                cookies = jar,
                allowPostRedirect = true
            )
        },
        getPage: (suspend (String, CookieManager) -> SiteResponse)? = null
    ): Boolean {
        val creds = credentials[providerId]?.takeIf { it.isValid } ?: return false
        val session = sessions.computeIfAbsent(providerId) { ProviderSession() }
        val fingerprint = "${creds.email}\u0000${creds.password}"
        if (session.authenticatedFingerprint == fingerprint) return true

        return session.mutex.withLock {
            if (session.authenticatedFingerprint == fingerprint) return@withLock true
            val csrfToken = fetchCsrfToken(spec.loginUrl, session.cookies, getPage)
            val formBody = buildLoginFormBody(spec, creds, csrfToken)
            val response = postForm(spec.loginUrl, spec.loginUrl, formBody, session.cookies)
            val ok = isLoginSuccessful(response, spec)
            if (ok) {
                session.authenticatedFingerprint = fingerprint
            }
            ok
        }
    }

    /**
     * Prüft Zugangsdaten direkt gegen den Login-Endpunkt des Anbieters und übernimmt bei Erfolg die Session.
     */
    suspend fun verifyLogin(providerId: String, creds: ProviderCredentials): Result<Unit> {
        if (!creds.isValid) {
            return Result.failure(IllegalArgumentException("Bitte E-Mail und Passwort eingeben."))
        }
        val spec = loginSpecFor(providerId)
            ?: return Result.failure(IllegalArgumentException("Anbieter unterstützt keinen Account-Login."))
        return runCatching {
            val tempCookies = CookieManager(null, CookiePolicy.ACCEPT_ALL)
            val csrfToken = fetchCsrfToken(spec.loginUrl, tempCookies)
            val formBody = buildLoginFormBody(spec, creds, csrfToken)
            val response = requestSite(
                url = spec.loginUrl,
                referer = spec.loginUrl,
                form = formBody,
                cookies = tempCookies,
                allowPostRedirect = true
            )
            val gate = detectStreamGate(response.url, 200, response.body, supportsAccountLogin = false)
            if (gate == StreamGateReason.CAPTCHA_REQUIRED) {
                error("Anmeldung durch CAPTCHA oder Bot-Schutz blockiert.")
            }
            if (!isLoginSuccessful(response, spec)) {
                error("Anmeldung abgelehnt. Bitte E-Mail und Passwort prüfen.")
            }
            credentials[providerId] = creds
            val session = ProviderSession().apply {
                authenticatedFingerprint = "${creds.email}\u0000${creds.password}"
            }
            tempCookies.cookieStore.cookies.forEach { cookie ->
                session.cookies.cookieStore.add(null, cookie)
            }
            sessions[providerId] = session
        }
    }

    private suspend fun fetchCsrfToken(
        loginUrl: String,
        jar: CookieManager,
        getPage: (suspend (String, CookieManager) -> SiteResponse)? = null
    ): String? = runCatching {
        val page = if (getPage != null) {
            getPage(loginUrl, jar)
        } else {
            requestSite(url = loginUrl, referer = loginUrl, cookies = jar)
        }
        val doc = page.document()
        doc.selectFirst("input[name=_token]")?.attr("value")?.takeIf(String::isNotBlank)
            ?: doc.selectFirst("meta[name=csrf-token]")?.attr("content")?.takeIf(String::isNotBlank)
    }.getOrNull()

    private fun buildLoginFormBody(
        spec: ProviderLoginSpec,
        creds: ProviderCredentials,
        csrfToken: String?
    ): String = buildList {
        if (!csrfToken.isNullOrBlank()) add("_token=${encode(csrfToken)}")
        add("${encode(spec.emailField)}=${encode(creds.email)}")
        add("${encode(spec.passwordField)}=${encode(creds.password)}")
    }.joinToString("&")

    internal fun isLoginSuccessful(response: SiteResponse, spec: ProviderLoginSpec): Boolean {
        val lowerBody = response.body.lowercase()
        if (spec.failureMarkers.any { it in lowerBody }) return false
        if (spec.successMarkers.any { it in lowerBody }) return true
        // Falls nach POST auf /login auf die Startseite / Account-Seite umgeleitet wurde und kein Login-Formular mehr da ist
        val redirectedAway = !response.url.lowercase().endsWith("/login")
        val hasPasswordField = "type=\"password\"" in lowerBody || "type='password'" in lowerBody
        return redirectedAway && !hasPasswordField
    }
}
