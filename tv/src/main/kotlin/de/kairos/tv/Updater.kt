package de.kairos.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

private const val REPO_API = "https://api.github.com/repos/Maximilianus1110/Kairos"
private const val APK_NAME = "Kairos.apk"
private const val MAX_APK_SIZE = 150_000_000L

private class UpdateError(message: String) : IOException(message)

private fun connect(url: URL, accept: String, token: String? = null) =
    (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Kairos-TV")
        setRequestProperty("Accept", accept)
        if (token != null) {
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
    }

private fun githubError(code: Int): Nothing = throw UpdateError(when (code) {
    401, 403, 404 -> "GitHub-Zugriff fehlgeschlagen. Lesetoken und Repo-Zugriff prüfen."
    429 -> "GitHub begrenzt gerade die Anfragen. Bitte später erneut prüfen."
    else -> "GitHub-Download fehlgeschlagen (HTTP $code)."
})

private fun latestRelease(token: String): JSONObject? {
    val connection = connect(URL("$REPO_API/releases/latest"), "application/vnd.github+json", token)
    try {
        return when (val code = connection.responseCode) {
            200 -> JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            404 -> {
                val repo = connect(URL(REPO_API), "application/vnd.github+json", token)
                try {
                    if (repo.responseCode != 200) githubError(repo.responseCode)
                    null
                } finally {
                    repo.disconnect()
                }
            }
            else -> githubError(code)
        }
    } finally {
        connection.disconnect()
    }
}

private data class ApkDownload(val tag: String, val url: URL, val accept: String, val size: Long)

private fun tryDevApksFile(path: String, tag: String, token: String): ApkDownload? {
    val content = URL("$REPO_API/contents/$path?ref=dev-apks")
    val metadata = connect(content, "application/vnd.github+json", token)
    try {
        if (metadata.responseCode == 404) return null
        if (metadata.responseCode != 200) githubError(metadata.responseCode)
        val file = JSONObject(metadata.inputStream.bufferedReader().use { it.readText() })
        if (file.optString("type") != "file") return null
        val size = file.optLong("size", 0L)
        if (size <= 0L) return null
        return ApkDownload(tag, content, "application/vnd.github.raw+json", size)
    } finally {
        metadata.disconnect()
    }
}

private fun releaseApkDownload(release: JSONObject, tag: String, token: String): ApkDownload? {
    val assets = release.optJSONArray("assets")
    if (assets != null) {
        val asset = (0 until assets.length()).map(assets::getJSONObject).singleOrNull {
            val name = it.optString("name")
            (name == APK_NAME || name == "Kairos-TV-$tag.apk") && it.optString("state") == "uploaded"
        }
        if (asset != null) {
            val id = asset.optLong("id", 0L)
            val size = asset.optLong("size", 0L)
            if (id > 0L && size > 0L) {
                return ApkDownload(tag, URL("$REPO_API/releases/assets/$id"), "application/octet-stream", size)
            }
        }
    }
    return tryDevApksFile("$tag/$APK_NAME", tag, token)
        ?: tryDevApksFile("tv-$tag/Kairos-TV-$tag.apk", tag, token)
}

/**
 * Durchsucht zusätzlich die Ordner im `dev-apks`-Branch (`vX.Y.Z` und `tv-vX.Y.Z`),
 * damit Updates auch dann gefunden werden, wenn eine neue TV-APK direkt auf `dev-apks` liegt.
 */
private fun latestDevApksCandidate(currentVersion: String, token: String): ApkDownload? {
    val connection = connect(URL("$REPO_API/contents?ref=dev-apks"), "application/vnd.github+json", token)
    val dirs = try {
        if (connection.responseCode != 200) return null
        val array = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        (0 until array.length()).map(array::getJSONObject).filter { it.optString("type") == "dir" }
    } finally {
        connection.disconnect()
    }

    val candidates = dirs.mapNotNull { entry ->
        val name = entry.optString("name")
        when {
            Regex("^tv-v[0-9]+\\.[0-9]+\\.[0-9]+$").matches(name) -> {
                val tag = name.removePrefix("tv-")
                if (isUpdate(tag, currentVersion)) Triple(tag, "$name/Kairos-TV-$tag.apk", 1) else null
            }
            Regex("^v[0-9]+\\.[0-9]+\\.[0-9]+$").matches(name) -> {
                if (isUpdate(name, currentVersion)) Triple(name, "$name/$APK_NAME", 0) else null
            }
            else -> null
        }
    }
    if (candidates.isEmpty()) return null

    // Neueste semantische Version zuerst prüfen
    val sorted = candidates.sortedWith { a, b ->
        when {
            a.first == b.first -> b.third.compareTo(a.third)
            isUpdate(a.first, b.first.removePrefix("v")) -> -1
            else -> 1
        }
    }
    for ((tag, path, _) in sorted) {
        tryDevApksFile(path, tag, token)?.let { return it }
    }
    return null
}

private fun downloadApk(source: ApkDownload, token: String, output: File, job: Job?) {
    val expectedSize = source.size
    if (expectedSize !in 1..MAX_APK_SIZE) throw UpdateError("Die angegebene APK-Größe ist ungültig.")
    var url = source.url
    repeat(4) { hop ->
        val connection = connect(url, source.accept, if (hop == 0) token else null)
        try {
            when (val code = connection.responseCode) {
                200 -> {
                    connection.inputStream.use { input ->
                        output.outputStream().use { target ->
                            val buffer = ByteArray(32_768)
                            var total = 0L
                            while (true) {
                                job?.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > expectedSize) throw UpdateError("Die APK-Größe stimmt nicht.")
                                target.write(buffer, 0, count)
                            }
                            if (total != expectedSize) throw UpdateError("Die APK wurde unvollständig geladen.")
                        }
                    }
                    return
                }
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location")
                        ?: throw UpdateError("GitHub hat keine Download-Adresse geliefert.")
                    url = URL(url, location)
                    val host = url.host.lowercase()
                    if (url.protocol != "https" || url.userInfo != null ||
                        (url.port != -1 && url.port != 443) ||
                        (host != "githubusercontent.com" && !host.endsWith(".githubusercontent.com"))
                    ) throw UpdateError("Unerwartete GitHub-Download-Adresse.")
                }
                else -> githubError(code)
            }
        } finally {
            connection.disconnect()
        }
    }
    throw UpdateError("Zu viele Weiterleitungen beim APK-Download.")
}

