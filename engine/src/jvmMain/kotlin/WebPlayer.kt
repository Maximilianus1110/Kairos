@file:OptIn(ExperimentalEncodingApi::class)

package de.kairos.tv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.supervisorScope
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.ByteArrayOutputStream
import java.net.CookieManager
import java.net.URI
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal const val PLAYER_AGENT = "Mozilla/5.0 (Android 13; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36"

internal data class SiteResponse(val url: String, val body: String, val type: String = "") {
    fun document(): Document = Jsoup.parse(body, url)
}

internal typealias SiteFetch = suspend (String, String?) -> SiteResponse

internal suspend fun fetchSite(url: String, referer: String? = null): SiteResponse = requestSite(url, referer)

internal suspend fun postSite(url: String, referer: String, body: JsonObject): SiteResponse =
    requestSite(url, referer, body)

internal class PlayerSiteSession {
    private val cookies = CookieManager()

    suspend fun get(url: String, referer: String? = null) = requestSite(url, referer, cookies = cookies)

    suspend fun postForm(url: String, referer: String, body: String, headers: Map<String, String>) =
        requestSite(url, referer, form = body, extraHeaders = headers, cookies = cookies)
}

internal class SiteHttpException(
    val status: Int,
    val url: String,
    val body: String
) : IllegalStateException("HTTP $status")

internal suspend fun requestSite(
    url: String, referer: String?, payload: JsonObject? = null, form: String? = null,
    extraHeaders: Map<String, String> = emptyMap(), cookies: CookieManager? = null,
    allowPostRedirect: Boolean = false
): SiteResponse =
    runInterruptible(Dispatchers.IO) {
        var address = webAddress(url, url) ?: error("Invalid site address")
        var activePayload = payload
        var activeForm = form
        var activeExtraHeaders = extraHeaders
        repeat(12) {
            val uri = URI(address)
            // SSRF-Schutz über den aktiven Resolver (DoH oder System-DNS): niemals lokale/private Netze ansprechen.
            require(KairosNetworkConfig.dns.lookup(uri.host).none {
                it.isLoopbackAddress || it.isAnyLocalAddress ||
                    it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress ||
                    it.hostAddress.startsWith("fc", true) || it.hostAddress.startsWith("fd", true)
            })
            val browserSession = KairosBrowserCookies.forHost(uri.host)
            val reqBuilder = Request.Builder()
                .url(address)
                .header("User-Agent", browserSession?.userAgent ?: PLAYER_AGENT)
                .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.8")
            if (referer != null) reqBuilder.header("Referer", referer)
            val sessionCookieValues = cookies?.get(uri, emptyMap())
                ?.filterKeys { it.equals("Cookie", ignoreCase = true) }
                ?.values?.flatten().orEmpty()
            val mergedCookie = KairosBrowserCookies.mergeCookieHeader(sessionCookieValues, browserSession?.cookieHeader)
            if (!mergedCookie.isNullOrBlank()) {
                reqBuilder.header("Cookie", mergedCookie)
            }
            if (activePayload != null || activeForm != null) {
                val mediaType = (if (activeForm == null) "application/json; charset=utf-8" else "application/x-www-form-urlencoded; charset=UTF-8")
                    .toMediaType()
                reqBuilder.header("Origin", "${uri.scheme}://${uri.host}")
                activeExtraHeaders.forEach { (name, value) -> reqBuilder.header(name, value) }
                reqBuilder.post((activeForm ?: activePayload.toString()).toRequestBody(mediaType))
            }
            KairosNetworkConfig.siteClient.newCall(reqBuilder.build()).execute().use { response ->
                val status = response.code
                cookies?.put(uri, response.headers.toMultimap())
                if (status in setOf(301, 302, 303, 307, 308)) {
                    if (activePayload != null || activeForm != null) {
                        check(allowPostRedirect) { "Unexpected redirect for player API" }
                        activePayload = null
                        activeForm = null
                        activeExtraHeaders = emptyMap()
                    }
                    address = webAddress(address, response.header("Location").orEmpty())
                        ?: error("Invalid redirect")
                } else {
                    if (status !in 200..299) {
                        val errorBody = if (status in setOf(401, 403, 429, 503)) {
                            runCatching {
                                response.body?.byteStream()?.use { input ->
                                    val output = ByteArrayOutputStream()
                                    val buffer = ByteArray(8_192)
                                    while (output.size() < 65_536) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        val toWrite = minOf(count, 65_536 - output.size())
                                        output.write(buffer, 0, toWrite)
                                    }
                                    output.toByteArray().toString(Charsets.UTF_8)
                                }.orEmpty()
                            }.getOrDefault("")
                        } else ""
                        throw SiteHttpException(status, address, errorBody)
                    }
                    val type = response.header("Content-Type").orEmpty().substringBefore(';').lowercase()
                    if (type.startsWith("video/") || "mpegurl" in type || "dash+xml" in type) {
                        return@runInterruptible SiteResponse(address, "", type)
                    }
                    val bytes = response.body?.byteStream()?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(16_384)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= 4_000_000) { "Page exceeds limit" }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: ByteArray(0)
                    return@runInterruptible SiteResponse(address, bytes.toString(Charsets.UTF_8), type)
                }
            }
        }
        error("Too many redirects")
    }

