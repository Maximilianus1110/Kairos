package de.kairos.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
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

private fun release(token: String): JSONObject? {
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

private data class ApkDownload(val url: URL, val accept: String, val size: Long)

private fun apkDownload(release: JSONObject, tag: String, token: String): ApkDownload {
    val assets = release.getJSONArray("assets")
    val asset = (0 until assets.length()).map(assets::getJSONObject).singleOrNull {
        it.optString("name") == APK_NAME && it.optString("state") == "uploaded"
    }
    if (asset != null) {
        val id = asset.getLong("id")
        if (id <= 0) throw UpdateError("Ungültige APK-Angaben im Release.")
        return ApkDownload(URL("$REPO_API/releases/assets/$id"), "application/octet-stream", asset.getLong("size"))
    }

    val content = URL("$REPO_API/contents/$tag/$APK_NAME?ref=dev-apks")
    val metadata = connect(content, "application/vnd.github+json", token)
    try {
        if (metadata.responseCode == 404) throw UpdateError("Dieses Release enthält keine Kairos.apk.")
        if (metadata.responseCode != 200) githubError(metadata.responseCode)
        val file = JSONObject(metadata.inputStream.bufferedReader().use { it.readText() })
        if (file.optString("type") != "file") throw UpdateError("Ungültige APK-Angaben im Release.")
        return ApkDownload(content, "application/vnd.github.raw+json", file.getLong("size"))
    } finally {
        metadata.disconnect()
    }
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
private fun Activity.download(token: String, job: Job?): File? {
    val current = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
    val release = release(token) ?: return null
    val tag = release.getString("tag_name")
    if (!isUpdate(tag, current.versionName.orEmpty())) return null
    val source = apkDownload(release, tag, token)
    val directory = File(cacheDir, "updates").apply { mkdirs() }
    val staging = File.createTempFile("kairos-", ".apk", directory)
    val apk = File(directory, APK_NAME)
    try {
        downloadApk(source, token, staging, job)
        job?.ensureActive()
        val next = packageManager.getPackageArchiveInfo(staging.path, PackageManager.GET_SIGNATURES)
            ?: throw UpdateError("Android kann die heruntergeladene APK nicht lesen.")
        if (next.packageName != packageName || next.versionName != tag.removePrefix("v") ||
            PackageInfoCompat.getLongVersionCode(next) <= PackageInfoCompat.getLongVersionCode(current)
        ) throw UpdateError("Paket oder Version der APK passt nicht.")
        if (current.signatures.isNullOrEmpty() || !current.signatures.contentEquals(next.signatures)) {
            throw UpdateError("Die APK hat eine andere Signatur als deine installierte Version.")
        }
        if (!staging.renameTo(apk)) throw UpdateError("Die APK konnte nicht gespeichert werden.")
        return apk
    } finally {
        staging.delete()
    }
}

internal fun Activity.editUpdateToken() {
    val input = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        isSingleLine = true
        hint = "GitHub-Lesetoken"
    }
    val dialog = AlertDialog.Builder(this)
        .setTitle("Private GitHub-Updates")
        .setMessage("Ein Fine-grained Token mit Contents: Read-only für Maximilianus1110/Kairos eintragen.")
        .setView(input)
        .setNegativeButton("Abbrechen", null)
        .setNeutralButton("Token entfernen") { _, _ ->
            UpdateToken(this).clear()
        }
        .setPositiveButton("Speichern", null)
        .create()
    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = input.text.toString().trim()
            if (!value.startsWith("github_pat_") || value.any(Char::isWhitespace)) {
                input.error = "Ein gültiges Fine-grained Token eingeben."
                return@setOnClickListener
            }
            try {
                UpdateToken(this).save(value)
                input.text.clear()
                dialog.dismiss()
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
        val apk = withContext(Dispatchers.IO) { download(token, job) }
            ?: return "Keine neuere Veröffentlichung gefunden."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(android.net.Uri.parse("package:$packageName")))
            return "Installation für Kairos erlauben und danach erneut auf „Update prüfen“ gehen."
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        "Installation am Fernseher bestätigen."
    } catch (e: CancellationException) {
        throw e
    } catch (e: UpdateError) {
        e.message.orEmpty()
    } catch (_: Exception) {
        "Update fehlgeschlagen. Verbindung prüfen oder GitHub-Token erneut hinterlegen."
    }
}
