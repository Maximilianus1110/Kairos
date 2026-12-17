package de.kairos.tv

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private const val TRAKT_API = "https://api.trakt.tv"
private const val TRAKT_AUTH = "https://auth.trakt.tv"

internal class TraktHttpError(val status: Int, detail: String? = null) : IOException(
    buildString {
        append(
            when (status) {
                400 -> "Trakt hat die Anfrage abgelehnt."
                401, 403 -> "Trakt-Zugriff abgelehnt (Client-ID / Client-Secret prüfen oder erneut verbinden)."
                404 -> "Trakt-Eintrag nicht gefunden."
                409, 410 -> "Der Trakt-Code ist abgelaufen. Bitte neu anfordern."
                418 -> "Die Trakt-Verbindung wurde abgelehnt."
                429 -> "Trakt begrenzt die Anfragen. Bitte später erneut versuchen."
                else -> "Trakt-Anfrage fehlgeschlagen (HTTP $status)."
            }
        )
        if (!detail.isNullOrBlank()) append(" ($detail)")
    }
)

internal class TraktClient {
    fun begin(publicId: String, secret: String = ""): TraktDeviceCode {
        val clientId = publicId.trim()
        val clientSecret = secret.trim()
        require(clientId.matches(Regex("[A-Za-z0-9_-]{16,128}"))) {
            "Eine gültige Trakt Client-ID eingeben."
        }
        val data = request("/oauth/device/code", clientId, JSONObject().put("client_id", clientId))
        val response = JSONObject(data.json())
        val verification = URL(response.getString("verification_url"))
        check(
            verification.protocol == "https" && verification.userInfo == null &&
                (verification.port == -1 || verification.port == 443) &&
                verification.host in setOf("trakt.tv", "app.trakt.tv", "auth.trakt.tv", "www.trakt.tv")
        ) {
            "Trakt hat eine ungültige Aktivierungsadresse geliefert."
        }
        return TraktDeviceCode(
            deviceCode = response.getString("device_code"),
            userCode = response.getString("user_code"),
            verificationUrl = verification.toString(),
            expiresAtMs = System.currentTimeMillis() + response.getLong("expires_in").coerceIn(1, 1800) * 1000,
            intervalMs = response.getLong("interval").coerceIn(1, 120) * 1000,
            clientId = clientId,
            clientSecret = clientSecret
        )
    }

    suspend fun connect(clientId: String, code: TraktDeviceCode): TraktCredentials {
        require(clientId.trim() == code.clientId) {
            "Die Client-ID wurde geändert. Bitte einen neuen Code anfordern."
        }
        var interval = code.intervalMs
        val payload = JSONObject()
            .put("client_id", code.clientId)
            .put("code", code.deviceCode)
            .apply {
                if (code.clientSecret.isNotBlank()) put("client_secret", code.clientSecret)
            }
        while (System.currentTimeMillis() < code.expiresAtMs) {
            delay(interval.coerceAtMost((code.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0)))
            if (System.currentTimeMillis() >= code.expiresAtMs) break
            val result = request("/oauth/device/token", code.clientId, payload)
            when (result.code) {
                200, 201 -> return parseToken(code.clientId, code.clientSecret, JSONObject(result.body))
                400 -> {
                    val err = result.oauthError()
                    if (err == "slow_down") {
                        interval = (interval + 5_000).coerceAtMost(120_000)
                    } else if (err != null && err != "authorization_pending") {
                        throw TraktHttpError(result.code, result.errorDetail())
                    }
                }
                429 -> interval = maxOf(interval + 5_000, result.retryAfterMs ?: 0).coerceAtMost(120_000)
                else -> throw TraktHttpError(result.code, result.errorDetail())
            }
        }
        throw TraktHttpError(410)
    }

