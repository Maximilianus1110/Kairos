package de.kairos.tv

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.kairos.shared.catalog.TmdbClient
import de.kairos.shared.model.ProviderAccountTransfer
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.shared.model.TvSetupApiResponse
import de.kairos.shared.model.TvSetupLink
import de.kairos.shared.model.TvSetupTransferPayload
import de.kairos.shared.storage.KairosPreferences
import de.kairos.shared.util.QrCodeGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

internal data class LanSetupResult(
    val ok: Boolean,
    val messages: List<String>,
    val traktUrl: String? = null,
    val traktCode: String? = null
)

/**
 * Findet die beste lokale IPv4-Adresse (WLAN/LAN) des Fernsehers.
 */
internal fun findLocalLanIpv4(): String? {
    val addresses = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { iface ->
                iface.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .map { iface.name to it.hostAddress.orEmpty() }
            }
    }.getOrDefault(emptyList())

    return addresses.firstOrNull { (name, ip) ->
        (name.startsWith("wlan") || name.startsWith("eth")) &&
            (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172."))
    }?.second
        ?: addresses.firstOrNull { (_, ip) ->
            ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")
        }?.second
        ?: addresses.firstOrNull()?.second
}

internal fun generateQrBitmap(content: String, sizePx: Int = 520): ImageBitmap? = runCatching {
    val matrix = QrCodeGenerator.encode(content)
    val quiet = 4
    val totalModules = matrix.size + quiet * 2
    val scale = (sizePx / totalModules).coerceAtLeast(4)
    val bmpSize = totalModules * scale
    val pixels = IntArray(bmpSize * bmpSize) { 0xFFFFFFFF.toInt() }
    val dark = 0xFF070B12.toInt()
    for (my in 0 until matrix.size) {
        for (mx in 0 until matrix.size) {
            if (!matrix.get(mx, my)) continue
            val px0 = (mx + quiet) * scale
            val py0 = (my + quiet) * scale
            for (dy in 0 until scale) {
                val rowOff = (py0 + dy) * bmpSize + px0
                for (dx in 0 until scale) {
                    pixels[rowOff + dx] = dark
                }
            }
        }
    }
    Bitmap.createBitmap(pixels, bmpSize, bmpSize, Bitmap.Config.ARGB_8888).asImageBitmap()
}.getOrNull()

/**
 * Temporärer, mit Einmal-Token geschützter lokaler WLAN-HTTP-Server für die Smartphone-Einrichtung:
 * - Wenn Kairos Mobile auf dem Android-Handy installiert ist, öffnet die Seite automatisch die App
 *   über `intent://tv-setup?...` (mit Fallback auf die Web-Eingabeseite) und empfängt alle Daten per `/api`.
 * - Ohne installierte Kairos-App lassen sich Tokens, Anbieter-Logins und Einstellungen direkt im Browser eingeben.
 */
