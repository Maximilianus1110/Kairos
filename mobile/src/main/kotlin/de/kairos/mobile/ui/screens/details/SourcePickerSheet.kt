package de.kairos.mobile.ui.screens.details

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.KairosBottomSheet
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.ProviderCheckOutcome
import de.kairos.shared.model.ProviderCheckResult
import de.kairos.shared.model.ResolvedMediaSource
import de.kairos.shared.model.SourceResolutionUpdate

/**
 * Quellenwahl-Bottom-Sheet gemäß DESIGN.md Abschnitt 7.7:
 * Titel & Poster als kompakter Kontext, Liste tatsächlich aufgelöster xStream-Quellen
 * sowie ein transparenter Anbieter-Status zur schnellen Fehlerdiagnose.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePickerSheet(
    title: String,
    posterUrl: String?,
    update: SourceResolutionUpdate,
    onSelectSource: (ResolvedMediaSource) -> Unit,
    onDownloadSource: ((ResolvedMediaSource) -> Unit)? = null,
    onRetry: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var statusExpanded by remember { mutableStateOf(false) }
    var activeVerificationUrl by remember { mutableStateOf<String?>(null) }
    var activeVerificationLabel by remember { mutableStateOf("") }
    val showStatusDetails = statusExpanded || (!update.isLoading && update.sources.isEmpty())

    KairosBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.Md)
                .padding(bottom = KairosSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            // Kompakter Kontext: Poster + Titel
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
            ) {
                if (!posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(posterUrl)
                            .crossfade(200)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(44.dp)
                            .aspectRatio(2f / 3f)
                            .clip(KairosShapes.Poster)
                            .background(KairosColors.Surface)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.sources_sheet_title),
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.Primary
                    )
                    Text(
                        text = title,
                        style = KairosTextStyles.SectionTitle,
                        color = KairosColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Live-Fortschritt beim parallelen Prüfen der xStream-Anbieter
            if (update.isLoading) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = KairosColors.Primary
                        )
                        Text(
                            text = "${stringResource(R.string.sources_searching)} (${update.checkedProviders}/${update.totalProviders})",
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextSecondary
                        )
                    }
                    val progress = if (update.totalProviders > 0) {
                        update.checkedProviders.toFloat() / update.totalProviders.toFloat()
                    } else {
                        0f
                    }
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(KairosShapes.Chip),
                        color = KairosColors.Primary,
                        trackColor = KairosColors.Surface
                    )
                }
            } else if (update.sources.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.sources_count_format, update.sources.size),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextMuted
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(vertical = KairosSpacing.Xxs),
                verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
            ) {
                if (!update.isLoading && update.sources.isEmpty()) {
                    item(key = "empty_notice") {
                        val gate = update.fallbackGate
                        val noticeText = gate?.userMessage() ?: stringResource(R.string.sources_empty)
                        val borderColor = if (gate != null) KairosColors.Warning.copy(alpha = 0.65f) else KairosColors.Border
                        val iconTint = if (gate != null) KairosColors.Warning else KairosColors.TextMuted
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KairosShapes.Card)
                                .background(KairosColors.Surface)
                                .border(1.dp, borderColor, KairosShapes.Card)
                                .padding(KairosSpacing.Md),
                            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.CloudOff,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = noticeText,
                                    style = KairosTextStyles.Body,
                                    color = if (gate != null) KairosColors.TextPrimary else KairosColors.TextSecondary
                                )
                            }
                            val verifyUrl = gate?.verificationUrl
                            if (!verifyUrl.isNullOrBlank()) {
                                KairosPrimaryButton(
                                    text = "Prüfung im Browser-Fenster öffnen",
                                    onClick = {
                                        activeVerificationLabel = gate.providerNames.joinToString(", ").ifBlank { "Anbieter" }
                                        activeVerificationUrl = verifyUrl
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                } else {
                    items(update.sources, key = { it.id }) { source ->
                        SourceRowItem(
                            source = source,
                            onClick = { onSelectSource(source) },
                            onDownload = onDownloadSource?.let { callback -> { callback(source) } }
                        )
                    }
                }

                // Transparenter Anbieter-Status (zeigt z. B. Treffer, Login/CAPTCHA, DNS-Sperre, HTTP 403, Hoster-Status)
                if (update.providerResults.isNotEmpty()) {
                    item(key = "provider_status_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = KairosSpacing.Xs)
                                .clip(KairosShapes.Button)
                                .clickable { statusExpanded = !statusExpanded }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.sources_provider_status_header,
                                    update.providerResults.size,
                                    update.totalProviders
                                ),
                                style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.SemiBold),
                                color = KairosColors.TextMuted
                            )
                            Icon(
                                imageVector = if (showStatusDetails) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = KairosColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    if (showStatusDetails) {
                        items(update.providerResults, key = { "status_${it.providerId}" }) { result ->
                            ProviderStatusRow(result = result)
                        }
                    }
                }
            }
        }
    }

    activeVerificationUrl?.let { url ->
        BrowserVerificationDialog(
            providerLabel = activeVerificationLabel,
            verificationUrl = url,
            onVerified = {
                activeVerificationUrl = null
                onRetry()
            },
            onDismiss = { activeVerificationUrl = null }
        )
    }
}

@Composable
private fun ProviderStatusRow(result: ProviderCheckResult) {
    val (statusText, statusColor) = when (result.outcome) {
        ProviderCheckOutcome.FOUND ->
            "${result.streamCount} Quellen" to KairosColors.Success
        ProviderCheckOutcome.LOGIN_REQUIRED ->
            (result.detail ?: "Login erforderlich") to KairosColors.Warning
        ProviderCheckOutcome.CAPTCHA_REQUIRED ->
            (result.detail ?: "CAPTCHA erforderlich") to KairosColors.Warning
        ProviderCheckOutcome.MATCH_NO_STREAMS ->
            (result.detail ?: "Treffer, Hoster nicht auflösbar") to KairosColors.Warning
        ProviderCheckOutcome.NO_MATCH ->
            (result.detail ?: "Kein Treffer") to KairosColors.TextMuted
        ProviderCheckOutcome.UNREACHABLE ->
            (result.detail ?: "Nicht erreichbar") to KairosColors.Error
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Button)
            .background(KairosColors.Surface.copy(alpha = 0.72f))
            .padding(horizontal = KairosSpacing.Sm, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = result.providerName,
            style = KairosTextStyles.Metadata.copy(fontWeight = FontWeight.Medium),
            color = KairosColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = statusText,
            style = KairosTextStyles.Navigation,
            color = statusColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SourceRowItem(
    source: ResolvedMediaSource,
    onClick: () -> Unit,
    onDownload: (() -> Unit)? = null
) {
    val borderColor = if (source.isPreferred) KairosColors.Primary else KairosColors.Border
    val bgColor = if (source.isPreferred) {
        KairosColors.Primary.copy(alpha = 0.12f)
    } else {
        KairosColors.Surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Card)
            .background(bgColor)
            .border(1.dp, borderColor, KairosShapes.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = KairosSpacing.Md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
            ) {
                Text(
                    text = source.providerName,
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (source.isPreferred) {
                    SourceBadge(
                        text = stringResource(R.string.sources_preferred_badge),
                        highlight = true
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = source.hosterLabel,
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                source.languageLabel?.let { lang ->
                    SourceBadge(text = lang, highlight = false)
                }
                source.formatLabel?.let { fmt ->
                    SourceBadge(text = fmt, highlight = false)
                }
            }
        }

        if (onDownload != null) {
            KairosIconButton(
                icon = Icons.Outlined.Download,
                contentDescription = stringResource(R.string.download_action_start),
                onClick = onDownload,
                tint = KairosColors.TextSecondary,
                containerColor = KairosColors.SurfaceElevated,
                borderColor = KairosColors.Border
            )
        }

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(KairosShapes.Chip)
                .background(if (source.isPreferred) KairosColors.PlayButton else KairosColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = stringResource(R.string.details_play),
                tint = if (source.isPreferred) KairosColors.OnPlayButton else KairosColors.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SourceBadge(text: String, highlight: Boolean) {
    Box(
        modifier = Modifier
            .clip(KairosShapes.Chip)
            .background(
                if (highlight) KairosColors.Primary.copy(alpha = 0.24f)
                else KairosColors.SurfaceElevated
            )
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = KairosTextStyles.Navigation.copy(fontWeight = FontWeight.SemiBold),
            color = if (highlight) KairosColors.PrimaryLight else KairosColors.TextSecondary
        )
    }
}