    fun renew(credentials: TraktCredentials): TraktCredentials {
        val body = JSONObject()
            .put("client_id", credentials.clientId)
            .put("refresh_token", credentials.refreshToken)
            .put("grant_type", "refresh_token")
            .put("redirect_uri", "urn:ietf:wg:oauth:2.0:oob")
            .apply {
                if (credentials.clientSecret.isNotBlank()) put("client_secret", credentials.clientSecret)
            }
        return parseToken(
            credentials.clientId,
            credentials.clientSecret,
            JSONObject(request("/oauth/token", credentials.clientId, body).json())
        )
    }

    fun revoke(credentials: TraktCredentials) {
        val body = JSONObject()
            .put("client_id", credentials.clientId)
            .put("token", credentials.accessToken)
            .apply {
                if (credentials.clientSecret.isNotBlank()) put("client_secret", credentials.clientSecret)
            }
        request("/oauth/revoke", credentials.clientId, body).json()
    }

    fun sendProgress(credentials: TraktCredentials, progress: LibraryProgress, event: SyncPlaybackEvent) {
        val id = progress.item.canonical ?: return
        if (!id.canSync || id.kind == TraktMediaKind.SHOW || event == SyncPlaybackEvent.LOCAL) return
        val percent = if (progress.seen && event == SyncPlaybackEvent.STOP) {
            maxOf(progress.progressPercent, 80.01)
        } else {
            progress.progressPercent
        }
        if (percent < 1 && event != SyncPlaybackEvent.START) return
        val resolved = resolveId(credentials, id)
        val action = event.name.lowercase()
        val payload = JSONObject().put("progress", percent).put(resolved.kind.name.lowercase(),
            JSONObject().put("ids", resolved.asIds()))
        call(credentials, "/scrobble/$action", payload)
    }

    fun sendWatchlist(credentials: TraktCredentials, id: TraktMediaId, listed: Boolean) {
        val resolved = resolveId(credentials, id)
        val payload = JSONObject().put(resolved.kind.name.lowercase() + "s", JSONArray().put(
            JSONObject().put("ids", resolved.asIds())
        ))
        val result = JSONObject(call(credentials, "/sync/watchlist" + if (listed) "" else "/remove", payload))
        val missing = result.optJSONObject("not_found")?.optJSONArray(resolved.kind.name.lowercase() + "s")
        if ((missing?.length() ?: 0) > 0) throw TraktHttpError(404)
    }

    fun watchlist(credentials: TraktCredentials): List<LibraryItem> =
        pages(credentials, "/sync/watchlist").mapNotNull { parseMedia(it) }

    fun progress(credentials: TraktCredentials): List<LibraryProgress> =
        pages(credentials, "/sync/playback?extended=full").mapNotNull { row ->
            val item = parseMedia(row) ?: return@mapNotNull null
            val percent = row.optDouble("progress")
            if (!percent.isFinite() || percent !in 0.0..100.0) return@mapNotNull null
            val timestamp = instant(row.optString("paused_at")) ?: return@mapNotNull null
            val duration = row.optJSONObject(row.optString("type"))?.optLong("runtime", 0)?.coerceIn(0, 1440)
                ?.times(60_000) ?: 0L
            LibraryProgress(item, (duration * percent / 100.0).toLong(), duration, timestamp, percent >= 80.0, percent)
        }

