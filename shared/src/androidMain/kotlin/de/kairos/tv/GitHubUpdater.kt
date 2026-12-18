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
private const val LEGACY_TV_APK_NAME = "Kairos.apk"
private const val MAX_APK_SIZE = 150_000_000L

enum class KairosAppTarget(val manifestFile: String, val localApkName: String) {
    TV("tv.json", "Kairos-TV-update.apk"),
    MOBILE("mobile.json", "Kairos-Mobile-update.apk")
}

private class GitHubUpdateError(message: String) : IOException(message)

private data class ChannelManifest(
    val branch: String,
    val versionName: String,
    val versionCode: Long,
    val commitSha: String,
    val commitMessage: String,
    val apkPath: String,
    val apkSize: Long
)

private data class DownloadPlan(
    val label: String,
    val url: URL,
    val accept: String,
    val size: Long,
    val expectedVersionCode: Long?,
    val legacyReleaseTag: String?
)

private fun openGitHub(url: URL, accept: String, token: String? = null) =
    (url.openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Kairos-Updater")
        setRequestProperty("Accept", accept)
        if (token != null) {
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
    }

private fun throwGitHubError(code: Int): Nothing = throw GitHubUpdateError(
    when (code) {
        401, 403, 404 -> "GitHub-Zugriff fehlgeschlagen. Lesetoken und Repo-Zugriff prüfen."
        429 -> "GitHub begrenzt gerade die Anfragen. Bitte später erneut prüfen."
        else -> "GitHub-Anfrage fehlgeschlagen (HTTP $code)."
    }
)

private fun sanitizeBranchSlug(raw: String): String =
    raw.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "-").ifBlank { "main" }

private fun fetchChannelManifest(channel: String, target: KairosAppTarget, token: String): ChannelManifest? {
    val slug = sanitizeBranchSlug(channel)
    val url = URL("$REPO_API/contents/channels/$slug/${target.manifestFile}?ref=dev-apks")
    val connection = openGitHub(url, "application/vnd.github.raw+json", token)
    return try {
        when (val code = connection.responseCode) {
            200 -> {
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val versionCode = json.optLong("versionCode", 0L)
                val apkPath = json.optString("apkPath").trim()
                val apkSize = json.optLong("apkSize", 0L)
                if (versionCode <= 0L || apkPath.isBlank() || apkSize !in 1..MAX_APK_SIZE) return null
                ChannelManifest(
                    branch = json.optString("branch").ifBlank { slug },
                    versionName = json.optString("versionName").ifBlank { versionCode.toString() },
                    versionCode = versionCode,
                    commitSha = json.optString("commitSha"),
                    commitMessage = json.optString("commitMessage"),
                    apkPath = apkPath,
                    apkSize = apkSize
                )
            }
            404 -> null
            else -> throwGitHubError(code)
        }
    } finally {
        connection.disconnect()
    }
}

private fun fetchLegacyTvReleasePlan(currentVersion: String, token: String): DownloadPlan? {
    val relConn = openGitHub(URL("$REPO_API/releases/latest"), "application/vnd.github+json", token)
    val release = try {
        when (val code = relConn.responseCode) {
            200 -> JSONObject(relConn.inputStream.bufferedReader().use { it.readText() })
            404 -> return null
            else -> throwGitHubError(code)
        }
    } finally {
        relConn.disconnect()
    }

    val tag = release.optString("tag_name")
    if (!isUpdate(tag, currentVersion)) return null

    val contentUrl = URL("$REPO_API/contents/$tag/$LEGACY_TV_APK_NAME?ref=dev-apks")
    val metaConn = openGitHub(contentUrl, "application/vnd.github+json", token)
    return try {
        if (metaConn.responseCode != 200) return null
        val file = JSONObject(metaConn.inputStream.bufferedReader().use { it.readText() })
        val size = file.optLong("size", 0L)
        if (file.optString("type") != "file" || size <= 0L) return null
        DownloadPlan(
            label = "main · $tag",
            url = contentUrl,
            accept = "application/vnd.github.raw+json",
            size = size,
            expectedVersionCode = null,
            legacyReleaseTag = tag
        )
    } finally {
        metaConn.disconnect()
    }
}

private fun downloadPlanFile(plan: DownloadPlan, token: String, output: File, job: Job?) {
    val expectedSize = plan.size
    if (expectedSize !in 1..MAX_APK_SIZE) throw GitHubUpdateError("Die angegebene APK-Größe ist ungültig.")
    var url = plan.url
    repeat(4) { hop ->
        val connection = openGitHub(url, plan.accept, if (hop == 0) token else null)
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
                                if (total > expectedSize) throw GitHubUpdateError("Die APK-Größe stimmt nicht.")
                                target.write(buffer, 0, count)
                            }
                            if (total != expectedSize) throw GitHubUpdateError("Die APK wurde unvollständig geladen.")
                        }
                    }
                    return
                }
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location")
                        ?: throw GitHubUpdateError("GitHub hat keine Download-Adresse geliefert.")
                    url = URL(url, location)
                    val host = url.host.lowercase()
                    if (url.protocol != "https" || url.userInfo != null ||
                        (url.port != -1 && url.port != 443) ||
                        (host != "githubusercontent.com" && !host.endsWith(".githubusercontent.com"))
                    ) throw GitHubUpdateError("Unerwartete GitHub-Download-Adresse.")
                }
                else -> throwGitHubError(code)
            }
        } finally {
            connection.disconnect()
        }
    }
    throw GitHubUpdateError("Zu viele Weiterleitungen beim APK-Download.")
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

