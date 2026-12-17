package de.kairos.tv

import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MainActivity.TvPreferences(
    modifier: Modifier,
    sync: AndroidSyncRepository,
    metadata: TvMetadata,
    settings: TvSettings,
    autoplay: Boolean,
    onSettingsChanged: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val connected by sync.traktConnected.collectAsState()
    var updateInProgress by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            notice = try {
                withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use { it.write(settings.export()) }
                }
                "Einstellungen gespeichert."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Datei konnte nicht gespeichert werden."
            }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            notice = try {
                val value = withContext(Dispatchers.IO) {
                    checkNotNull(contentResolver.openInputStream(uri)).use { input ->
                        val buffer = ByteArray(4_097)
                        var used = 0
                        while (used < buffer.size) {
                            val count = input.read(buffer, used, buffer.size - used)
                            if (count < 0) break
                            used += count
                        }
                        require(used < buffer.size)
                        String(buffer, 0, used, Charsets.UTF_8)
                    }
                }
                settings.import(value)
                onSettingsChanged()
                "Einstellungen übernommen."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Die Datei enthält keine gültigen Kairos-Einstellungen."
            }
        }
    }

    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TvLabel("Einstellungen", 32)
        TvLabel("WIEDERGABE", 12, color = tvMuted)
        TvButton(if (autoplay) "Nächste Folge automatisch starten · Ein" else "Nächste Folge automatisch starten · Aus") {
            settings.autoPlay = !autoplay
            onSettingsChanged()
        }
        TvLabel("WATCHLIST UND WEITERSCHAUEN", 12, color = tvMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(if (connected) "Trakt aktualisieren" else "Trakt verbinden") {
                if (connecting) return@TvButton
                if (connected) scope.launch {
                    connecting = true
                    try {
                        sync.refreshTrakt()
                        notice = "Trakt aktualisiert."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        notice = "Trakt ist derzeit nicht erreichbar."
                    } finally {
                        connecting = false
                    }
                } else promptForValue("Trakt verbinden", "Öffentliche Client-ID deiner Trakt-App", secret = false) { client ->
                    if (client.isNotBlank()) scope.launch {
                        connecting = true
                        try {
                            val code = sync.beginTrakt(client)
                            val dialog = AlertDialog.Builder(this@TvPreferences)
                                .setTitle("Trakt verbinden")
                                .setMessage("${code.verificationUrl}\n\nCode: ${code.userCode}\n\nÖffne die Adresse am Handy und bestätige den Code.")
                                .setNegativeButton("Abbrechen", null)
                                .create()
                            val job = coroutineContext[kotlinx.coroutines.Job]
                            dialog.setOnCancelListener { job?.cancel() }
                            dialog.setOnDismissListener { job?.cancel() }
                            dialog.show()
                            try {
                                sync.connectTrakt(client, code)
                                notice = "Trakt verbunden."
                            } finally {
                                dialog.setOnDismissListener(null)
                                dialog.dismiss()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            notice = "Trakt konnte nicht verbunden werden. Client-ID und Verbindung prüfen."
                        } finally {
                            connecting = false
                        }
                    }
                }
            }
            if (connected) TvButton("Trakt trennen") {
                scope.launch {
                    sync.disconnectTrakt()
                    notice = "Trakt getrennt."
                }
            }
            TvButton("TMDB", onClick = {
                promptForValue("The Movie Database", "TMDB API Read Access Token. Leeres Feld entfernt den Token.", secret = true) {
                    scope.launch {
                        notice = try {
                            withContext(Dispatchers.IO) { metadata.setToken(it) }
                            if (it.isBlank()) "TMDB-Token entfernt." else "TMDB-Token gespeichert."
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            "TMDB-Token konnte nicht gespeichert werden."
                        }
                    }
                }
            })
        }

        TvLabel("DATEIEN", 12, color = tvMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Einstellungen exportieren") {
                try { export.launch("Kairos-Einstellungen.json") } catch (_: android.content.ActivityNotFoundException) {
                    notice = "Auf diesem Gerät ist kein Dateidialog verfügbar."
                }
            }
            TvButton("Einstellungen importieren") {
                try { import.launch(arrayOf("application/json", "text/plain")) } catch (_: android.content.ActivityNotFoundException) {
                    notice = "Auf diesem Gerät ist kein Dateidialog verfügbar."
                }
            }
        }
        TvLabel("KAIROS AKTUALISIEREN", 12, color = tvMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(if (updateInProgress) "Prüfe …" else "Update prüfen") {
                if (!updateInProgress) scope.launch {
                    updateInProgress = true
                    try { notice = checkUpdate() } finally { updateInProgress = false }
                }
            }
            TvButton("GitHub-Token") { editUpdateToken() }
        }
        if (notice.isNotBlank()) TvLabel(notice, 15, color = tvMuted, lines = 3)
    }
}

private fun Context.promptForValue(title: String, message: String, secret: Boolean, onSave: (String) -> Unit) {
    val input = EditText(this).apply {
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
    AlertDialog.Builder(this).setTitle(title).setMessage(message).setView(input)
        .setNegativeButton("Abbrechen", null)
        .setPositiveButton("Speichern") { _, _ ->
            val value = input.text.toString().trim()
            input.text.clear()
            onSave(value)
        }.show()
}
