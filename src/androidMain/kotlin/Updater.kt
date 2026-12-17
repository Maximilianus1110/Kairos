package de.kairos.tv

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val REPO = "Maximilianus1110/Kairos-Releases"

private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
    connectTimeout = 10000
    readTimeout = 30000
    setRequestProperty("User-Agent", "Kairos-TV")
}

@Suppress("DEPRECATION")
private fun Activity.download(): File? {
    val current = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
    val api = connect("https://api.github.com/repos/$REPO/releases/latest")
    val release = try {
        if (api.responseCode == 404) return null
        JSONObject(api.inputStream.bufferedReader().use { it.readText() })
    } finally { api.disconnect() }
    val tag = release.getString("tag_name")
    if (!isUpdate(tag, current.versionName.orEmpty())) return null
    val apk = File(cacheDir, "updates/Kairos.apk")
    apk.parentFile!!.mkdirs()
    val asset = connect("https://github.com/$REPO/releases/download/$tag/Kairos.apk")
    try {
        asset.inputStream.use { input ->
            apk.outputStream().use { output ->
                val buffer = ByteArray(32768)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 150_000_000)
                    output.write(buffer, 0, count)
                }
            }
        }
        val next = requireNotNull(packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES))
        require(next.packageName == packageName && next.versionCode > current.versionCode)
        require(next.versionName == tag.removePrefix("v"))
        require(!current.signatures.isNullOrEmpty() && current.signatures.contentEquals(next.signatures))
        return apk
    } catch (e: Exception) {
        apk.delete()
        throw e
    } finally { asset.disconnect() }
}

suspend fun Activity.checkUpdate(): String {
    return try {
        val apk = withContext(Dispatchers.IO) { download() } ?: return "Keine neuere Veröffentlichung gefunden."
        val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        "Installation am Fernseher bestätigen."
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "Update fehlgeschlagen. Verbindung, Signatur und Installationsrechte prüfen."
    }
}
