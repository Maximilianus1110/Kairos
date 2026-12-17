package de.kairos.tv

import com.google.gson.JsonParser
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Konfigurierbare DNS-Auflösung (System-DNS oder verschlüsseltes DNS-over-HTTPS).
 */
enum class KairosDnsMode(
    val label: String,
    val dohHost: String?,
    val dohPath: String?,
    val bootstrapIps: List<String>
) {
    CLOUDFLARE(
        label = "Cloudflare DoH (1.1.1.1)",
        dohHost = "cloudflare-dns.com",
        dohPath = "/dns-query",
        bootstrapIps = listOf("1.1.1.1", "1.0.0.1")
    ),
    QUAD9(
        label = "Quad9 DoH (9.9.9.9)",
        dohHost = "dns.quad9.net",
        dohPath = "/dns-query",
        bootstrapIps = listOf("9.9.9.9", "149.112.112.112")
    ),
    GOOGLE(
        label = "Google DoH (8.8.8.8)",
        dohHost = "dns.google",
        dohPath = "/resolve",
        bootstrapIps = listOf("8.8.8.8", "8.8.4.4")
    ),
    SYSTEM(
        label = "System-DNS",
        dohHost = null,
        dohPath = null,
        bootstrapIps = emptyList()
    )
}

/**
 * Zentrale Netzwerkkonfiguration für die Engine und den Media3-Player.
 */
object KairosNetworkConfig {
    @Volatile
    var dnsMode: KairosDnsMode = KairosDnsMode.CLOUDFLARE
        set(value) {
            if (field != value) {
                field = value
                KairosDohDns.clearCache()
            }
        }

    val dns: Dns get() = KairosDohDns

    /** OkHttp-Client für WebPlayer/Provider-Abfragen (Redirects werden pro Hop auf SSRF geprüft). */
    val siteClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(KairosDohDns)
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /** OkHttp-Client für Media3-ExoPlayer, damit auch Video-CDNs über das gewählte DoH aufgelöst werden. */
    val mediaClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(KairosDohDns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

/**
 * OkHttp-Dns-Implementierung mit Bootstrap-IPs (kein System-DNS für den DoH-Server nötig),
 * In-Memory-TTL-Cache und sauberem TLS-SNI.
 */
internal object KairosDohDns : Dns {

    private data class CacheEntry(val addresses: List<InetAddress>, val expiresAtMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val literalIpPattern = Regex("""^[0-9.]+$|^[0-9a-fA-F:]+$""")

    private val bootstrapClients: Map<KairosDnsMode, OkHttpClient> by lazy {
        KairosDnsMode.entries.filter { it.dohHost != null }.associateWith { mode ->
            val bootstrapDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (hostname.equals(mode.dohHost, ignoreCase = true)) {
                        return mode.bootstrapIps.map { InetAddress.getByName(it) }
                    }
                    return Dns.SYSTEM.lookup(hostname)
                }
            }
            OkHttpClient.Builder()
                .dns(bootstrapDns)
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .build()
        }
    }

    fun clearCache() {
        cache.clear()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val host = hostname.trim().lowercase()
        if (host.isBlank()) throw UnknownHostException("Leerer Hostname")
        if (literalIpPattern.matches(host)) {
            return InetAddress.getAllByName(host).toList()
        }

        val mode = KairosNetworkConfig.dnsMode
        if (mode == KairosDnsMode.SYSTEM) {
            return Dns.SYSTEM.lookup(host)
        }

        val cacheKey = "${mode.name}:$host"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.takeIf { it.expiresAtMs > now }?.let { return it.addresses }

        val order = buildList {
            add(mode)
            if (mode != KairosDnsMode.GOOGLE) add(KairosDnsMode.GOOGLE)
            if (mode != KairosDnsMode.QUAD9) add(KairosDnsMode.QUAD9)
        }

        for (resolver in order) {
            val resolved = runCatching { queryDoh(resolver, host) }.getOrNull()
            if (resolved != null && resolved.addresses.isNotEmpty()) {
                if (cache.size > 512) cache.clear()
                cache[cacheKey] = CacheEntry(resolved.addresses, now + resolved.ttlMs)
                return resolved.addresses
            }
        }

        // Letzter Fallback auf System-DNS, falls alle DoH-Endpunkte offline sind
        return Dns.SYSTEM.lookup(host)
    }

    internal data class DohResult(val addresses: List<InetAddress>, val ttlMs: Long)

    private fun queryDoh(mode: KairosDnsMode, host: String): DohResult? {
        val dohHost = mode.dohHost ?: return null
        val dohPath = mode.dohPath ?: return null
        val client = bootstrapClients[mode] ?: return null

        val url = "https://$dohHost$dohPath?name=${encode(host)}&type=A"
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-json")
            .header("User-Agent", PLAYER_AGENT)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            return parseDohJson(body)
        }
    }

    internal fun parseDohJson(rawJson: String): DohResult? {
        val root = runCatching { JsonParser.parseString(rawJson).asJsonObject }.getOrNull() ?: return null
        val answers = root.objects("Answer")
        var minTtlSeconds = 300L
        val ips = answers.mapNotNull { entry ->
            val type = entry.firstText("type").toIntOrNull()
            // Type 1 = A (IPv4), Type 28 = AAAA (IPv6)
            if (type != 1 && type != 28) return@mapNotNull null
            val data = entry.string("data").trim()
            if (data.isBlank()) return@mapNotNull null
            val ttl = entry.firstText("TTL").toLongOrNull()
            if (ttl != null && ttl > 0L) minTtlSeconds = minOf(minTtlSeconds, ttl)
            runCatching { InetAddress.getByName(data) }.getOrNull()
        }
        if (ips.isEmpty()) return null
        return DohResult(ips, minTtlSeconds.coerceIn(60L, 600L) * 1000L)
    }
}
