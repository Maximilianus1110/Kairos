package de.kairos.mobile.ui.screens.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.kairos.mobile.BuildConfig
import de.kairos.mobile.R
import de.kairos.mobile.downloads.formatStorageBytes
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.components.KairosProgressBar
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.SourceSelectionMode
import de.kairos.tv.KairosDnsMode
import de.kairos.tv.checkChannelUpdate
import de.kairos.tv.editGitHubUpdateToken
import de.kairos.tv.hasGitHubUpdateToken
import de.kairos.tv.listUpdateBranches
import kotlinx.coroutines.launch

/**
 * Profil & Einstellungen gemäß DESIGN.md Abschnitt 7.6:
 * Klare Einstellungsgruppen (Wiedergabe, Speicher & Downloads, Netzwerk & DNS, Synchronisation & Katalog, xStream-Anbieter, App-Infos).
 */
@Composable
fun ProfileScreen(
    viewModel: ProfileViewModel,
    listState: LazyListState,
    onTmdbTokenUpdated: () -> Unit,
    onOpenTvTransfer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showTmdbDialog by remember { mutableStateOf(false) }
    var showTraktDialog by remember { mutableStateOf(false) }
    var confirmClearDownloads by remember { mutableStateOf(false) }
    var editingAccountProvider by remember { mutableStateOf<de.kairos.tv.ProviderDescriptor?>(null) }
    var providerEmailInput by remember { mutableStateOf("") }
    var providerPasswordInput by remember { mutableStateOf("") }
    var tmdbInput by remember { mutableStateOf("") }
    var traktClientIdInput by remember { mutableStateOf("") }
    var traktClientSecretInput by remember { mutableStateOf("") }

    val loginProviders = state.providers.filter { it.supportsAccountLogin }
    val enabledCount = state.providers.count { it.id !in state.settings.disabledProviderIds }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = KairosSpacing.ScreenHorizontal,
            end = KairosSpacing.ScreenHorizontal,
            top = KairosSpacing.Md,
            bottom = KairosSpacing.Xl
        ),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Lg)
    ) {
        item(key = "header") {
            Text(
                text = stringResource(R.string.profile_title),
                style = KairosTextStyles.ScreenTitle,
                color = KairosColors.TextPrimary
            )
        }

        // Profil-Karte
        item(key = "profile_card") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KairosShapes.Card)
                    .background(KairosColors.Surface)
                    .border(1.dp, KairosColors.Border, KairosShapes.Card)
                    .padding(KairosSpacing.Md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(KairosColors.BrandGradient),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = null,
                        tint = KairosColors.TextPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = stringResource(R.string.profile_local_name),
                        style = KairosTextStyles.SectionTitle,
                        color = KairosColors.TextPrimary
                    )
                    Text(
                        text = stringResource(
                            if (state.traktConnected) R.string.profile_trakt_connected
                            else R.string.profile_trakt_disconnected
                        ),
                        style = KairosTextStyles.Metadata,
                        color = if (state.traktConnected) KairosColors.Success else KairosColors.TextSecondary
                    )
                }
            }
        }

        // Gruppe: Wiedergabe
        item(key = "group_playback") {
            SettingsGroup(title = stringResource(R.string.profile_group_playback)) {
                SettingsToggleRow(
                    title = stringResource(R.string.profile_autoplay_title),
                    subtitle = stringResource(R.string.profile_autoplay_desc),
                    checked = state.settings.autoPlayNext,
                    onCheckedChange = viewModel::setAutoPlayNext
                )
                GroupDivider()
                SettingsToggleRow(
                    title = stringResource(R.string.profile_nightmode_title),
                    subtitle = stringResource(R.string.profile_nightmode_desc),
                    checked = state.settings.nightMode,
                    onCheckedChange = viewModel::setNightMode
                )
                GroupDivider()
                val askAlways = state.settings.sourceSelectionMode == SourceSelectionMode.ALWAYS_ASK
                SettingsToggleRow(
                    title = stringResource(R.string.profile_source_mode_title),
                    subtitle = stringResource(
                        if (askAlways) R.string.profile_source_mode_ask
                        else R.string.profile_source_mode_auto
                    ),
                    checked = askAlways,
                    onCheckedChange = { ask ->
                        viewModel.setSourceSelectionMode(
                            if (ask) SourceSelectionMode.ALWAYS_ASK else SourceSelectionMode.AUTO_PLAY
                        )
                    }
                )
            }
        }

        // Gruppe: Speicher & Downloads (DESIGN.md §7.6)
        item(key = "group_storage") {
            val summary = state.downloadStorageSummary
            val usedFormatted = formatStorageBytes(summary.usedBytes)
            val freeFormatted = formatStorageBytes(summary.availableDeviceBytes)
            val subtitleText = if (summary.totalCount > 0) usedFormatted else null

            SettingsGroup(
                title = stringResource(R.string.profile_group_storage),
                subtitle = subtitleText
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(KairosSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = null,
                            tint = if (summary.totalCount > 0) KairosColors.Primary else KairosColors.TextMuted,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.profile_storage_downloads_title),
                                style = KairosTextStyles.CardTitle,
                                color = KairosColors.TextPrimary
                            )
                            val countSummary = if (summary.totalCount == 0) {
                                stringResource(R.string.profile_storage_empty)
                            } else {
                                val base = stringResource(
                                    R.string.profile_storage_summary,
                                    summary.totalCount,
                                    usedFormatted
                                )
                                if (summary.activeCount > 0) {
                                    "$base · ${stringResource(R.string.download_storage_active_count, summary.activeCount)}"
                                } else {
                                    base
                                }
                            }
                            Text(
                                text = countSummary,
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextSecondary
                            )
                            Text(
                                text = stringResource(R.string.profile_storage_free, freeFormatted),
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextMuted
                            )
                        }
                    }

                    if (summary.usedBytes > 0L || summary.availableDeviceBytes > 0L) {
                        KairosProgressBar(
                            progress = summary.usageFraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KairosShapes.Chip)
                        )
                    }

                    if (summary.totalCount > 0) {
                        KairosSecondaryButton(
                            text = stringResource(R.string.profile_storage_clear_all),
                            icon = Icons.Outlined.DeleteOutline,
                            onClick = { confirmClearDownloads = true },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Gruppe: Netzwerk & DNS (DNS-over-HTTPS)
        item(key = "group_network") {
            SettingsGroup(
                title = stringResource(R.string.profile_group_network),
                subtitle = state.settings.dnsMode.label
            ) {
                Text(
                    text = stringResource(R.string.profile_dns_subtitle),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary,
                    modifier = Modifier.padding(
                        start = KairosSpacing.Md,
                        end = KairosSpacing.Md,
                        top = KairosSpacing.Sm,
                        bottom = KairosSpacing.Xs
                    )
                )
                KairosDnsMode.entries.forEachIndexed { index, mode ->
                    val selected = state.settings.dnsMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setDnsMode(mode) }
                            .padding(horizontal = KairosSpacing.Md, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = null,
                                tint = if (selected) KairosColors.PrimaryLight else KairosColors.TextMuted,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = mode.label,
                                style = KairosTextStyles.CardTitle,
                                color = if (selected) KairosColors.PrimaryLight else KairosColors.TextPrimary
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = KairosColors.PrimaryLight,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (index < KairosDnsMode.entries.lastIndex) {
                        GroupDivider()
                    }
                }
            }
        }

        // Gruppe: Synchronisation & Katalog
        item(key = "group_sync") {
            SettingsGroup(title = stringResource(R.string.profile_group_sync)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(KairosSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.profile_trakt_title),
                                style = KairosTextStyles.CardTitle,
                                color = KairosColors.TextPrimary
                            )
                            Text(
                                text = stringResource(
                                    if (state.traktConnected) R.string.profile_trakt_connected
                                    else R.string.profile_trakt_disconnected
                                ),
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextSecondary
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            tint = if (state.traktConnected) KairosColors.Success else KairosColors.TextMuted
                        )
                    }

                    state.traktDeviceCode?.let { code ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KairosShapes.Button)
                                .background(KairosColors.SurfaceElevated)
                                .border(1.dp, KairosColors.Primary, KairosShapes.Button)
                                .padding(KairosSpacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                        ) {
                            Text(
                                text = stringResource(R.string.profile_trakt_code_instruction, code.verificationUrl),
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextSecondary
                            )
                            Text(
                                text = code.userCode,
                                style = KairosTextStyles.ScreenTitle,
                                color = KairosColors.PrimaryLight
                            )
                            KairosPrimaryButton(
                                text = stringResource(R.string.profile_trakt_copy_open),
                                icon = Icons.Outlined.OpenInBrowser,
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("Trakt Code", code.userCode))
                                    Toast.makeText(context, "Code kopiert: ${code.userCode}", Toast.LENGTH_SHORT).show()
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code.verificationUrl)))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            TextButton(onClick = viewModel::cancelTraktConnect) {
                                Text(stringResource(R.string.action_cancel), color = KairosColors.TextSecondary)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
                        if (state.traktConnected) {
                            KairosSecondaryButton(
                                text = stringResource(R.string.profile_trakt_sync_now),
                                onClick = viewModel::syncTraktNow,
                                enabled = !state.traktBusy,
                                modifier = Modifier.weight(1f)
                            )
                            KairosSecondaryButton(
                                text = stringResource(R.string.profile_trakt_disconnect),
                                onClick = viewModel::disconnectTrakt,
                                enabled = !state.traktBusy,
                                modifier = Modifier.weight(1f)
                            )
                        } else {
                            KairosSecondaryButton(
                                text = stringResource(R.string.profile_trakt_connect),
                                onClick = { showTraktDialog = true },
                                enabled = !state.traktBusy,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    state.traktMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = KairosTextStyles.Metadata,
                            color = if ("erfolgreich" in msg.lowercase()) KairosColors.Success else KairosColors.Warning
                        )
                    }
                }

                GroupDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            tmdbInput = ""
                            showTmdbDialog = true
                        }
                        .padding(KairosSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            tint = KairosColors.Primary
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.profile_tmdb_title),
                                style = KairosTextStyles.CardTitle,
                                color = KairosColors.TextPrimary
                            )
                            val statusText = when {
                                state.settings.hasCustomTmdbToken -> stringResource(R.string.profile_tmdb_configured)
                                state.settings.hasEffectiveTmdbToken -> stringResource(R.string.profile_tmdb_dev_default)
                                else -> stringResource(R.string.profile_tmdb_missing)
                            }
                            Text(
                                text = statusText,
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextSecondary
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.profile_tmdb_change),
                        style = KairosTextStyles.Button,
                        color = KairosColors.Primary
                    )
                }

                state.tmdbMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.PrimaryLight,
                        modifier = Modifier.padding(start = KairosSpacing.Md, end = KairosSpacing.Md, bottom = KairosSpacing.Sm)
                    )
                }

                GroupDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenTvTransfer)
                        .padding(KairosSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Sync,
                            contentDescription = null,
                            tint = KairosColors.Primary
                        )
                        Column {
                            Text(
                                text = "An Kairos TV übertragen",
                                style = KairosTextStyles.CardTitle,
                                color = KairosColors.TextPrimary
                            )
                            Text(
                                text = "Tokens, Trakt, Logins & Einstellungen per WLAN senden",
                                style = KairosTextStyles.Metadata,
                                color = KairosColors.TextSecondary
                            )
                        }
                    }
                    Text(
                        text = "Senden",
                        style = KairosTextStyles.Button,
                        color = KairosColors.Primary
                    )
                }
            }
        }

        // Gruppe: Anbieter-Logins (für Seiten mit Login-Pflicht / geschützten Links)
        if (loginProviders.isNotEmpty()) {
            item(key = "group_provider_accounts") {
                SettingsGroup(
                    title = stringResource(R.string.profile_group_provider_accounts),
                    subtitle = stringResource(R.string.profile_provider_accounts_subtitle)
                ) {
                    loginProviders.forEachIndexed { index, provider ->
                        val savedEmail = state.settings.providerAccountEmails[provider.id]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    providerEmailInput = savedEmail.orEmpty()
                                    providerPasswordInput = ""
                                    editingAccountProvider = provider
                                }
                                .padding(KairosSpacing.Md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Key,
                                    contentDescription = null,
                                    tint = if (savedEmail != null) KairosColors.Success else KairosColors.TextMuted
                                )
                                Column {
                                    Text(
                                        text = provider.name,
                                        style = KairosTextStyles.CardTitle,
                                        color = KairosColors.TextPrimary
                                    )
                                    Text(
                                        text = savedEmail ?: stringResource(R.string.profile_provider_account_missing),
                                        style = KairosTextStyles.Metadata,
                                        color = if (savedEmail != null) KairosColors.Success else KairosColors.TextSecondary
                                    )
                                }
                            }
                            Text(
                                text = stringResource(
                                    if (savedEmail != null) R.string.profile_tmdb_change
                                    else R.string.profile_provider_account_login
                                ),
                                style = KairosTextStyles.Button,
                                color = KairosColors.Primary
                            )
                        }
                        if (index < loginProviders.lastIndex) {
                            GroupDivider()
                        }
                    }
                    state.providerAccountMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = KairosTextStyles.Metadata,
                            color = if ("geprüft" in msg.lowercase()) KairosColors.Success else KairosColors.Warning,
                            modifier = Modifier.padding(
                                start = KairosSpacing.Md,
                                end = KairosSpacing.Md,
                                bottom = KairosSpacing.Sm
                            )
                        )
                    }
                }
            }
        }

        // Gruppe: xStream-Anbieter
        item(key = "group_providers") {
            SettingsGroup(
                title = stringResource(R.string.profile_group_providers),
                subtitle = stringResource(R.string.profile_providers_subtitle, enabledCount, state.providers.size)
            ) {
                state.providers.forEachIndexed { index, provider ->
                    val isEnabled = provider.id !in state.settings.disabledProviderIds
                    SettingsToggleRow(
                        title = provider.name,
                        subtitle = stringResource(
                            if (provider.hasSeries) R.string.profile_provider_series_badge
                            else R.string.profile_provider_movies_badge
                        ),
                        checked = isEnabled,
                        onCheckedChange = { checked -> viewModel.toggleProvider(provider.id, checked) }
                    )
                    if (index < state.providers.lastIndex) {
                        GroupDivider()
                    }
                }
            }
        }

        // Gruppe: App-Updates & Branch-Kanal
        item(key = "group_updates") {
            val activity = remember(context) {
                var c = context
                while (c is android.content.ContextWrapper) {
                    if (c is android.app.Activity) break
                    c = c.baseContext
                }
                c as? android.app.Activity
            }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var hasGhToken by remember { mutableStateOf(context.hasGitHubUpdateToken()) }
            var availableBranches by remember { mutableStateOf(listOf("main", "dev")) }
            var updateBusy by remember { mutableStateOf(false) }
            var updateMessage by remember { mutableStateOf<String?>(null) }

            androidx.compose.runtime.LaunchedEffect(hasGhToken) {
                if (hasGhToken) {
                    availableBranches = context.listUpdateBranches()
                }
            }

            SettingsGroup(
                title = "App-Updates (GitHub Actions)",
                subtitle = "Branch: ${state.settings.updateBranch} · ${if (hasGhToken) "GitHub-Token hinterlegt" else "GitHub-Token fehlt"}"
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(KairosSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                    ) {
                        availableBranches.take(4).forEach { branch ->
                            val active = state.settings.updateBranch.equals(branch, ignoreCase = true)
                            val label = when (branch) {
                                "main" -> "main (Stabil)"
                                "dev" -> "dev (Vorschau)"
                                else -> branch
                            }
                            KairosSecondaryButton(
                                text = label,
                                onClick = {
                                    viewModel.setUpdateBranch(branch)
                                    updateMessage = "Update-Kanal auf Branch „$branch“ umgestellt."
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .then(
                                        if (active) Modifier.border(
                                            1.5.dp,
                                            KairosColors.Primary,
                                            KairosShapes.Button
                                        ) else Modifier
                                    )
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
                        KairosPrimaryButton(
                            text = if (updateBusy) "Prüfe ${state.settings.updateBranch}…" else "Update suchen",
                            loading = updateBusy,
                            enabled = !updateBusy && activity != null,
                            onClick = {
                                val host = activity ?: return@KairosPrimaryButton
                                scope.launch {
                                    updateBusy = true
                                    try {
                                        updateMessage = host.checkChannelUpdate(
                                            de.kairos.tv.KairosAppTarget.MOBILE,
                                            state.settings.updateBranch
                                        )
                                        hasGhToken = host.hasGitHubUpdateToken()
                                    } finally {
                                        updateBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        KairosSecondaryButton(
                            text = "GitHub-Token",
                            onClick = {
                                activity?.editGitHubUpdateToken {
                                    hasGhToken = context.hasGitHubUpdateToken()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    updateMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.PrimaryLight
                        )
                    }
                }
            }
        }

        // Gruppe: App-Informationen
        item(key = "group_about") {
            SettingsGroup(title = stringResource(R.string.profile_group_about)) {
                InfoRow(
                    label = stringResource(R.string.profile_version_label),
                    value = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                )
                GroupDivider()
                InfoRow(
                    label = stringResource(R.string.profile_license_label),
                    value = stringResource(R.string.profile_license_value)
                )
            }
        }
    }

    // TMDB-Token-Dialog
    if (showTmdbDialog) {
        AlertDialog(
            onDismissRequest = { if (!state.tmdbValidating) showTmdbDialog = false },
            containerColor = KairosColors.SurfaceElevated,
            title = {
                Text(
                    text = stringResource(R.string.profile_tmdb_title),
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
                    Text(
                        text = stringResource(R.string.setup_hint),
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary
                    )
                    if (state.settings.hasCustomTmdbToken) {
                        TextButton(
                            enabled = !state.tmdbValidating,
                            onClick = {
                                viewModel.clearTmdbToken()
                                showTmdbDialog = false
                                onTmdbTokenUpdated()
                            }
                        ) { Text("Eigenen Token entfernen") }
                    }
                    OutlinedTextField(
                        value = tmdbInput,
                        onValueChange = { tmdbInput = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text(stringResource(R.string.setup_token_placeholder), color = KairosColors.TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KairosColors.Primary,
                            unfocusedBorderColor = KairosColors.Border,
                            focusedTextColor = KairosColors.TextPrimary,
                            unfocusedTextColor = KairosColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                KairosPrimaryButton(
                    text = stringResource(R.string.action_save),
                    loading = state.tmdbValidating,
                    enabled = tmdbInput.isNotBlank(),
                    onClick = {
                        viewModel.saveTmdbToken(tmdbInput) {
                            showTmdbDialog = false
                            onTmdbTokenUpdated()
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showTmdbDialog = false },
                    enabled = !state.tmdbValidating
                ) {
                    Text(stringResource(R.string.action_cancel), color = KairosColors.TextSecondary)
                }
            }
        )
    }

    // Trakt-Zugangsdaten-Dialog (Client-ID + Client-Secret)
    if (showTraktDialog) {
        AlertDialog(
            onDismissRequest = { showTraktDialog = false },
            containerColor = KairosColors.SurfaceElevated,
            title = {
                Text(
                    text = stringResource(R.string.profile_trakt_connect),
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)) {
                    Text(
                        text = stringResource(R.string.profile_trakt_credentials_hint),
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = traktClientIdInput,
                        onValueChange = { traktClientIdInput = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.profile_trakt_client_id_hint), color = KairosColors.TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KairosColors.Primary,
                            unfocusedBorderColor = KairosColors.Border,
                            focusedTextColor = KairosColors.TextPrimary,
                            unfocusedTextColor = KairosColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = traktClientSecretInput,
                        onValueChange = { traktClientSecretInput = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text(stringResource(R.string.profile_trakt_client_secret_hint), color = KairosColors.TextMuted) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KairosColors.Primary,
                            unfocusedBorderColor = KairosColors.Border,
                            focusedTextColor = KairosColors.TextPrimary,
                            unfocusedTextColor = KairosColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                KairosPrimaryButton(
                    text = stringResource(R.string.profile_trakt_connect),
                    enabled = traktClientIdInput.isNotBlank(),
                    onClick = {
                        showTraktDialog = false
                        viewModel.startTraktConnect(traktClientIdInput.trim(), traktClientSecretInput.trim())
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showTraktDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = KairosColors.TextSecondary)
                }
            }
        )
    }

    editingAccountProvider?.let { provider ->
        val hasSaved = provider.id in state.settings.providerAccountEmails
        AlertDialog(
            onDismissRequest = { if (!state.providerAccountBusy) editingAccountProvider = null },
            containerColor = KairosColors.SurfaceElevated,
            title = {
                Text(
                    text = "${provider.name} – Account-Login",
                    color = KairosColors.TextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)) {
                    Text(
                        text = stringResource(R.string.profile_provider_account_dialog_hint),
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = providerEmailInput,
                        onValueChange = { providerEmailInput = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.profile_provider_account_email_hint)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KairosColors.Primary,
                            unfocusedBorderColor = KairosColors.Border,
                            focusedTextColor = KairosColors.TextPrimary,
                            unfocusedTextColor = KairosColors.TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = providerPasswordInput,
                        onValueChange = { providerPasswordInput = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        label = { Text(stringResource(R.string.profile_provider_account_password_hint)) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = KairosColors.Primary,
                            unfocusedBorderColor = KairosColors.Border,
                            focusedTextColor = KairosColors.TextPrimary,
                            unfocusedTextColor = KairosColors.TextPrimary
                        )
                    )
                }
            },
            confirmButton = {
                KairosPrimaryButton(
                    text = stringResource(R.string.action_save),
                    loading = state.providerAccountBusy,
                    enabled = providerEmailInput.isNotBlank() && providerPasswordInput.isNotBlank(),
                    onClick = {
                        viewModel.saveProviderAccount(
                            providerId = provider.id,
                            providerName = provider.name,
                            email = providerEmailInput,
                            password = providerPasswordInput
                        ) {
                            editingAccountProvider = null
                        }
                    }
                )
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
                    if (hasSaved) {
                        TextButton(
                            enabled = !state.providerAccountBusy,
                            onClick = {
                                viewModel.clearProviderAccount(provider.id, provider.name)
                                editingAccountProvider = null
                            }
                        ) {
                            Text(stringResource(R.string.action_clear), color = KairosColors.Error)
                        }
                    }
                    TextButton(
                        enabled = !state.providerAccountBusy,
                        onClick = { editingAccountProvider = null }
                    ) {
                        Text(stringResource(R.string.action_cancel), color = KairosColors.TextSecondary)
                    }
                }
            }
        )
    }

    if (confirmClearDownloads) {
        AlertDialog(
            onDismissRequest = { confirmClearDownloads = false },
            containerColor = KairosColors.SurfaceElevated,
            title = {
                Text(
                    text = stringResource(R.string.download_delete_all_confirm_title),
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
            },
            text = {
                Text(
                    text = stringResource(
                        R.string.download_delete_all_confirm_message,
                        formatStorageBytes(state.downloadStorageSummary.usedBytes)
                    ),
                    style = KairosTextStyles.Body,
                    color = KairosColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllDownloads()
                        confirmClearDownloads = false
                    }
                ) {
                    Text(
                        text = stringResource(R.string.download_delete_confirm_action),
                        style = KairosTextStyles.Button,
                        color = KairosColors.Error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearDownloads = false }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = KairosTextStyles.Button,
                        color = KairosColors.TextSecondary
                    )
                }
            }
        )
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.SemiBold),
                color = KairosColors.TextMuted,
                modifier = Modifier.semantics { heading() }
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.Primary
                )
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(KairosShapes.Card)
                .background(KairosColors.Surface)
                .border(1.dp, KairosColors.Border.copy(alpha = 0.7f), KairosShapes.Card),
            content = content
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = KairosSpacing.Md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = KairosTextStyles.CardTitle,
                color = KairosColors.TextPrimary
            )
            Text(
                text = subtitle,
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = KairosColors.TextPrimary,
                checkedTrackColor = KairosColors.Primary,
                uncheckedThumbColor = KairosColors.TextSecondary,
                uncheckedTrackColor = KairosColors.SurfaceElevated,
                uncheckedBorderColor = KairosColors.Border
            )
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = KairosSpacing.Md, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = KairosTextStyles.CardTitle, color = KairosColors.TextPrimary)
        Text(text = value, style = KairosTextStyles.Metadata, color = KairosColors.TextSecondary)
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = KairosColors.Border.copy(alpha = 0.55f),
        modifier = Modifier.padding(horizontal = KairosSpacing.Md)
    )
}