private val allowedHttpsPorts = setOf(-1, 443, 2053, 2083, 2087, 2096, 4443, 8443)

internal fun webAddress(base: String, raw: String): String? {
    val value = raw.trim().replace("&amp;", "&").replace("\\/", "/").replace(" ", "%20")
    if (value.isBlank()) return null
    val uri = runCatching { URI(base).resolve(value) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port !in allowedHttpsPorts ||
        '.' !in host || host.endsWith(".") || host.endsWith(".local") || host.endsWith(".localhost") ||
        host.all { it.isDigit() || it == '.' }) return null
    return uri.toASCIIString()
}

internal data class Embed(val url: String, val label: String, val referer: String)

internal fun detectStreamGate(
    url: String,
    statusCode: Int?,
    body: String,
    supportsAccountLogin: Boolean = false
): StreamGateReason? {
    val lowerUrl = url.lowercase()
    val lowerBody = body.lowercase()
    val path = runCatching { URI(lowerUrl).path.orEmpty() }.getOrDefault("")

    val isLoginPath = path == "/login" || path.endsWith("/login") || path.endsWith("/anmelden") || path.endsWith("/signin")
    val isProtectedLink = "geschützter link" in lowerBody || "geschuetzter link" in lowerBody ||
        "gesch&uuml;tzter link" in lowerBody
    val hasLoginPrompt = statusCode == 401 || isLoginPath || isProtectedLink ||
        "bitte einloggen" in lowerBody || "bitte anmelden" in lowerBody ||
        "login erforderlich" in lowerBody || "account erforderlich" in lowerBody ||
        "nur für registrierte" in lowerBody || "nur fuer registrierte" in lowerBody ||
        "please log in" in lowerBody || "sign in to continue" in lowerBody

    // Echte Anti-Bot-/Challenge-Seiten (Cloudflare, DDoS-Guard, Turnstile, Altcha)
    val hasStrongBotChallenge = "/.well-known/ddos-guard/js-challenge/" in lowerBody ||
        "<title>ddos-guard</title>" in lowerBody ||
        "checking your browser before accessing" in lowerBody ||
        "/cdn-cgi/challenge-platform" in lowerBody ||
        "attention required! | cloudflare" in lowerBody ||
        "<title>just a moment...</title>" in lowerBody ||
        "cf-turnstile" in lowerBody ||
        "challenges.cloudflare.com" in lowerBody ||
        "altcha-widget" in lowerBody ||
        "verify you are human" in lowerBody ||
        "sicherheitsprüfung" in lowerBody ||
        "kein roboter" in lowerBody ||
        (statusCode in setOf(403, 429, 503) && ("ddos-guard" in lowerBody || "just a moment..." in lowerBody))

    // Wenn eine HTTP-200-Seite bereits einen entsperrten Video-Player enthält (z. B. DoodStream/Playmogo),
    // darf ein verstecktes reCAPTCHA im Report-/Footer-Formular keinen Fehlalarm auslösen.
    val isUnlockedPlayerPage = statusCode == 200 && !hasStrongBotChallenge && (
        "/pass_md5/" in lowerBody ||
            "jwplayer" in lowerBody ||
            "video-js" in lowerBody ||
            "videojs(" in lowerBody ||
            "<video" in lowerBody ||
            "plyr" in lowerBody ||
            "clappr" in lowerBody ||
            "hls.js" in lowerBody ||
            "eval(function(p,a,c,k,e," in lowerBody
        )
    if (isUnlockedPlayerPage) return null

    val hasCaptchaWidget = "g-recaptcha" in lowerBody || "recaptcha/api.js" in lowerBody ||
        "h-captcha" in lowerBody || "hcaptcha.com" in lowerBody ||
        captchaTitleRegex.containsMatchIn(lowerBody) ||
        (statusCode in setOf(403, 429, 503) && captchaMarkerRegex.containsMatchIn(lowerBody))

    val hasCaptcha = hasStrongBotChallenge || hasCaptchaWidget

    return when {
        // Bei Serienstream/AniWorld erscheint bei "Geschützter Link" oft ein Login-Hinweis + Gast-CAPTCHA:
        // Wenn der Anbieter Account-Login unterstützt, ist LOGIN_REQUIRED der klarste Hinweis.
        hasLoginPrompt && (supportsAccountLogin || !hasCaptcha) -> StreamGateReason.LOGIN_REQUIRED
        hasCaptcha -> StreamGateReason.CAPTCHA_REQUIRED
        hasLoginPrompt -> StreamGateReason.LOGIN_REQUIRED
        else -> null
    }
}