@Suppress("DEPRECATION")
private fun PackageManager.readPackageIdentity(pkgName: String): ApkIdentity {
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }
    return getPackageInfo(pkgName, flags).identity()
}

@Suppress("DEPRECATION")
private fun PackageManager.readArchiveIdentity(path: String): ApkIdentity? {
    val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }
    return getPackageArchiveInfo(path, flags)?.identity()
}

@Suppress("DEPRECATION")
private fun PackageInfo.identity(): ApkIdentity {
    val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        signingInfo?.let { info ->
            if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory
        }.orEmpty()
    } else {
        signatures.orEmpty()
    }
    return ApkIdentity(
        packageName = packageName,
        versionName = versionName.orEmpty(),
        versionCode = PackageInfoCompat.getLongVersionCode(this),
        signers = sigs.map { it.toCharsString() }.toSet()
    )
}

private data class DownloadedUpdate(val tag: String, val file: File)

private fun Activity.download(token: String, job: Job?): DownloadedUpdate? {
    val current = packageManager.readPackageIdentity(packageName)
    val release = latestRelease(token)
    val releaseCandidate = release?.let { rel ->
        val tag = rel.optString("tag_name")
        if (isUpdate(tag, current.versionName)) releaseApkDownload(rel, tag, token) else null
    }
    val devCandidate = latestDevApksCandidate(current.versionName, token)
    val source = when {
        releaseCandidate != null && devCandidate != null -> {
            if (isUpdate(devCandidate.tag, releaseCandidate.tag.removePrefix("v"))) devCandidate else releaseCandidate
        }
        releaseCandidate != null -> releaseCandidate
        devCandidate != null -> devCandidate
        else -> return null
    }

    val directory = File(cacheDir, "updates").apply { mkdirs() }
    val staging = File.createTempFile("kairos-", ".apk", directory)
    val apk = File(directory, APK_NAME)
    try {
        downloadApk(source, token, staging, job)
        job?.ensureActive()
        val next = packageManager.readArchiveIdentity(staging.path)
            ?: throw UpdateError("Android kann die heruntergeladene APK nicht lesen.")
        if (!next.isUpgradeOf(current, source.tag)) {
            throw UpdateError(
                "Signatur oder Version der APK (${source.tag}) passt nicht zur installierten App. " +
                    "Falls vorher eine ältere Test-Signatur installiert war, bitte einmalig manuell neu installieren."
            )
        }
        if (!staging.renameTo(apk)) throw UpdateError("Die APK konnte nicht gespeichert werden.")
        return DownloadedUpdate(source.tag, apk)
    } finally {
        staging.delete()
    }
}

internal fun Context.hasUpdateToken(): Boolean =
    runCatching { !UpdateToken(this).read().isNullOrBlank() }.getOrDefault(false)

internal fun Activity.editUpdateToken(onChanged: () -> Unit = {}) {
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSingleLine = true
        hint = "GitHub-Lesetoken (github_pat_…)"
    }
    val dialog = AlertDialog.Builder(this)
        .setTitle("Private GitHub-Updates")
        .setMessage("Ein Fine-grained Token mit Contents: Read-only für Maximilianus1110/Kairos eintragen.")
        .setView(input)
        .setNegativeButton("Abbrechen", null)
        .setNeutralButton("Token entfernen") { _, _ ->
            UpdateToken(this).clear()
            onChanged()
        }
        .setPositiveButton("Speichern", null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = input.text.toString().trim()
            if (!value.startsWith("github_pat_") || value.any(Char::isWhitespace)) {
                input.error = "Ein gültiges Fine-grained Token (github_pat_…) eingeben."
                return@setOnClickListener
            }
            try {
                UpdateToken(this).save(value)
                input.text.clear()
                dialog.dismiss()
                onChanged()
                Toast.makeText(this, "Token gespeichert. Jetzt Update prüfen.", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                input.error = "Token konnte nicht gespeichert werden."
            }
        }
        input.requestFocus()
    }
    dialog.show()
}

suspend fun Activity.checkUpdate(): String {
    return try {
        val token = withContext(Dispatchers.IO) { UpdateToken(this@checkUpdate).read() }
        if (token == null) {
            editUpdateToken()
            return "GitHub-Lesetoken einmalig hinterlegen."
        }
        val job = coroutineContext[Job]
        val downloaded = withContext(Dispatchers.IO) { download(token, job) }
            ?: return "Kairos TV ist aktuell (v${BuildConfig.VERSION_NAME})."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(android.net.Uri.parse("package:$packageName"))
            )
            return "Installation aus unbekannten Quellen erlauben und erneut auf „Update prüfen“ gehen."
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", downloaded.file)
        startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        "Update ${downloaded.tag} geladen – Installation am Fernseher bestätigen."
    } catch (e: CancellationException) {
        throw e
    } catch (e: UpdateError) {
        e.message.orEmpty()
    } catch (_: Exception) {
        "Update fehlgeschlagen. Verbindung prüfen oder GitHub-Token erneut hinterlegen."
    }
}