fun Context.hasGitHubUpdateToken(): Boolean =
    runCatching { !UpdateToken(this).read().isNullOrBlank() }.getOrDefault(false)

/**
 * Listet verfügbare Update-Branches aus `dev-apks/channels/` (immer mindestens `main` und `dev`).
 */
suspend fun Context.listUpdateBranches(): List<String> = withContext(Dispatchers.IO) {
    val defaults = listOf("main", "dev")
    val token = runCatching { UpdateToken(this@listUpdateBranches).read() }.getOrNull()
        ?.takeIf(String::isNotBlank)
        ?: return@withContext defaults

    val discovered = runCatching {
        val conn = openGitHub(URL("$REPO_API/contents/channels?ref=dev-apks"), "application/vnd.github+json", token)
        try {
            if (conn.responseCode != 200) return@runCatching emptyList<String>()
            val array = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            (0 until array.length())
                .map(array::getJSONObject)
                .filter { it.optString("type") == "dir" }
                .mapNotNull { it.optString("name").trim().takeIf(String::isNotBlank) }
        } finally {
            conn.disconnect()
        }
    }.getOrDefault(emptyList())

    (defaults + discovered.sorted()).distinct()
}

fun Activity.editGitHubUpdateToken(onChanged: () -> Unit = {}) {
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
                Toast.makeText(this, "GitHub-Token gespeichert.", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                input.error = "Token konnte nicht gespeichert werden."
            }
        }
        input.requestFocus()
    }
    dialog.show()
}

private data class PreparedApk(val label: String, val file: File)

/**
 * Prüft den gewählten Branch-Kanal (z. B. `main` oder `dev`) auf ein neueres Build,
 * prüft Signatur + VersionCode und startet die Android-Installation.
 */
suspend fun Activity.checkChannelUpdate(target: KairosAppTarget, branch: String): String {
    val selectedBranch = sanitizeBranchSlug(branch)
    return try {
        val token = withContext(Dispatchers.IO) { UpdateToken(this@checkChannelUpdate).read() }
        if (token.isNullOrBlank()) {
            editGitHubUpdateToken()
            return "GitHub-Lesetoken einmalig hinterlegen."
        }
        val job = coroutineContext[Job]
        val current = packageManager.readPackageIdentity(packageName)

        val outcome = withContext(Dispatchers.IO) {
            val manifest = fetchChannelManifest(selectedBranch, target, token)
            val plan: DownloadPlan = when {
                manifest != null && manifest.versionCode > current.versionCode -> {
                    val shortLabel = buildString {
                        append("$selectedBranch · v${manifest.versionName}")
                        if (manifest.commitSha.isNotBlank()) append(" (${manifest.commitSha})")
                    }
                    DownloadPlan(
                        label = shortLabel,
                        url = URL("$REPO_API/contents/${manifest.apkPath}?ref=dev-apks"),
                        accept = "application/vnd.github.raw+json",
                        size = manifest.apkSize,
                        expectedVersionCode = manifest.versionCode,
                        legacyReleaseTag = null
                    )
                }
                manifest != null -> {
                    return@withContext "Aktuell auf Branch „$selectedBranch“ " +
                        "(Installiert: v${current.versionName} #${current.versionCode}, " +
                        "Branch: v${manifest.versionName} #${manifest.versionCode})."
                }
                selectedBranch == "main" && target == KairosAppTarget.TV -> {
                    fetchLegacyTvReleasePlan(current.versionName, token)
                        ?: return@withContext "Kairos TV ist aktuell auf Branch „main“ (v${current.versionName})."
                }
                else -> {
                    return@withContext "Noch kein Build für Branch „$selectedBranch“ vorhanden. " +
                        "Sobald GitHub Actions durchgelaufen ist, erscheint das Update automatisch hier."
                }
            }

            val dir = File(cacheDir, "updates").apply { mkdirs() }
            val staging = File.createTempFile("kairos-upd-", ".apk", dir)
            val finalApk = File(dir, target.localApkName)
            try {
                downloadPlanFile(plan, token, staging, job)
                job?.ensureActive()
                val next = packageManager.readArchiveIdentity(staging.path)
                    ?: throw GitHubUpdateError("Android kann die heruntergeladene APK nicht lesen.")
                val valid = when {
                    plan.expectedVersionCode != null -> next.isChannelUpgradeOf(current, plan.expectedVersionCode)
                    plan.legacyReleaseTag != null -> next.isUpgradeOf(current, plan.legacyReleaseTag)
                    else -> false
                }
                if (!valid) {
                    throw GitHubUpdateError(
                        "Signatur oder Version (${plan.label}) passt nicht zur installierten App. " +
                            "Falls eine ältere Test-Signatur installiert war, bitte einmalig manuell neu installieren."
                    )
                }
                if (!staging.renameTo(finalApk)) {
                    throw GitHubUpdateError("Die APK konnte nicht zwischengespeichert werden.")
                }
                PreparedApk(plan.label, finalApk)
            } finally {
                staging.delete()
            }
        }

        if (outcome is String) return outcome
        val prepared = outcome as PreparedApk

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            startActivity(
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData(android.net.Uri.parse("package:$packageName"))
            )
            return "Installation aus unbekannten Quellen erlauben und danach erneut prüfen."
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", prepared.file)
        startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        "Update ${prepared.label} geladen – Installation bestätigen."
    } catch (e: CancellationException) {
        throw e
    } catch (e: GitHubUpdateError) {
        e.message.orEmpty()
    } catch (_: Exception) {
        "Update fehlgeschlagen. Verbindung prüfen oder GitHub-Token erneut hinterlegen."
    }
}
