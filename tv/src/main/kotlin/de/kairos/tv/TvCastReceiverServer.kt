package de.kairos.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket

internal const val KAIROS_CAST_SERVICE_TYPE = "_kairos-cast._tcp."

internal data class IncomingCastRequest(
    val title: String,
    val subtitle: String,
    val positionMs: Long,
    val sources: List<PlaybackSource>
)

/**
 * Lokaler WLAN-Cast-Empfänger für Kairos TV:
 * Meldet Kairos TV per mDNS/NSD (`_kairos-cast._tcp.`) im lokalen Netzwerk an, sodass
 * Kairos Mobile laufende Streams inkl. Header & Failover-Quellen direkt an den TV-Player übergeben kann.
 */
internal class TvCastReceiverServer(
    private val context: Context,
    private val onCastReceived: (IncomingCastRequest) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var nsdManager: NsdManager? = null
    private var regListener: NsdManager.RegistrationListener? = null

    fun start() {
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return
        serverSocket = socket
        val port = socket.localPort

        registerNsd(port)

        scope.launch {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
    }

    fun stop() {
        runCatching {
            val mgr = nsdManager
            val listener = regListener
            if (mgr != null && listener != null) mgr.unregisterService(listener)
        }
        regListener = null
        nsdManager = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        scope.cancel()
    }

    private fun registerNsd(port: Int) {
        val manager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val deviceLabel = Build.MODEL?.takeIf(String::isNotBlank)?.take(24) ?: "Android TV"
        val info = NsdServiceInfo().apply {
            serviceName = "Kairos TV ($deviceLabel)"
            serviceType = KAIROS_CAST_SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        nsdManager = manager
        regListener = listener
        runCatching {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun handleClient(socket: Socket) {
        socket.use { conn ->
            conn.soTimeout = 8_000
            val input = BufferedInputStream(conn.getInputStream())
            val output = conn.getOutputStream()

            val headerBytes = readHeaders(input) ?: return
            val lines = String(headerBytes, Charsets.UTF_8).split("\r\n")
            val req = lines.firstOrNull().orEmpty().split(" ")
            if (req.size < 2) return
            val method = req[0].uppercase()
            val path = req[1].substringBefore("?")

            if (method == "GET" && path == "/cast/ping") {
                writeJson(output, 200, """{"ok":true,"app":"kairos-tv","version":"${BuildConfig.VERSION_NAME}"}""")
                return
            }

            if (method == "POST" && path == "/cast/play") {
                val len = lines.drop(1)
                    .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(":")
                    ?.trim()
                    ?.toIntOrNull()
                    ?.coerceIn(0, 128_000) ?: 0
                val body = ByteArray(len)
                var read = 0
                while (read < len) {
                    val c = input.read(body, read, len - read)
                    if (c < 0) break
                    read += c
                }
                val parsed = parseCastPayload(String(body, 0, read, Charsets.UTF_8))
                if (parsed == null || parsed.sources.isEmpty()) {
                    writeJson(output, 400, """{"ok":false,"error":"Ungültige Cast-Daten"}""")
                    return
                }
                onCastReceived(parsed)
                writeJson(output, 200, """{"ok":true}""")
                return
            }

            writeJson(output, 404, """{"ok":false}""")
        }
    }

    private fun parseCastPayload(raw: String): IncomingCastRequest? = runCatching {
        val json = JSONObject(raw)
        val title = json.optString("title").ifBlank { "Kairos Stream" }
        val subtitle = json.optString("subtitle")
        val positionMs = json.optLong("positionMs", 0L).coerceAtLeast(0L)
        val arr = json.optJSONArray("sources") ?: JSONArray()
        val sources = (0 until arr.length()).mapNotNull { idx ->
            val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
            val url = obj.optString("url").trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
            val headersObj = obj.optJSONObject("headers")
            val headers = buildMap<String, String> {
                if (headersObj != null) {
                    val keys = headersObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = headersObj.optString(k)
                        if (v.isNotBlank()) put(k, v)
                    }
                }
            }
            PlaybackSource(
                id = obj.optString("id").ifBlank { "cast:$idx" },
                label = obj.optString("label").ifBlank { "Cast-Quelle" },
                url = url,
                mimeType = obj.optString("mimeType").takeIf(String::isNotBlank),
                headers = headers
            )
        }
        IncomingCastRequest(title, subtitle, positionMs, sources)
    }.getOrNull()

    private fun readHeaders(input: BufferedInputStream): ByteArray? {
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

    private fun writeJson(output: OutputStream, status: Int, json: String) {
        val body = json.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }
}
