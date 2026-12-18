package de.kairos.mobile.cast

import android.util.Base64
import de.kairos.tv.KairosNetworkConfig
import de.kairos.tv.PlaybackSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.SecureRandom

/**
 * Findet die beste lokale WLAN-/LAN-IPv4-Adresse dieses Smartphones.
 */
internal fun findMobileLanIpv4(): String? {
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

internal data class ProxiedCastMedia(
    val url: String,
    val contentType: String
)

/**
 * Lokaler LAN-Stream-Relay-Proxy für Google Cast / Chromecast:
 * - Leitet Streams über `KairosNetworkConfig.mediaClient` weiter (inkl. DoH-DNS und
 *   xStream-Host-Headern wie Referer / User-Agent / Origin).
 * - Unterstützt HTTP-Range-Requests (für MP4-Spulen), CORS-Header und dynamisches
 *   HLS-Playlist-Rewriting (`.m3u8` inkl. `#EXT-X-KEY` / `#EXT-X-MAP` / Varianten).
 */
internal class MobileCastProxyServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var localIp: String? = null
    private var localPort: Int = 0

    @Volatile
    private var sessionToken: String = generateToken()

    @Volatile
    private var activeSource: PlaybackSource? = null

    fun startFor(source: PlaybackSource): ProxiedCastMedia? {
        val ip = findMobileLanIpv4() ?: return null
        if (serverSocket == null || serverSocket?.isClosed == true) {
            val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return null
            serverSocket = socket
            localPort = socket.localPort
            scope.launch {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
        }
        localIp = ip
        sessionToken = generateToken()
        activeSource = source

        val isHls = isLikelyHls(source.url, source.mimeType)
        val ext = if (isHls) "m3u8" else "mp4"
        val contentType = when {
            isHls -> "application/x-mpegurl"
            !source.mimeType.isNullOrBlank() -> source.mimeType!!
            source.url.contains(".mkv", ignoreCase = true) -> "video/x-matroska"
            source.url.contains(".webm", ignoreCase = true) -> "video/webm"
            else -> "video/mp4"
        }
        return ProxiedCastMedia(
            url = "http://$ip:$localPort/media/$sessionToken.$ext",
            contentType = contentType
        )
    }

    fun stop() {
        activeSource = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope.coroutineContext.cancelChildren()
    }

    private fun handleClient(socket: Socket) {
        socket.use { conn ->
            conn.soTimeout = 30_000
            val input = BufferedInputStream(conn.getInputStream())
            val output = conn.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val lines = String(headerBytes, Charsets.UTF_8).split("\r\n")
            val reqParts = lines.firstOrNull().orEmpty().split(" ")
            if (reqParts.size < 2) return

            val method = reqParts[0].uppercase()
            val fullTarget = reqParts[1]
            val path = fullTarget.substringBefore("?")
            val query = fullTarget.substringAfter("?", "")

            if (method == "OPTIONS") {
                writeSimple(output, 204, "No Content", ByteArray(0), "text/plain")
                return
            }
            if (method != "GET" && method != "HEAD") {
                writeSimple(output, 405, "Method Not Allowed", ByteArray(0), "text/plain")
                return
            }

            val source = activeSource
            val token = sessionToken
            if (source == null) {
                writeSimple(output, 404, "Not Found", ByteArray(0), "text/plain")
                return
            }

            val upstreamUrl: String = when {
                path == "/media/$token" || path.startsWith("/media/$token.") -> source.url
                path == "/seg/$token" -> {
                    val encoded = query.split("&")
                        .firstOrNull { it.startsWith("u=") }
                        ?.substringAfter("u=")
                        .orEmpty()
                    decodeBase64Url(encoded) ?: run {
                        writeSimple(output, 400, "Bad Request", ByteArray(0), "text/plain")
                        return
                    }
                }
                else -> {
                    writeSimple(output, 404, "Not Found", ByteArray(0), "text/plain")
                    return
                }
            }

            if (!isAllowedPublicHttpUrl(upstreamUrl)) {
                writeSimple(output, 403, "Forbidden", ByteArray(0), "text/plain")
                return
            }

            val rangeHeader = lines.drop(1)
                .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                ?.substringAfter(":")
                ?.trim()
                ?.takeIf(String::isNotBlank)

            val reqBuilder = Request.Builder().url(upstreamUrl)
            source.headers.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank() && !k.equals("Host", ignoreCase = true)) {
                    runCatching { reqBuilder.header(k, v) }
                }
            }
            if (source.headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                reqBuilder.header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
            }
            if (rangeHeader != null) {
                reqBuilder.header("Range", rangeHeader)
            }
            if (method == "HEAD") {
                reqBuilder.head()
            }

            try {
                KairosNetworkConfig.mediaClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val finalUrl = resp.request.url.toString()
                    val respContentType = resp.header("Content-Type") ?: "application/octet-stream"
                    val isPlaylist = method == "GET" && (
                        isLikelyHls(finalUrl, respContentType) ||
                            isLikelyHls(upstreamUrl, respContentType)
                        )

                    if (isPlaylist && resp.isSuccessful) {
                        val rawPlaylist = resp.body?.string().orEmpty()
                        if (rawPlaylist.trimStart().startsWith("#EXTM3U")) {
                            val rewritten = rewriteHlsPlaylist(rawPlaylist, finalUrl, token)
                            val payload = rewritten.toByteArray(Charsets.UTF_8)
                            writeSimple(output, 200, "OK", payload, "application/vnd.apple.mpegurl")
                            return
                        } else {
                            val payload = rawPlaylist.toByteArray(Charsets.UTF_8)
                            writeSimple(output, resp.code, resp.message.ifBlank { "OK" }, payload, respContentType)
                            return
                        }
                    }

                    val statusLine = "HTTP/1.1 ${resp.code} ${resp.message.ifBlank { "OK" }}\r\n"
                    val sb = StringBuilder(statusLine)
                    sb.append("Content-Type: ").append(respContentType).append("\r\n")
                    sb.append("Access-Control-Allow-Origin: *\r\n")
                    sb.append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
                    sb.append("Access-Control-Allow-Headers: Range, Content-Type\r\n")
                    sb.append("Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges\r\n")
                    sb.append("Accept-Ranges: bytes\r\n")
                    resp.header("Content-Length")?.let { sb.append("Content-Length: ").append(it).append("\r\n") }
                    resp.header("Content-Range")?.let { sb.append("Content-Range: ").append(it).append("\r\n") }
                    sb.append("Connection: close\r\n\r\n")
                    output.write(sb.toString().toByteArray(Charsets.US_ASCII))

                    if (method != "HEAD") {
                        val bodyStream = resp.body?.byteStream()
                        if (bodyStream != null) {
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val read = bodyStream.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                            }
                        }
                    }
                    output.flush()
                }
            } catch (_: Exception) {
                runCatching {
                    writeSimple(output, 502, "Bad Gateway", ByteArray(0), "text/plain")
                }
            }
        }
    }

    private fun rewriteHlsPlaylist(playlist: String, baseUrl: String, token: String): String {
        val ip = localIp ?: return playlist
        val baseUri = runCatching { URI(baseUrl) }.getOrNull() ?: return playlist
        val prefix = "http://$ip:$localPort/seg/$token?u="

        fun proxify(rawRef: String): String {
            val trimmed = rawRef.trim()
            if (trimmed.isBlank()) return rawRef
            val resolved = runCatching { baseUri.resolve(trimmed).toString() }.getOrNull() ?: return rawRef
            if (!resolved.startsWith("http://", true) && !resolved.startsWith("https://", true)) return rawRef
            return prefix + encodeBase64Url(resolved)
        }

        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        return playlist.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> {
                    if (trimmed.contains("URI=\"")) {
                        uriAttrRegex.replace(line) { m ->
                            """URI="${proxify(m.groupValues[1])}""""
                        }
                    } else {
                        line
                    }
                }
                else -> proxify(trimmed)
            }
        }
    }

    private fun isLikelyHls(url: String, mimeType: String?): Boolean {
        val lowerUrl = url.lowercase()
        val lowerMime = mimeType?.lowercase().orEmpty()
        return lowerUrl.contains(".m3u8") ||
            lowerMime.contains("mpegurl") ||
            lowerMime.contains("hls")
    }

    private fun isAllowedPublicHttpUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1") return false
        // Numerische private LAN-IPs blocken, reguläre Hostnamen durchlassen (werden via DoH aufgelöst)
        val numericOnly = host.all { it.isDigit() || it == '.' || it == ':' }
        if (numericOnly) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            if (addr.isLoopbackAddress || addr.isAnyLocalAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress) {
                return false
            }
        }
        return true
    }

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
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

    private fun writeSimple(
        output: OutputStream,
        status: Int,
        reason: String,
        body: ByteArray,
        contentType: String
    ) {
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Range, Content-Type\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun encodeBase64Url(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)

    private fun decodeBase64Url(encoded: String): String? = runCatching {
        if (encoded.isBlank()) return null
        String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrNull()

    private fun generateToken(): String {
        val chars = "abcdefghjkmnpqrstuvwxyz23456789"
        val rng = SecureRandom()
        return buildString(12) { repeat(12) { append(chars[rng.nextInt(chars.length)]) } }
    }
}