internal class TvLanSetupServer(
    private val currentStateProvider: () -> Map<String, String>,
    private val onSubmit: suspend (TvSetupTransferPayload) -> LanSetupResult
) {
    private val token: String = buildString {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val rng = SecureRandom()
        repeat(6) { append(chars[rng.nextInt(chars.length)]) }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null

    var url: String? = null
        private set

    fun start(): String? {
        val ip = findLocalLanIpv4() ?: return null
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        serverSocket = socket
        val boundUrl = "http://$ip:${socket.localPort}/s/$token"
        url = boundUrl

        scope.launch {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
        return boundUrl
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope.cancel()
    }

    private fun handleClient(socket: Socket) {
        socket.use { conn ->
            conn.soTimeout = 10_000
            val input = BufferedInputStream(conn.getInputStream())
            val output = conn.getOutputStream()

            val headerBytes = readUntilHeaderEnd(input) ?: return
            val headerText = String(headerBytes, Charsets.UTF_8)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull().orEmpty().split(" ")
            if (requestLine.size < 2) return
            val method = requestLine[0].uppercase()
            val rawTarget = requestLine[1]
            val path = rawTarget.substringBefore("?")
            val query = rawTarget.substringAfter("?", "")
            val expectedPath = "/s/$token"
            val apiPath = "$expectedPath/api"

            if (path != expectedPath && path != apiPath) {
                writeResponse(output, 404, "text/html; charset=utf-8", "<h1>Ungültiger Setup-Link</h1><p>Bitte QR-Code am Fernseher erneut scannen.</p>")
                return
            }

            if (method == "GET" && path == expectedPath) {
                val userAgent = lines.drop(1)
                    .firstOrNull { it.startsWith("User-Agent:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim().orEmpty()
                val isAndroid = "android" in userAgent.lowercase()
                val isManual = "manual=1" in query
                writeResponse(
                    output,
                    200,
                    "text/html; charset=utf-8",
                    buildFormHtml(
                        actionPath = expectedPath,
                        fullUrl = url.orEmpty(),
                        state = currentStateProvider(),
                        result = null,
                        autoLaunchApp = isAndroid && !isManual
                    )
                )
                return
            }

            if (method == "POST") {
                val contentLength = lines.drop(1)
                    .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(":")
                    ?.trim()
                    ?.toIntOrNull()
                    ?.coerceIn(0, 65_536) ?: 0

                val bodyBuf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val count = input.read(bodyBuf, readTotal, contentLength - readTotal)
                    if (count < 0) break
                    readTotal += count
                }
                val rawBody = String(bodyBuf, 0, readTotal, Charsets.UTF_8)

                if (path == apiPath) {
                    val payload = TvSetupTransferPayload.fromJson(rawBody)
                    if (payload == null) {
                        writeResponse(
                            output,
                            400,
                            "application/json; charset=utf-8",
                            TvSetupApiResponse(false, listOf("Ungültiges Übertragungsformat.")).toJson()
                        )
                        return
                    }
                    val result = runBlocking { onSubmit(payload) }
                    writeResponse(
                        output,
                        200,
                        "application/json; charset=utf-8",
                        TvSetupApiResponse(result.ok, result.messages).toJson()
                    )
                    return
                }

                val params = parseForm(rawBody)
                val accounts = buildList {
                    val sEmail = params["serienstream_email"].orEmpty().trim()
                    val sPass = params["serienstream_password"].orEmpty().trim()
                    if (sEmail.isNotBlank() && sPass.isNotBlank()) {
                        add(ProviderAccountTransfer("serienstream", sEmail, sPass))
                    }
                    val aEmail = params["aniworld_email"].orEmpty().trim()
                    val aPass = params["aniworld_password"].orEmpty().trim()
                    if (aEmail.isNotBlank() && aPass.isNotBlank()) {
                        add(ProviderAccountTransfer("aniworld", aEmail, aPass))
                    }
                }
                val submission = TvSetupTransferPayload(
                    tmdbToken = params["tmdb"].orEmpty().trim().takeIf(String::isNotBlank),
                    traktClientId = params["trakt_id"].orEmpty().trim().takeIf(String::isNotBlank),
                    traktClientSecret = params["trakt_secret"].orEmpty().trim().takeIf(String::isNotBlank),
                    githubToken = params["github"].orEmpty().trim().takeIf(String::isNotBlank),
                    providerAccounts = accounts,
                    updateBranch = params["branch"].orEmpty().trim().takeIf(String::isNotBlank),
                    dnsMode = params["dns"].orEmpty().trim().takeIf(String::isNotBlank),
                    sourceSelectionMode = params["source_mode"].orEmpty().trim().takeIf(String::isNotBlank),
                    autoPlayNext = params["autoplay"]?.let { it == "1" || it.equals("true", true) },
                    nightMode = params["nightmode"]?.let { it == "1" || it.equals("true", true) }
                )
                val result = runBlocking { onSubmit(submission) }
                writeResponse(
                    output,
                    200,
                    "text/html; charset=utf-8",
                    buildFormHtml(expectedPath, url.orEmpty(), currentStateProvider(), result, autoLaunchApp = false)
                )
                return
            }

            writeResponse(output, 405, "text/html; charset=utf-8", "<p>Methode nicht unterstützt.</p>")
        }
    }

    private fun readUntilHeaderEnd(input: BufferedInputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var matched = 0
        val marker = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (out.size() < 16_384) {
            val b = input.read()
            if (b < 0) return if (out.size() > 0) out.toByteArray() else null
            out.write(b)
            matched = if (b.toByte() == marker[matched]) matched + 1 else if (b.toByte() == marker[0]) 1 else 0
            if (matched == 4) return out.toByteArray()
        }
        return null
    }

    private fun parseForm(raw: String): Map<String, String> =
        raw.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }.toMap()

    private fun writeResponse(output: OutputStream, status: Int, contentType: String, payload: String) {
        val body = payload.toByteArray(Charsets.UTF_8)
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun buildFormHtml(
        actionPath: String,
        fullUrl: String,
        state: Map<String, String>,
        result: LanSetupResult?,
        autoLaunchApp: Boolean
    ): String {
        val tmdbStatus = state["tmdbStatus"].orEmpty()
        val traktStatus = state["traktStatus"].orEmpty()
        val ghStatus = state["ghStatus"].orEmpty()
        val serienstreamStatus = state["serienstreamStatus"] ?: "Nicht hinterlegt"
        val aniworldStatus = state["aniworldStatus"] ?: "Nicht hinterlegt"
        val curBranch = state["branch"] ?: "main"
        val curDns = state["dns"] ?: "CLOUDFLARE"
        val curSourceMode = state["sourceMode"] ?: "AUTO_PLAY"
        val curAutoPlay = state["autoPlayNext"] != "false"
        val curNightMode = state["nightMode"] == "true"

        val intentUrl = if (fullUrl.isNotBlank()) TvSetupLink.buildAndroidIntentUrl(fullUrl) else ""
        val autoLaunchScript = if (autoLaunchApp && intentUrl.isNotBlank()) {
            """
            <script>
              (function () {
                try {
                  window.location.replace("${esc(intentUrl)}");
                } catch (e) {}
              })();
            </script>
            """.trimIndent()
        } else ""

        val appHandoffCard = if (intentUrl.isNotBlank()) {
            """
            <div class="card" style="border-color:#329BFF">
              <strong style="color:#72D9FF">Kairos-App auf diesem Handy installiert?</strong>
              <div class="hint">Lies TMDB-Token, Trakt-Login, Anbieter-Logins und Einstellungen direkt aus der Kairos-App aus und sende sie mit einem Tipp an den Fernseher.</div>
              <a class="btn-primary" href="${esc(intentUrl)}">Daten aus Kairos-App übernehmen ↗</a>
            </div>
            """.trimIndent()
        } else ""

        val resultBanner = if (result != null) {
            val borderColor = if (result.ok) "#43D19E" else "#F4BD60"
            val listHtml = result.messages.joinToString("") { "<li>${esc(it)}</li>" }
            val traktBlock = if (!result.traktUrl.isNullOrBlank() && !result.traktCode.isNullOrBlank()) {
                """
                <div class="trakt-box">
                  <div class="label">Trakt jetzt direkt auf diesem Handy bestätigen:</div>
                  <div class="code">${esc(result.traktCode)}</div>
                  <a class="btn-primary" href="${esc(result.traktUrl)}" target="_blank" rel="noopener">Trakt-Code jetzt bestätigen ↗</a>
                </div>
                """.trimIndent()
            } else ""
            """
            <div class="card" style="border-color:$borderColor">
              <strong>Ergebnis vom Fernseher:</strong>
              <ul>$listHtml</ul>
              $traktBlock
            </div>
            """.trimIndent()
        } else ""

        return """
            <!doctype html>
            <html lang="de">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>Kairos TV · Einrichtung</title>
              $autoLaunchScript
              <style>
                :root { color-scheme: dark; }
                body { margin:0; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; background:#070B12; color:#F5F7FC; padding:20px 16px 40px; }
                .wrap { max-width:520px; margin:0 auto; display:flex; flex-direction:column; gap:14px; }
                h1 { margin:0; font-size:24px; letter-spacing:-0.01em; }
                .sub { color:#B4BDCB; font-size:14px; margin-top:4px; }
                .card { background:#101722; border:1px solid #293544; border-radius:14px; padding:16px; display:flex; flex-direction:column; gap:10px; }
                label { font-size:13px; font-weight:600; color:#72D9FF; display:block; margin-bottom:2px; }
                .hint { font-size:12px; color:#8793A5; margin-bottom:4px; }
                input, select { width:100%; box-sizing:border-box; padding:12px 13px; border-radius:10px; border:1px solid #293544; background:#070B12; color:#F5F7FC; font-size:15px; }
                input:focus, select:focus { outline:none; border-color:#329BFF; }
                .btn-primary { display:block; text-align:center; text-decoration:none; width:100%; box-sizing:border-box; padding:14px; border:none; border-radius:12px; background:#F0F3FA; color:#080C13; font-size:16px; font-weight:700; cursor:pointer; }
                .trakt-box { margin-top:8px; padding:14px; border-radius:12px; background:#1A2330; border:1px solid #329BFF; text-align:center; }
                .trakt-box .code { font-size:28px; font-weight:800; letter-spacing:0.14em; color:#72D9FF; margin:10px 0 14px; }
                ul { margin:6px 0 0 18px; padding:0; color:#B4BDCB; font-size:14px; line-height:1.5; }
              </style>
            </head>
            <body>
              <div class="wrap">
                <div>
                  <h1>Kairos TV · WLAN-Einrichtung</h1>
                  <div class="sub">Nur die Felder ausfüllen, die du ändern möchtest. Übertragung bleibt im lokalen WLAN.</div>
                </div>
                $resultBanner
                $appHandoffCard
                <form method="post" action="${esc(actionPath)}" class="wrap" style="padding:0">
                  <div class="card">
                    <label for="tmdb">TMDB API-Token</label>
                    <div class="hint">Status: ${esc(tmdbStatus)} · Read Access Token (v4) oder 32-stelliger v3 Key</div>
                    <input id="tmdb" name="tmdb" type="password" autocomplete="off" placeholder="eyJhbGciOiJIUzI1NiJ9…" />
                  </div>
                  <div class="card">
                    <label for="trakt_id">Trakt verbinden</label>
                    <div class="hint">Status: ${esc(traktStatus)} · Client-ID &amp; Client-Secret aus trakt.tv/oauth/applications</div>
                    <input id="trakt_id" name="trakt_id" type="text" autocomplete="off" placeholder="Trakt Client-ID" />
                    <input id="trakt_secret" name="trakt_secret" type="password" autocomplete="off" placeholder="Trakt Client-Secret" />
                  </div>
                  <div class="card">
                    <label for="serienstream_email">Anbieter-Logins (geschützte Links)</label>
                    <div class="hint">Serienstream: ${esc(serienstreamStatus)} · AniWorld: ${esc(aniworldStatus)}</div>
                    <input id="serienstream_email" name="serienstream_email" type="email" autocomplete="off" placeholder="Serienstream E-Mail" />
                    <input id="serienstream_password" name="serienstream_password" type="password" autocomplete="off" placeholder="Serienstream Passwort" />
                    <input id="aniworld_email" name="aniworld_email" type="email" autocomplete="off" placeholder="AniWorld E-Mail" />
                    <input id="aniworld_password" name="aniworld_password" type="password" autocomplete="off" placeholder="AniWorld Passwort" />
                  </div>
                  <div class="card">
                    <label for="github">GitHub-Lesetoken (Private Updates)</label>
                    <div class="hint">Status: ${esc(ghStatus)} · Fine-grained PAT (github_pat_…)</div>
                    <input id="github" name="github" type="password" autocomplete="off" placeholder="github_pat_…" />
                  </div>
                  <div class="card">
                    <label for="branch">Update-Kanal, DNS &amp; Wiedergabe</label>
                    <select id="branch" name="branch">
                      <option value="main" ${if (curBranch == "main") "selected" else ""}>Branch: main (Stabil)</option>
                      <option value="dev" ${if (curBranch == "dev") "selected" else ""}>Branch: dev (Vorschau)</option>
                    </select>
                    <select id="dns" name="dns">
                      <option value="CLOUDFLARE" ${if (curDns == "CLOUDFLARE") "selected" else ""}>DNS: Cloudflare DoH (1.1.1.1)</option>
                      <option value="QUAD9" ${if (curDns == "QUAD9") "selected" else ""}>DNS: Quad9 DoH (9.9.9.9)</option>
                      <option value="GOOGLE" ${if (curDns == "GOOGLE") "selected" else ""}>DNS: Google DoH (8.8.8.8)</option>
                      <option value="SYSTEM" ${if (curDns == "SYSTEM") "selected" else ""}>DNS: System-DNS</option>
                    </select>
                    <select id="source_mode" name="source_mode">
                      <option value="AUTO_PLAY" ${if (curSourceMode == "AUTO_PLAY") "selected" else ""}>Quellenwahl: Direkt starten</option>
                      <option value="ALWAYS_ASK" ${if (curSourceMode == "ALWAYS_ASK") "selected" else ""}>Quellenwahl: Immer fragen</option>
                    </select>
                    <select id="autoplay" name="autoplay">
                      <option value="1" ${if (curAutoPlay) "selected" else ""}>Autoplay nächste Folge: Ein</option>
                      <option value="0" ${if (!curAutoPlay) "selected" else ""}>Autoplay nächste Folge: Aus</option>
                    </select>
                    <select id="nightmode" name="nightmode">
                      <option value="0" ${if (!curNightMode) "selected" else ""}>Nachtmodus: Aus</option>
                      <option value="1" ${if (curNightMode) "selected" else ""}>Nachtmodus: Ein</option>
                    </select>
                  </div>
                  <button class="btn-primary" type="submit">An Kairos TV senden</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }
}

/**
 * TV-Dialog mit QR-Code & Live-Status für die Smartphone-Einrichtung im lokalen WLAN.
 */
@Composable
internal fun TvQrSetupDialog(
    context: Context,
    prefs: KairosPreferences,
    tmdb: TmdbClient,
    sync: AndroidSyncRepository,
    onCatalogUpdated: () -> Unit,
    onTokensChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val closeFocus = remember { FocusRequester() }
    var serverUrl by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var statusLines by remember { mutableStateOf(listOf("Warte auf Verbindung vom Smartphone im selben WLAN …")) }
    var traktPendingCode by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val server = TvLanSetupServer(
            currentStateProvider = {
                val snap = prefs.state.value
                mapOf(
                    "tmdbStatus" to if (snap.hasCustomTmdbToken) "Eingerichtet" else "Fehlt",
                    "traktStatus" to if (sync.traktConnected.value) "Verbunden" else "Nicht verbunden",
                    "ghStatus" to if (context.hasGitHubUpdateToken()) "Hinterlegt" else "Fehlt",
                    "serienstreamStatus" to (snap.providerAccountEmails["serienstream"] ?: "Nicht hinterlegt"),
                    "aniworldStatus" to (snap.providerAccountEmails["aniworld"] ?: "Nicht hinterlegt"),
                    "branch" to snap.updateBranch,
                    "dns" to snap.dnsMode.name,
                    "sourceMode" to snap.sourceSelectionMode.name,
                    "autoPlayNext" to snap.autoPlayNext.toString(),
                    "nightMode" to snap.nightMode.toString()
                )
            },
            onSubmit = { sub ->
                val messages = mutableListOf<String>()
                var allOk = true
                var traktUrl: String? = null
                var traktCode: String? = null

                val tmdbToken = sub.tmdbToken.orEmpty().trim()
                if (tmdbToken.isNotBlank()) {
                    val valid = runCatching { tmdb.validateToken(tmdbToken) }.getOrDefault(false)
                    if (valid) {
                        prefs.saveTmdbToken(tmdbToken)
                        tmdb.clearCache()
                        scope.launch { onCatalogUpdated() }
                        messages.add("✓ TMDB-Token geprüft und verschlüsselt gespeichert.")
                    } else {
                        allOk = false
                        messages.add("✗ TMDB-Token wurde abgelehnt – bitte prüfen.")
                    }
                }

                val githubToken = sub.githubToken.orEmpty().trim()
                if (githubToken.isNotBlank()) {
                    if (githubToken.startsWith("github_pat_") && !githubToken.any(Char::isWhitespace)) {
                        runCatching { UpdateToken(context).save(githubToken) }
                            .onSuccess {
                                scope.launch { onTokensChanged() }
                                messages.add("✓ GitHub-Lesetoken verschlüsselt gespeichert.")
                            }
                            .onFailure {
                                allOk = false
                                messages.add("✗ GitHub-Token konnte nicht gespeichert werden.")
                            }
                    } else {
                        allOk = false
                        messages.add("✗ GitHub-Token muss mit github_pat_ beginnen.")
                    }
                }

                // Direkte Trakt-OAuth-Übernahme aus Kairos Mobile (ohne erneuten Gerätecode)
                val importedTrakt = sub.traktCredentials
                if (importedTrakt != null && importedTrakt.clientId.isNotBlank() && importedTrakt.accessToken.isNotBlank()) {
                    runCatching { sync.importTraktCredentials(importedTrakt) }
                        .onSuccess {
                            scope.launch {
                                onTokensChanged()
                                runCatching { sync.refreshTrakt() }
                            }
                            messages.add("✓ Trakt-Konto direkt aus Kairos Mobile übernommen.")
                        }
                        .onFailure { err ->
                            allOk = false
                            messages.add("✗ Trakt-Übernahme fehlgeschlagen: ${err.message ?: "Unbekannt"}")
                        }
                } else {
                    val traktClientId = sub.traktClientId.orEmpty().trim()
                    if (traktClientId.isNotBlank()) {
                        try {
                            val code = sync.beginTrakt(traktClientId, sub.traktClientSecret.orEmpty().trim())
                            traktUrl = code.verificationUrl
                            traktCode = code.userCode
                            traktPendingCode = code.userCode
                            messages.add("→ Trakt-Code ${code.userCode} erzeugt. Bitte jetzt am Handy bestätigen!")
                            scope.launch {
                                try {
                                    sync.connectTrakt(traktClientId, code)
                                    sync.refreshTrakt()
                                    traktPendingCode = null
                                    statusLines = listOf("✓ Trakt erfolgreich verbunden und synchronisiert!") + statusLines.take(4)
                                    onTokensChanged()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    traktPendingCode = null
                                    statusLines = listOf("✗ Trakt-Bestätigung fehlgeschlagen: ${e.message ?: "Unbekannt"}") + statusLines.take(4)
                                }
                            }
                        } catch (e: Exception) {
                            allOk = false
                            messages.add("✗ Trakt-Start fehlgeschlagen: ${e.message ?: "Client-ID/Secret prüfen"}")
                        }
                    }
                }

                // Anbieter-Logins (z. B. Serienstream, AniWorld)
                sub.providerAccounts.forEach { acc ->
                    val email = acc.email.trim()
                    val password = acc.password.trim()
                    if (acc.providerId.isNotBlank() && email.isNotBlank() && password.isNotBlank()) {
                        prefs.saveProviderAccount(acc.providerId, email, password)
                        val label = acc.providerId.replaceFirstChar { it.uppercase() }
                        val verified = runCatching {
                            KairosProviderAccounts.verifyLogin(acc.providerId, ProviderCredentials(email, password))
                        }.getOrNull()
                        if (verified?.isSuccess == true) {
                            messages.add("✓ $label-Login geprüft und verschlüsselt gespeichert.")
                        } else {
                            messages.add("✓ $label-Zugangsdaten verschlüsselt gespeichert.")
                        }
                    }
                }

                val branch = sub.updateBranch.orEmpty().trim()
                if (branch.isNotBlank() && branch != prefs.state.value.updateBranch) {
                    prefs.setUpdateBranch(branch)
                    messages.add("✓ Update-Branch auf „$branch“ gesetzt.")
                }

                sub.dnsMode?.let { rawDns ->
                    runCatching { KairosDnsMode.valueOf(rawDns) }.getOrNull()?.let { dns ->
                        if (dns != prefs.state.value.dnsMode) {
                            prefs.setDnsMode(dns)
                            messages.add("✓ DNS umgestellt auf ${dns.label}.")
                        }
                    }
                }

                sub.sourceSelectionMode?.let { rawMode ->
                    runCatching { SourceSelectionMode.valueOf(rawMode) }.getOrNull()?.let { mode ->
                        if (mode != prefs.state.value.sourceSelectionMode) {
                            prefs.setSourceSelectionMode(mode)
                            messages.add("✓ Quellenauswahl aktualisiert.")
                        }
                    }
                }

                sub.autoPlayNext?.let { autoPlay ->
                    if (autoPlay != prefs.state.value.autoPlayNext) {
                        prefs.setAutoPlayNext(autoPlay)
                        messages.add("✓ Autoplay nächste Folge: ${if (autoPlay) "Ein" else "Aus"}.")
                    }
                }

                sub.nightMode?.let { night ->
                    if (night != prefs.state.value.nightMode) {
                        prefs.setNightMode(night)
                        messages.add("✓ Nachtmodus: ${if (night) "Ein" else "Aus"}.")
                    }
                }

                sub.playbackSpeed?.let { speed ->
                    if (kotlin.math.abs(speed - prefs.state.value.playbackSpeed) >= 0.01f) {
                        prefs.setPlaybackSpeed(speed)
                        messages.add("✓ Standard-Tempo auf ${"%.2f".format(speed).trimEnd('0').trimEnd('.')}× gesetzt.")
                    }
                }

                sub.disabledProviderIds?.let { disabled ->
                    val target = disabled.toSet()
                    if (target != prefs.state.value.disabledProviderIds) {
                        prefs.setDisabledProviders(target)
                        messages.add("✓ Aktive xStream-Anbieter übernommen.")
                    }
                }

                if (messages.isEmpty()) {
                    messages.add("Keine neuen Änderungen empfangen.")
                }
                statusLines = messages
                LanSetupResult(allOk, messages, traktUrl, traktCode)
            }
        )

        val startedUrl = server.start()
        if (startedUrl == null) {
            errorMsg = "Keine aktive WLAN-/LAN-IPv4-Adresse gefunden. Bitte Netzwerkverbindung am TV prüfen."
        } else {
            serverUrl = startedUrl
            qrBitmap = generateQrBitmap(startedUrl, 480)
        }
        onDispose {
            server.stop()
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        closeFocus.tryFocus()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(44.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxWidth(0.88f)
                    .shadow(24.dp, RoundedCornerShape(22.dp), ambientColor = tvPrimary, spotColor = tvPrimaryDeep)
                    .clip(RoundedCornerShape(22.dp))
                    .background(tvSurface)
                    .border(1.dp, tvBorder, RoundedCornerShape(22.dp))
                    .padding(32.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Links: QR-Code-Karte
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier
                            .size(250.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        qrBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp,
                                contentDescription = "QR-Code für WLAN-Einrichtung",
                                modifier = Modifier.fillMaxSize()
                            )
                        } ?: TvLabel("Kein WLAN", 15, color = tvOnPlay, weight = FontWeight.Bold)
                    }
                    serverUrl?.let { url ->
                        TvLabel(url, 12, color = tvPrimaryLight, weight = FontWeight.Medium)
                    }
                }

                // Rechts: Anleitung & Live-Rückmeldung
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    TvLabel("Mit Smartphone einrichten", 28, weight = FontWeight.Bold)
                    TvLabel(
                        "1. Scanne den QR-Code mit dem Smartphone (im selben WLAN).\n" +
                            "2. Ist Kairos auf dem Handy installiert, liest die App Tokens, Trakt, Anbieter-Logins & Einstellungen automatisch aus.\n" +
                            "3. Ohne Kairos-App öffnet sich das Web-Formular zur manuellen Eingabe.",
                        size = 14,
                        color = tvMuted,
                        lines = 5
                    )

                    if (errorMsg != null) {
                        TvLabel(errorMsg!!, 14, color = tvError, lines = 3)
                    } else {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(tvBackground.copy(alpha = 0.72f))
                                .border(1.dp, tvBorder, RoundedCornerShape(12.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            TvLabel("LIVE-STATUS", 11, color = tvPrimaryLight, weight = FontWeight.Bold)
                            statusLines.forEach { line ->
                                val col = when {
                                    line.startsWith("✓") -> tvSuccess
                                    line.startsWith("✗") -> tvError
                                    line.startsWith("→") -> tvPrimaryLight
                                    else -> tvMuted
                                }
                                TvLabel(line, 13, color = col, lines = 2)
                            }
                            traktPendingCode?.let { code ->
                                TvLabel("Trakt-Code: $code (warte auf Bestätigung am Handy …)", 14, color = tvPrimaryLight, weight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvButton(
                            text = "Fertig / Schließen",
                            modifier = Modifier.focusRequester(closeFocus),
                            primary = true,
                            symbol = TvSymbol.CLOSE,
                            onClick = onDismiss
                        )
                    }
                }
            }
        }
    }
}