    fun recentHistory(credentials: TraktCredentials): List<LibraryProgress> {
        val rows = JSONArray(call(credentials, "/sync/history?limit=100"))
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val item = parseMedia(row) ?: return@mapNotNull null
            val timestamp = instant(row.optString("watched_at")) ?: return@mapNotNull null
            LibraryProgress(item, 0, 0, timestamp, true, 100.0)
        }
    }

    fun identifyEpisode(
        credentials: TraktCredentials,
        show: TraktMediaId,
        season: Int,
        episode: Int,
        title: String
    ): TraktMediaId? {
        require(show.kind == TraktMediaKind.SHOW)
        if (!show.hasDirectId || season < 0 || episode <= 0) return null
        val normalized = normalizeTitle(title)
        if (normalized.isBlank() || normalized.matches(Regex("(folge|episode|teil) [0-9]+"))) return null
        val traktShow = showTraktId(credentials, show.trakt, show.tmdb, show.imdb)
        val path = "/shows/$traktShow/seasons/$season/episodes/$episode"
        val remote = JSONObject(call(credentials, path))
        val originalMatches = normalizeTitle(remote.optString("title")) == normalized
        if (!originalMatches) {
            val translations = JSONArray(call(credentials, "$path/translations?language=de"))
            val translatedMatches = (0 until translations.length()).any { index ->
                val candidate = translations.optJSONObject(index)?.text("title").orEmpty()
                normalizeTitle(candidate) == normalized
            }
            if (!translatedMatches) return null
        }
        val ids = remote.optJSONObject("ids") ?: return null
        return TraktMediaId(
            kind = TraktMediaKind.EPISODE, trakt = ids.positiveInt("trakt"),
            tmdb = ids.positiveInt("tmdb"), imdb = ids.text("imdb"),
            showTmdb = show.tmdb, showImdb = show.imdb, season = season, episode = episode
        ).takeIf { it.hasDirectId }
    }

    private fun normalizeTitle(title: String): String =
        java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private fun resolveId(credentials: TraktCredentials, id: TraktMediaId): TraktMediaId {
        if (id.hasDirectId) return id
        check(id.hasEpisodeCoordinates) { "Die Trakt-Episode ist nicht eindeutig." }
        val show = showTraktId(credentials, null, id.showTmdb, id.showImdb)
        val episode = JSONObject(call(credentials, "/shows/$show/seasons/${id.season}/episodes/${id.episode}"))
            .optJSONObject("ids")?.positiveInt("trakt") ?: throw TraktHttpError(404)
        return id.copy(trakt = episode)
    }

    private fun showTraktId(credentials: TraktCredentials, trakt: Int?, tmdb: Int?, imdb: String?): Int {
        if (trakt != null && trakt > 0) return trakt
        val lookup = when {
            positive(tmdb) -> "tmdb/$tmdb"
            validImdb(imdb) -> "imdb/$imdb"
            else -> throw TraktHttpError(404)
        }
        val shows = JSONArray(call(credentials, "/search/$lookup?type=show"))
        return (0 until shows.length()).asSequence().mapNotNull { shows.optJSONObject(it)?.optJSONObject("show") }
            .mapNotNull { it.optJSONObject("ids")?.positiveInt("trakt") }.firstOrNull()
            ?: throw TraktHttpError(404)
    }

    private fun parseMedia(row: JSONObject): LibraryItem? {
        val kind = when (row.optString("type")) {
            "movie" -> TraktMediaKind.MOVIE
            "show" -> TraktMediaKind.SHOW
            "episode" -> TraktMediaKind.EPISODE
            else -> return null
        }
        val media = row.optJSONObject(row.optString("type")) ?: return null
        val ids = media.optJSONObject("ids") ?: return null
        val show = row.optJSONObject("show")
        val showIds = show?.optJSONObject("ids")
        val canonical = TraktMediaId(
            kind = kind, tmdb = ids.positiveInt("tmdb"), imdb = ids.text("imdb"),
            season = media.optInt("season", -1).takeIf { it >= 0 }, episode = media.positiveInt("number"),
            showTmdb = showIds?.positiveInt("tmdb"), showImdb = showIds?.text("imdb"),
            trakt = ids.positiveInt("trakt")
        )
        if (!canonical.canSync) return null
        val fallbackId = canonical.trakt?.toString() ?: canonical.tmdb?.toString() ?: canonical.imdb ?: return null
        val title = media.text("title") ?: show?.text("title") ?: return null
        return LibraryItem(
            provider = "trakt", id = "${kind.name.lowercase()}/$fallbackId", title = title,
            year = (media.positiveInt("year") ?: show?.positiveInt("year"))?.toString().orEmpty(),
            canonical = canonical, mediaType = if (kind == TraktMediaKind.SHOW) "series" else kind.name.lowercase(),
            seriesId = canonical.showTmdb?.toString(), seriesTitle = show?.text("title"),
            season = canonical.season, episode = canonical.episode
        )
    }

    private fun TraktMediaId.asIds() = JSONObject().apply {
        if (positive(tmdb)) put("tmdb", tmdb)
        if (validImdb(imdb)) put("imdb", imdb)
        if (positive(trakt)) put("trakt", trakt)
    }

    private fun JSONObject.text(key: String) = optString(key, "").takeIf { keyValue ->
        !isNull(key) && keyValue.isNotBlank()
    }

    private fun JSONObject.positiveInt(key: String) = optInt(key, 0).takeIf { it > 0 }

    private fun instant(timestamp: String): Long? {
        val base = timestamp.take(19)
        if (base.length != 19 || !timestamp.endsWith("Z")) return null
        return runCatching {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            val milliseconds = timestamp.substringAfter('.', "").dropLast(1).take(3).padEnd(3, '0')
            parser.parse(base)?.time?.plus(milliseconds.toLongOrNull() ?: 0)
        }.getOrNull()
    }

    private fun pages(credentials: TraktCredentials, path: String): List<JSONObject> = buildList {
        val separator = if ("?" in path) "&" else "?"
        for (page in 1..50) {
            val result = request("$path${separator}page=$page&limit=100",
                credentials.clientId, token = credentials.accessToken)
            val rows = JSONArray(result.json())
            for (index in 0 until rows.length()) rows.optJSONObject(index)?.let { add(it) }
            val pageCount = result.pageCount ?: if (rows.length() < 100) page else page + 1
            if (page >= pageCount) return@buildList
        }
        throw IOException("Die Trakt-Liste ist zu groß für die Synchronisierung.")
    }

    private fun call(credentials: TraktCredentials, path: String, body: JSONObject? = null): String =
        request(path, credentials.clientId, body, credentials.accessToken).json()

    private fun parseToken(clientId: String, clientSecret: String, data: JSONObject): TraktCredentials {
        val created = data.optLong("created_at", System.currentTimeMillis() / 1000)
        return TraktCredentials(
            clientId = clientId,
            accessToken = data.getString("access_token"),
            refreshToken = data.getString("refresh_token"),
            expiresAtMs = (created + data.getLong("expires_in")) * 1000,
            clientSecret = clientSecret
        )
    }

    private data class Response(val code: Int, val body: String, val pageCount: Int?, val retryAfterMs: Long?) {
        fun json(): String {
            if (code !in 200..299) throw TraktHttpError(code, errorDetail())
            return body
        }

        fun oauthError(): String? = runCatching {
            if (body.isBlank()) null else JSONObject(body).optString("error").takeIf(String::isNotBlank)
        }.getOrNull()

        fun errorDetail(): String? = runCatching {
            if (body.isBlank()) return@runCatching null
            val obj = JSONObject(body)
            val desc = obj.optString("error_description").takeIf(String::isNotBlank)
            val err = obj.optString("error").takeIf(String::isNotBlank)
            desc ?: err
        }.getOrNull()
    }

    private fun request(path: String, clientId: String, body: JSONObject? = null, token: String? = null): Response {
        val host = if (path.startsWith("/oauth/")) TRAKT_AUTH else TRAKT_API
        val connection = URL("$host$path").openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 12_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("trakt-api-version", "2")
            connection.setRequestProperty("trakt-api-key", clientId)
            connection.setRequestProperty("User-Agent", "Kairos/0.1.2 (Android)")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().encodeToByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val buffer = CharArray(4096)
                buildString {
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        if (length + count > 4_000_000) throw IOException("Die Trakt-Antwort ist zu groß.")
                        append(buffer, 0, count)
                    }
                }
            }.orEmpty()
            return Response(
                code = code,
                body = text,
                pageCount = connection.getHeaderField("X-Pagination-Page-Count")?.toIntOrNull(),
                retryAfterMs = connection.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 120)?.times(1000)
            )
        } finally {
            connection.disconnect()
        }
    }
}