private val captchaTitleRegex = Regex("""<title>[^<]*captcha[^<]*</title>""")
private val captchaMarkerRegex = Regex("""(?:class|id|name)\s*=\s*["'][^"']*captcha[^"']*["']""")

internal class WebPlayer(
    private val fetch: SiteFetch = ::fetchSite,
    private val post: suspend (String, String, JsonObject) -> SiteResponse = ::postSite
) {
    private data class EmbedOutcome(
        val streams: List<ResolvedStream> = emptyList(),
        val gate: StreamGateReason? = null,
        val hosterLabel: String? = null,
        val blockedUrl: String? = null
    )

    suspend fun sources(embeds: List<Embed>): List<ResolvedStream> =
        sourcesDetailed(embeds).streams

    suspend fun sourcesDetailed(
        embeds: List<Embed>,
        supportsAccountLogin: Boolean = false,
        fetchOverride: SiteFetch? = null
    ): StreamResolutionResult = supervisorScope {
        val activeFetch = fetchOverride ?: fetch
        // Innerhalb jeder Sprachstufe VOE nach vorne ziehen, damit VOE immer im ersten Batch aufgelöst wird.
        val candidates = embeds.distinctBy(Embed::url)
            .sortedWith(compareBy<Embed>({ embedLanguageRank(it) }, { if (isVoeEmbed(it)) 0 else 1 }))
            .take(10)
        val outcomes = candidates.chunked(5).flatMap { batch ->
            batch.map { embed -> async {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                        resolveOutcome(embed, 0, activeFetch, supportsAccountLogin)
                    } ?: EmbedOutcome()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: SiteHttpException) {
                    val gate = detectStreamGate(e.url, e.status, e.body, supportsAccountLogin)
                    EmbedOutcome(
                        gate = gate,
                        hosterLabel = embed.label.takeIf { gate != null },
                        blockedUrl = e.url.takeIf { gate != null }
                    )
                } catch (_: Exception) {
                    EmbedOutcome()
                }
            } }.awaitAll()
        }
        val resolved = outcomes.flatMap { it.streams }.distinctBy(ResolvedStream::url)
        // Nur wenn KEIN abspielbarer Stream gefunden wurde, wird ein Login-/CAPTCHA-Hindernis gemeldet.
        if (resolved.isNotEmpty()) {
            return@supervisorScope StreamResolutionResult(streams = resolved)
        }
        val gated = outcomes.filter { it.gate != null }
        if (gated.isEmpty()) {
            return@supervisorScope StreamResolutionResult(streams = emptyList())
        }
        val primaryGate = if (gated.any { it.gate == StreamGateReason.LOGIN_REQUIRED }) {
            StreamGateReason.LOGIN_REQUIRED
        } else {
            StreamGateReason.CAPTCHA_REQUIRED
        }
        val matching = gated.filter { it.gate == primaryGate }
        val hosters = matching.mapNotNull { it.hosterLabel?.takeIf(String::isNotBlank) }.distinct()
        val blockedUrl = matching.firstNotNullOfOrNull { it.blockedUrl }
        StreamResolutionResult(
            streams = emptyList(),
            blockedBy = primaryGate,
            blockedHosters = hosters,
            blockedUrl = blockedUrl
        )
    }

    private suspend fun resolveOutcome(
        embed: Embed,
        depth: Int,
        activeFetch: SiteFetch,
        supportsAccountLogin: Boolean,
        visited: Set<String> = emptySet()
    ): EmbedOutcome {
        val url = webAddress(embed.referer, embed.url) ?: return EmbedOutcome()
        if (url in visited || isPlaceholder(url)) return EmbedOutcome()
        if (format(url) != null) return EmbedOutcome(listOf(link(url, embed.label, embed.referer)))
        val streamix = streamixStream(url, embed.label)
        if (streamix != null) return EmbedOutcome(listOf(streamix))
        val response = activeFetch(url, embed.referer)
        if (isPlaceholder(response.url)) return EmbedOutcome()
        val nextVisited = visited + url + response.url
        if (response.type.startsWith("video/") || "mpegurl" in response.type || "dash+xml" in response.type) {
            val mime = when {
                "mpegurl" in response.type -> "application/x-mpegURL"
                "dash+xml" in response.type -> "application/dash+xml"
                else -> response.type
            }
            return EmbedOutcome(listOf(link(response.url, embed.label, embed.referer, mime)))
        }
        if (response.body.trimStart().startsWith("#EXTM3U")) {
            return EmbedOutcome(listOf(link(response.url, embed.label, embed.referer, "application/x-mpegURL")))
        }

        val markup = response.document()
        if (depth < 2 && isCatalogEmbed(response.url)) {
            val nestedOutcomes = catalogEmbeds(response, post = post).take(6).map {
                try { resolveOutcome(it, depth + 1, activeFetch, supportsAccountLogin, nextVisited) }
                catch (e: CancellationException) { throw e }
                catch (e: SiteHttpException) {
                    val gate = detectStreamGate(e.url, e.status, e.body, supportsAccountLogin)
                    EmbedOutcome(
                        gate = gate,
                        hosterLabel = it.label.takeIf { gate != null },
                        blockedUrl = e.url.takeIf { gate != null }
                    )
                }
                catch (_: Exception) { EmbedOutcome() }
            }
            val streams = nestedOutcomes.flatMap { it.streams }
            if (streams.isNotEmpty()) return EmbedOutcome(streams)
            val gated = nestedOutcomes.firstOrNull { it.gate != null }
            return EmbedOutcome(
                gate = gated?.gate,
                hosterLabel = embed.label.takeIf { gated != null },
                blockedUrl = gated?.blockedUrl
            )
        }
        val redirected = streamixStream(response.url, embed.label)
        if (redirected != null) return EmbedOutcome(listOf(redirected))
        val firestream = firestreamStream(response.url, embed.label, markup)
        if (firestream != null) return EmbedOutcome(listOf(firestream))
        val rawScript = markup.select("script:not([src])").joinToString("\n") { it.data() }
        val unpacked = unpackPacker(rawScript)
        val script = if (unpacked.isNotBlank()) "$rawScript\n$unpacked" else rawScript
        // VOE vor generischen Skript-Mustern auflösen, da VOE-Seiten Decoy-/Köder-URLs enthalten können.
        val voe = voeStreams(response.url, embed.label, markup, script, activeFetch)
        if (voe.isNotEmpty()) return EmbedOutcome(voe)
        val dood = doodstreamStream(response.url, embed.label, script, activeFetch)
        if (dood != null) return EmbedOutcome(listOf(dood))
        val media = markup.select("video[src], video source[src], video[data-src], video source[data-src]")
            .map { it.attr("src").ifBlank { it.attr("data-src") } }
        val discovered = media + sourceFields(script) + encodedSources(script) + streamtapeUrl(script).orEmpty()
        val links = discovered.mapNotNull { item ->
            webAddress(response.url, item)?.takeUnless { it == response.url }
        }.filter { !isPlaceholder(it) && (format(it) != null || "/get_video?" in it) }
            .distinct().map { item -> link(item, embed.label, response.url) }
        if (links.isNotEmpty()) return EmbedOutcome(links)

        val pageGate = detectStreamGate(response.url, 200, response.body, supportsAccountLogin)
        if (depth >= 5) {
            return EmbedOutcome(
                gate = pageGate,
                hosterLabel = embed.label.takeIf { pageGate != null },
                blockedUrl = response.url.takeIf { pageGate != null }
            )
        }

        val metaRefresh = markup.select("meta[http-equiv]")
            .filter { it.attr("http-equiv").equals("refresh", ignoreCase = true) }
            .mapNotNull { metaRefreshUrl.find(it.attr("content"))?.groupValues?.get(1) }
        val nested = markup.select(
            "iframe[allowfullscreen][src], iframe[data-src], iframe[src*=/e/], iframe[src*=/embed/], #player-embed iframe[src]"
        ).map { it.attr("data-src").ifBlank { it.attr("src") } } +
            listOfNotNull(playerRedirect.find(script)?.groupValues?.get(1)) +
            metaRefresh
        val frames = nested.mapNotNull { webAddress(response.url, it) }
            .filter { it !in nextVisited && !isTrailer(it) && "/ad" !in URI(it).path }
            .distinct().take(2)
        if (frames.isEmpty()) {
            return EmbedOutcome(
                gate = pageGate,
                hosterLabel = embed.label.takeIf { pageGate != null },
                blockedUrl = response.url.takeIf { pageGate != null }
            )
        }
        val childOutcomes = frames.map {
            try { resolveOutcome(Embed(it, embed.label, response.url), depth + 1, activeFetch, supportsAccountLogin, nextVisited) }
            catch (e: CancellationException) { throw e }
            catch (e: SiteHttpException) {
                val gate = detectStreamGate(e.url, e.status, e.body, supportsAccountLogin)
                EmbedOutcome(
                    gate = gate,
                    hosterLabel = embed.label.takeIf { gate != null },
                    blockedUrl = e.url.takeIf { gate != null }
                )
            }
            catch (_: Exception) { EmbedOutcome() }
        }
        val childStreams = childOutcomes.flatMap { it.streams }
        if (childStreams.isNotEmpty()) return EmbedOutcome(childStreams)
        val childGated = childOutcomes.firstOrNull { it.gate != null }
        val finalGate = childGated?.gate ?: pageGate
        return EmbedOutcome(
            gate = finalGate,
            hosterLabel = embed.label.takeIf { finalGate != null },
            blockedUrl = childGated?.blockedUrl ?: response.url.takeIf { finalGate != null }
        )
    }

    // Public player APIs from the Streamix, FireStream, and DoodStream ResolveURL adapters (GPLv3).
    private suspend fun doodstreamStream(
        baseUrl: String,
        label: String,
        script: String,
        activeFetch: SiteFetch
    ): ResolvedStream? {
        val passPath = doodPassMd5.find(script)?.groupValues?.get(1) ?: return null
        val uri = runCatching { URI(baseUrl) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val origin = "https://$host"
        val passUrl = webAddress(origin, passPath) ?: return null
        val token = doodToken.find(script)?.groupValues?.get(1)
            ?: passPath.trimEnd('/').substringAfterLast('/').takeIf(String::isNotBlank)
            ?: return null
        val prefix = try {
            activeFetch(passUrl, "$origin/").body.trim()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val validPrefix = webAddress(origin, prefix) ?: return null
        val suffix = buildString(10) {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
            val rng = java.security.SecureRandom()
            repeat(10) { append(alphabet[rng.nextInt(alphabet.length)]) }
        }
        val finalUrl = "$validPrefix$suffix?token=$token&expiry=${System.currentTimeMillis()}"
        return link(finalUrl, label, "$origin/", mime = "video/mp4")
    }

    private suspend fun streamixStream(url: String, label: String): ResolvedStream? {
        val uri = URI(url)
        val host = uri.host.lowercase()
        if (host !in streamixHosts) return null
        val id = playerId.matchEntire(uri.path)?.groupValues?.get(1) ?: return null
        val origin = "https://$host"
        val body = JsonObject().apply {
            addProperty("filecode", id)
            addProperty("device", "web")
        }
        return try {
            apiSource("$origin/api/stream", origin, body, "streaming_url", label)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun firestreamStream(url: String, label: String, doc: Document): ResolvedStream? {
        val uri = URI(url)
        val host = uri.host.lowercase()
        if (host !in firestreamHosts) return null
        val id = playerId.matchEntire(uri.path)?.groupValues?.get(1) ?: return null
        val blob = doc.getElementById("token-blob")?.data()?.ifBlank { doc.getElementById("token-blob")?.text().orEmpty() }
            ?.takeIf { it.isNotBlank() } ?: return null
        val origin = "https://$host"
        val body = JsonObject().apply { addProperty("blob", blob) }
        return apiSource("$origin/api/videos/$id/resolve", origin, body, "signedVideoUrl", label)
    }

    private suspend fun apiSource(
        address: String, origin: String, payload: JsonObject, field: String, label: String
    ): ResolvedStream? {
        val ref = "$origin/"
        val response = JsonParser.parseString(post(address, ref, payload).body).asJsonObject
        val url = webAddress(ref, response.string(field)) ?: return null
        val source = link(url, label, ref)
        return source.copy(headers = source.headers + ("Origin" to origin))
    }

    private suspend fun voeStreams(
        base: String,
        label: String,
        markup: Document,
        script: String,
        activeFetch: SiteFetch = fetch
    ): List<ResolvedStream> {
        val candidates = mutableListOf<Pair<String, String?>>()

        // 1. Aktuelles VOE-Format: verschleiertes JSON-Array in <script type="application/json">
        val jsonScripts = markup.select("script[type=application/json]")
        val baseHost = runCatching { URI(base).host?.lowercase() }.getOrNull()
        val fetchedScripts = mutableMapOf<String, String>()
        for (node in jsonScripts) {
            val payload = voePayload.matchEntire(node.data().trim())?.groupValues?.get(1) ?: continue
            // Zuerst sofort mit den bekannten VOE-Standard-Trennzeichen testen (0 Extra-Requests).
            val directDecoded = decodeVoeMedia(payload, defaultVoeNoise)
            if (directDecoded.isNotEmpty()) {
                candidates += directDecoded
                break
            }
            // Fallback: dynamische Trennzeichen-Tabelle (LUT) aus nachgelagertem <script src="...">.
            val scriptCandidates = buildList {
                node.nextElementSibling()
                    ?.takeIf { it.tagName().equals("script", ignoreCase = true) && it.hasAttr("src") }
                    ?.let { add(it.attr("src")) }
                markup.select("script[src]").forEach { el ->
                    val src = el.attr("src")
                    if (src.isNotBlank()) add(src)
                }
            }.mapNotNull { webAddress(base, it) }
                .distinct()
                .filterNot { isCommonLibraryScript(it) }
                .sortedBy { if (runCatching { URI(it).host?.lowercase() }.getOrNull() == baseHost) 0 else 1 }
                .take(3)

            for (jsUrl in scriptCandidates) {
                val body = fetchedScripts.getOrPut(jsUrl) {
                    try {
                        activeFetch(jsUrl, base).body
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        ""
                    }
                }
                if (body.isBlank()) continue
                val noiseMatch = voeNoise.find(body)?.value ?: continue
                val entries = voeNoiseEntry.findAll(noiseMatch).map { it.groupValues[1] }.toList()
                val decoded = decodeVoeMedia(payload, entries)
                if (decoded.isNotEmpty()) {
                    candidates += decoded
                    break
                }
            }
            if (candidates.isNotEmpty()) break
        }

        // 2. Fallback für ältere/Mirror-VOE-Seiten mit MKGMa="..."
        if (candidates.isEmpty()) {
            voeMkgma.find(script)?.groupValues?.get(1)?.let { raw ->
                candidates += decodeVoeMedia(raw, listOf("_"))
            }
        }

        // 3. Fallback für ältere/Mirror-VOE-Seiten mit a168c='...'
        if (candidates.isEmpty()) {
            voeA168c.find(script)?.groupValues?.get(1)?.let { raw ->
                candidates += decodeVoeA168c(raw)
            }
        }

        return candidates.mapNotNull { (rawUrl, fallbackMime) ->
            val resolved = webAddress(base, rawUrl) ?: return@mapNotNull null
            if (resolved == base || isPlaceholder(resolved)) return@mapNotNull null
            link(resolved, label, base, mime = format(resolved) ?: fallbackMime)
        }.distinctBy(ResolvedStream::url)
    }

    private fun isCommonLibraryScript(url: String): Boolean {
        val low = url.lowercase()
        return listOf(
            "jquery", "bootstrap", "jwplayer", "video.js", "videojs", "plyr",
            "hls.js", "hls.min.js", "google-analytics", "googletagmanager",
            "cloudflareinsights", "recaptcha", "hcaptcha", "turnstile"
        ).any { it in low }
    }

    private fun embedLanguageRank(embed: Embed): Int {
        val low = embed.label.lowercase()
        return when {
            "deutsch" in low && "omu" !in low && "sub" !in low -> 0
            "gersub" in low || "omu" in low || "untertitel" in low -> 2
            "englisch" in low || "english" in low -> 3
            else -> 1
        }
    }

    private fun isVoeEmbed(embed: Embed): Boolean {
        val lowLabel = embed.label.lowercase()
        val lowUrl = embed.url.lowercase()
        return voeLabelPattern.containsMatchIn(lowLabel) || "voe." in lowUrl
    }

    private fun sourceFields(script: String): List<String> = playerSource.findAll(script)
        .map { it.groupValues[1] }.toList()

    private fun encodedSources(script: String): List<String> = base64Source.findAll(script).take(12)
        .mapNotNull { token ->
            decodeBase64Safe(token.groupValues[1])?.toString(Charsets.UTF_8)
        }.flatMap { if (it.startsWith("https://")) listOf(it) else sourceFields(it) }.toList()

    private fun streamtapeUrl(script: String): String? {
        val match = tapeAssignment.findAll(script).lastOrNull() ?: return null
        val chunks = tapePart.findAll(match.groupValues[1]).toList()
        if (chunks.isEmpty()) return null
        val url = chunks.joinToString("") { part ->
            val value = part.groupValues[1]
            val removed = substring.findAll(part.value).sumOf { it.groupValues[1].toIntOrNull() ?: 0 }
            value.drop(removed.coerceIn(0, value.length))
        }
        if (!url.startsWith("//") || "/get_video?" !in url) return null
        return "https:$url&stream=1"
    }

    private fun link(url: String, label: String, referer: String, mime: String? = format(url)): ResolvedStream {
        val refHost = runCatching { URI(referer).host }.getOrNull()
        val ua = refHost?.let { KairosBrowserCookies.forHost(it)?.userAgent } ?: PLAYER_AGENT
        return ResolvedStream(url, label, mime, mapOf("Referer" to referer, "User-Agent" to ua))
    }

    private fun isPlaceholder(address: String): Boolean {
        val lower = address.lowercase()
        if (baitUrlMarkers.any { it in lower }) return true
        val host = runCatching { URI(address).host.lowercase() }.getOrNull() ?: return true
        return placeholderHosts.any { host == it || host.endsWith(".$it") }
    }

    private fun format(address: String): String? {
        val uri = URI(address)
        val path = uri.path.lowercase()
        val full = address.lowercase()
        return when {
            path.endsWith(".m3u8") || ".m3u8" in full -> "application/x-mpegURL"
            path.endsWith(".mpd") || ".mpd" in full -> "application/dash+xml"
            path.endsWith(".mp4") -> "video/mp4"
            path.endsWith(".webm") -> "video/webm"
            else -> null
        }
    }

    private companion object {
        val doodPassMd5 = Regex("""['"](/pass_md5/[^'"\s<>]+)['"]""")
        val doodToken = Regex("""\?token=([A-Za-z0-9_-]+)""")
        val voePayload = Regex("""\[["']([^"'<>]{20,64000})["']\]""")
        val voeNoise = Regex("""\[\s*(?:['"][^\p{L}\p{N}'"]{2}['"]\s*,\s*){0,11}['"][^\p{L}\p{N}'"]{2}['"]\s*\]""")
        val voeNoiseEntry = Regex("""['"]([^'"]{2})['"]""")
        val voeMkgma = Regex("""MKGMa\s*=\s*["']([^"']{20,64000})["']""")
        val voeA168c = Regex("""a168c\s*=\s*["']([^"']{20,64000})["']""")
        val voeLabelPattern = Regex("""\bvoe\b""")
        val defaultVoeNoise = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")
        val playerId = Regex("""/(?:e/|v/)?([A-Za-z0-9_-]+)""")
        val streamixHosts = setOf("vidara.to", "vidara.so", "vidaraa.cc", "vidwara.site", "vidvara.site",
            "kinoger.pw", "ano.cx", "streamix.so", "stmix.io", "vjobaio.com")
        val firestreamHosts = setOf("firestream.to", "firestream.site", "frstream.life")
        val placeholderHosts = setOf(
            "test-videos.co.uk", "sample-videos.com", "commondatastorage.googleapis.com",
            "example.com", "example.org", "example.net"
        )
        val baitUrlMarkers = listOf("bigbuckbunny", "big_buck_bunny", "/bbb.mp4")
        val playerSource = Regex(
            """(?:["']?(?:file|src|hls[2-4]?|mp4|source|wurl|vsr|surl)["']?\s*[:=]\s*)["']([^"'<>\r\n]+)["']""",
            RegexOption.IGNORE_CASE
        )
        val base64Source = Regex("""(?:atob\(\s*|(?:["']?(?:hls|mp4|file)["']?\s*:\s*))["']([A-Za-z0-9+/=]{20,8192})["']""")
        val playerRedirect = Regex(
            """(?:window\.)?location(?:\.href\s*=\s*|\s*=\s*|\.(?:replace|assign)\(\s*)["']([^"']+)["']"""
        )
        val metaRefreshUrl = Regex("""url\s*=\s*['"]?([^'";\s]+)""", RegexOption.IGNORE_CASE)
        val tapeAssignment = Regex("""getElementById\(['"][^'"]+['"]\)\.(?:innerHTML|innerText)\s*=\s*([^;\r\n]+)""")
        val tapePart = Regex("""["']([^"']+)["'][^+]*""")
        val substring = Regex("""substring\((\d+)""")
    }
}

internal fun isTrailer(url: String): Boolean {
    val host = runCatching { URI(url).host.lowercase() }.getOrNull().orEmpty()
    return host == "youtu.be" || listOf("youtube.com", "youtube-nocookie.com", "vimeo.com").any {
        host == it || host.endsWith(".$it")
    }
}

// Standard Dean Edwards P.A.C.K.E.R. JS unpacker (used by Filemoon, Vidmoly, Vidsonic, LuluStream, etc.).
private val packerPattern = Regex(
    """eval\(function\(p,a,c,k,e,[dr]\)\{.*?\}\('((?:\\.|[^'\\])*)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'((?:\\.|[^'\\])*)'\.split\('\|'\)""",
    RegexOption.DOT_MATCHES_ALL
)
private val packerWord = Regex("""\b\w+\b""")
private const val BASE62 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"

internal fun unpackPacker(script: String): String {
    if ("eval(function(p,a,c,k,e," !in script) return ""
    return packerPattern.findAll(script).take(4).mapNotNull { match ->
        val payload = match.groupValues[1].replace("\\'", "'").replace("\\\\", "\\")
        val radix = match.groupValues[2].toIntOrNull()?.coerceIn(2, 62) ?: return@mapNotNull null
        val symtab = match.groupValues[4].split('|')
        if (symtab.isEmpty()) return@mapNotNull null
        packerWord.replace(payload) { wordMatch ->
            val word = wordMatch.value
            val idx = decodePackerBase(word, radix)
            if (idx in symtab.indices && symtab[idx].isNotEmpty()) symtab[idx] else word
        }
    }.joinToString("\n")
}

private fun decodePackerBase(token: String, radix: Int): Int {
    if (radix <= 36) return token.toIntOrNull(radix) ?: -1
    var value = 0
    for (ch in token) {
        val digit = BASE62.indexOf(ch)
        if (digit < 0 || digit >= radix) return -1
        value = value * radix + digit
    }
    return value
}

private val tolerantBase64 = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

private fun decodeBase64Safe(raw: String): ByteArray? = runCatching {
    val cleaned = raw.replace("\\", "").filterNot(Char::isWhitespace)
    if (cleaned.isEmpty()) return@runCatching null
    tolerantBase64.decode(cleaned)
}.getOrNull()

private val voeFallbackMediaUrl = Regex("""https://[^\s"'<>]+?\.(?:m3u8|mp4)(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)

private fun extractVoeJsonMedia(decoded: String): List<Pair<String, String?>> {
    val json = runCatching { JsonParser.parseString(decoded).asJsonObject }.getOrNull()
    if (json != null) {
        val directAllowed = json.get("direct_access_allowed")
            ?.takeIf { it.isJsonPrimitive }
            ?.let { runCatching { it.asBoolean }.getOrDefault(true) }
            ?: true
        val ordered = buildList {
            json.string("source").takeIf(String::isNotBlank)?.let { add(it to "application/x-mpegURL") }
            json.string("hls").takeIf(String::isNotBlank)?.let { add(it to "application/x-mpegURL") }
            json.string("file").takeIf(String::isNotBlank)?.let { add(it to null) }
            json.string("mp4").takeIf(String::isNotBlank)?.let { add(it to "video/mp4") }
            if (directAllowed) {
                json.string("direct_access_url").takeIf(String::isNotBlank)?.let { add(it to "video/mp4") }
            }
        }
        if (ordered.isNotEmpty()) return ordered.distinctBy { it.first }
    }
    return voeFallbackMediaUrl.findAll(decoded).map { match ->
        val url = match.value
        val mime = if (".m3u8" in url.lowercase()) "application/x-mpegURL" else "video/mp4"
        url to mime
    }.distinctBy { it.first }.toList()
}

private fun decodeVoeA168c(raw: String): List<Pair<String, String?>> {
    val bytes = decodeBase64Safe(raw) ?: return emptyList()
    val reversed = bytes.toString(Charsets.UTF_8).reversed()
    return extractVoeJsonMedia(reversed)
}

internal fun decodeVoeMedia(blob: String, noise: List<String>): List<Pair<String, String?>> = runCatching {
    val rotated = buildString(blob.length) {
        blob.forEach { ch ->
            append(when (ch) {
                in 'A'..'Z' -> 'A' + ((ch - 'A' + 13) % 26)
                in 'a'..'z' -> 'a' + ((ch - 'a' + 13) % 26)
                else -> ch
            })
        }
    }
    val cleaned = noise.filter(String::isNotEmpty).fold(rotated) { text, separator -> text.replace(separator, "") }
    val firstBytes = decodeBase64Safe(cleaned) ?: return@runCatching emptyList()
    val first = firstBytes.toString(Charsets.UTF_8)
        .map { (it.code - 3).toChar() }.joinToString("").reversed()
    val secondBytes = decodeBase64Safe(first) ?: return@runCatching emptyList()
    extractVoeJsonMedia(secondBytes.toString(Charsets.UTF_8))
}.getOrDefault(emptyList())

// Adapted from the GPLv3 VOE ResolveURL decoder. Only player data already present in the page is read.
internal fun decodeVoe(blob: String, noise: List<String>): List<String> =
    decodeVoeMedia(blob, noise).map { it.first }
