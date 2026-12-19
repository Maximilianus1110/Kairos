package de.kairos.mobile.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kairos.mobile.KairosAppContainer
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.ProviderAccountTransfer
import de.kairos.shared.model.TvSetupApiResponse
import de.kairos.shared.model.TvSetupLink
import de.kairos.shared.model.TvSetupTransferPayload
import de.kairos.tv.UpdateToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Dialog zur lokalen WLAN-Übertragung von Tokens, Trakt-Login, Anbieter-Logins und Einstellungen
 * aus Kairos Mobile direkt an Kairos TV (ausgelöst per QR-Code-Deep-Link oder manuell im Profil).
 */
@Composable
fun TvSetupTransferDialog(
    container: KairosAppContainer,
    initialTvUrl: String?,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings = remember(container) { container.preferences.state.value }

    // Lokale Daten aus Kairos Mobile einmalig für die Vorschau auslesen
    val localData = remember(container) {
        val tmdb = if (settings.hasCustomTmdbToken) container.preferences.effectiveTmdbToken() else null
        val trakt = container.sync.exportTraktCredentials()
        val github = runCatching { UpdateToken(container.appContext).read()?.trim()?.takeIf(String::isNotBlank) }.getOrNull()
        val accounts = settings.providerAccountEmails.keys.mapNotNull { id ->
            container.preferences.readProviderCredentials(id)?.let { creds ->
                ProviderAccountTransfer(id, creds.email, creds.password)
            }
        }
        LocalTransferData(
            tmdbToken = tmdb,
            traktCredentials = trakt,
            githubToken = github,
            providerAccounts = accounts
        )
    }

    var urlInput by remember(initialTvUrl) { mutableStateOf(initialTvUrl.orEmpty()) }
    var includeTokens by remember { mutableStateOf(true) }
    var includeProviderLogins by remember { mutableStateOf(localData.providerAccounts.isNotEmpty()) }
    var includeSettings by remember { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var response by remember { mutableStateOf<TvSetupApiResponse?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val validatedUrl = TvSetupLink.extractTvSetupUrl(urlInput)
    val targetHost = validatedUrl?.let { runCatching { URI(it).host }.getOrNull() }

    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        containerColor = KairosColors.SurfaceElevated,
        title = {
            Text(
                text = "An Kairos TV übertragen",
                color = KairosColors.TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)) {
                if (initialTvUrl != null && targetHost != null) {
                    Text(
                        text = "Kairos TV im lokalen WLAN erkannt ($targetHost). Ausgewählte Daten werden direkt verschlüsselt auf den Fernseher übertragen.",
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary
                    )
                } else {
                    Text(
                        text = "Gib die Setup-Adresse vom Kairos-TV-Bildschirm ein (oder scanne einfach den QR-Code am Fernseher).",
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it; errorText = null },
                        singleLine = true,
                        label = { Text("TV-Setup-URL") },
                        placeholder = { Text("http://192.168.1.20:12345/s/abc123") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KairosColors.Primary,
                            unfocusedBorderColor = KairosColors.Border,
                            focusedTextColor = KairosColors.TextPrimary,
                            unfocusedTextColor = KairosColors.TextPrimary
                        )
                    )
                }

                // Übersicht der aus der App ausgelesenen Daten
                val tokenSummary = buildList {
                    if (!localData.tmdbToken.isNullOrBlank()) add("TMDB-Token")
                    if (localData.traktCredentials != null) add("Trakt-Konto")
                    if (!localData.githubToken.isNullOrBlank()) add("GitHub-Token")
                }.joinToString(", ").ifBlank { "Keine hinterlegt" }

                TransferOptionRow(
                    title = "Tokens & Trakt",
                    subtitle = tokenSummary,
                    checked = includeTokens,
                    enabled = !sending && tokenSummary != "Keine hinterlegt",
                    onCheckedChange = { includeTokens = it }
                )

                val loginSummary = localData.providerAccounts
                    .joinToString(", ") { "${it.providerId.replaceFirstChar(Char::uppercase)} (${it.email})" }
                    .ifBlank { "Keine Anbieter-Logins hinterlegt" }

                TransferOptionRow(
                    title = "Anbieter-Logins",
                    subtitle = loginSummary,
                    checked = includeProviderLogins,
                    enabled = !sending && localData.providerAccounts.isNotEmpty(),
                    onCheckedChange = { includeProviderLogins = it }
                )

                TransferOptionRow(
                    title = "Einstellungen",
                    subtitle = "${settings.dnsMode.label.substringBefore(" (")}, Branch ${settings.updateBranch}, Wiedergabe & Anbieter",
                    checked = includeSettings,
                    enabled = !sending,
                    onCheckedChange = { includeSettings = it }
                )

                errorText?.let { err ->
                    Text(
                        text = err,
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.Error
                    )
                }

                response?.let { res ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KairosShapes.Button)
                            .background(KairosColors.Surface)
                            .border(
                                1.dp,
                                if (res.ok) KairosColors.Success.copy(alpha = 0.65f) else KairosColors.Warning.copy(alpha = 0.65f),
                                KairosShapes.Button
                            )
                            .padding(KairosSpacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (res.ok) "Übertragung abgeschlossen" else "Übertragung mit Hinweisen",
                            style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.SemiBold),
                            color = if (res.ok) KairosColors.Success else KairosColors.Warning
                        )
                        res.messages.forEach { msg ->
                            Text(
                                text = msg,
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (response?.ok == true) {
                KairosPrimaryButton(
                    text = "Fertig",
                    onClick = onDismiss
                )
            } else {
                KairosPrimaryButton(
                    text = "Jetzt senden",
                    loading = sending,
                    enabled = validatedUrl != null && (includeTokens || includeProviderLogins || includeSettings),
                    onClick = {
                        val target = validatedUrl ?: run {
                            errorText = "Bitte eine gültige lokale WLAN-URL von Kairos TV eingeben."
                            return@KairosPrimaryButton
                        }
                        val payload = TvSetupTransferPayload(
                            tmdbToken = if (includeTokens) localData.tmdbToken else null,
                            githubToken = if (includeTokens) localData.githubToken else null,
                            traktCredentials = if (includeTokens) localData.traktCredentials else null,
                            providerAccounts = if (includeProviderLogins) localData.providerAccounts else emptyList(),
                            updateBranch = if (includeSettings) settings.updateBranch else null,
                            dnsMode = if (includeSettings) settings.dnsMode.name else null,
                            autoPlayNext = if (includeSettings) settings.autoPlayNext else null,
                            nightMode = if (includeSettings) settings.nightMode else null,
                            playbackSpeed = if (includeSettings) settings.playbackSpeed else null,
                            sourceSelectionMode = if (includeSettings) settings.sourceSelectionMode.name else null,
                            disabledProviderIds = if (includeSettings) settings.disabledProviderIds.toList() else null
                        )
                        scope.launch {
                            sending = true
                            errorText = null
                            response = null
                            val result = sendPayloadToTv(target, payload)
                            sending = false
                            result.fold(
                                onSuccess = { response = it },
                                onFailure = { err ->
                                    errorText = err.message ?: "Verbindung zum Fernseher fehlgeschlagen. Sind beide im selben WLAN?"
                                }
                            )
                        }
                    }
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !sending, onClick = onDismiss) {
                Text("Schließen", color = KairosColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun TransferOptionRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Button)
            .background(KairosColors.Surface)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Checkbox(
            checked = checked && enabled,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = KairosColors.Primary,
                uncheckedColor = KairosColors.TextMuted
            )
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = KairosTextStyles.CardTitle,
                color = if (enabled) KairosColors.TextPrimary else KairosColors.TextMuted
            )
            Text(
                text = subtitle,
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextSecondary
            )
        }
    }
}

private data class LocalTransferData(
    val tmdbToken: String?,
    val traktCredentials: de.kairos.shared.model.TraktTransferCredentials?,
    val githubToken: String?,
    val providerAccounts: List<ProviderAccountTransfer>
)

private val tvTransferClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
}

private suspend fun sendPayloadToTv(
    tvSetupUrl: String,
    payload: TvSetupTransferPayload
): Result<TvSetupApiResponse> = withContext(Dispatchers.IO) {
    runCatching {
        val apiUrl = "${tvSetupUrl.trimEnd('/')}/api"
        val body = payload.toJson().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(apiUrl)
            .post(body)
            .build()
        tvTransferClient.newCall(request).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            val parsed = TvSetupApiResponse.fromJson(raw)
            if (res.isSuccessful && parsed != null) {
                parsed
            } else {
                error(parsed?.messages?.firstOrNull() ?: "Kairos TV antwortete mit HTTP ${res.code}.")
            }
        }
    }
}
