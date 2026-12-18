package de.kairos.mobile.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.kairos.mobile.cast.ActiveCastSession
import de.kairos.mobile.cast.CastDeviceKind
import de.kairos.mobile.cast.CastTargetDevice
import de.kairos.mobile.cast.CastUiState
import de.kairos.mobile.ui.components.KairosBottomSheet
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.player.PlayerFormatters

/**
 * Bottom Sheet zur Auswahl eines Zielgeräts (Kairos TV Direkt-Übergabe oder Google Cast / Chromecast)
 * sowie zur Steuerung einer aktiven Google-Cast-Sitzung.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileCastSheet(
    castState: CastUiState,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onSelectDevice: (CastTargetDevice) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(Unit) {
        onStartDiscovery()
        onDispose { onStopDiscovery() }
    }

    KairosBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.Md)
                .padding(bottom = KairosSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            Text(
                text = "An Fernseher senden",
                style = KairosTextStyles.SectionTitle,
                color = KairosColors.TextPrimary
            )
            // Aktive Google-Cast-Steuerung, falls verbunden
            castState.activeSession?.let { session ->
                ActiveCastMiniCard(
                    session = session,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekBy = onSeekBy,
                    onSeekTo = onSeekTo,
                    onDisconnect = onDisconnect
                )
            }

            // Statusmeldung
            castState.statusMessage?.takeIf(String::isNotBlank)?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KairosShapes.Card)
                        .background(KairosColors.Primary.copy(alpha = 0.14f))
                        .border(1.dp, KairosColors.Primary.copy(alpha = 0.45f), KairosShapes.Card)
                        .padding(horizontal = KairosSpacing.Sm, vertical = 10.dp)
                ) {
                    Text(
                        text = msg,
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.PrimaryLight
                    )
                }
            }

            // Suchstatus-Zeile
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Verfügbare Geräte im WLAN",
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary
                )
                if (castState.isScanning || castState.isConnecting) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = KairosColors.PrimaryLight
                        )
                        Text(
                            text = if (castState.isConnecting) "Verbinde …" else "Suche …",
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextMuted
                        )
                    }
                }
            }

            if (castState.devices.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(KairosShapes.Card)
                        .background(KairosColors.SurfaceElevated)
                        .border(1.dp, KairosColors.Border, KairosShapes.Card)
                        .padding(KairosSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Noch kein TV oder Chromecast gefunden",
                        style = KairosTextStyles.CardTitle,
                        color = KairosColors.TextPrimary
                    )
                    Text(
                        text = "Stelle sicher, dass Smartphone und Fernseher bzw. Chromecast im selben WLAN sind. Wenn Kairos TV geöffnet ist, erscheint es hier automatisch für die direkte Übergabe.",
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                ) {
                    items(castState.devices, key = { it.id }) { device ->
                        CastDeviceRow(
                            device = device,
                            enabled = !castState.isConnecting,
                            onClick = { onSelectDevice(device) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CastDeviceRow(
    device: CastTargetDevice,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val isKairosTv = device.kind == CastDeviceKind.KAIROS_TV
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Card)
            .background(if (isKairosTv) KairosColors.Primary.copy(alpha = 0.12f) else KairosColors.SurfaceElevated)
            .border(
                1.dp,
                if (isKairosTv) KairosColors.Primary.copy(alpha = 0.5f) else KairosColors.Border,
                KairosShapes.Card
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = KairosSpacing.Md, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (isKairosTv) KairosColors.Primary.copy(alpha = 0.22f) else KairosColors.Surface),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isKairosTv) Icons.Outlined.Tv else Icons.Outlined.Cast,
                contentDescription = null,
                tint = if (isKairosTv) KairosColors.PrimaryLight else KairosColors.TextPrimary,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = device.name,
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isKairosTv) {
                    Box(
                        modifier = Modifier
                            .clip(KairosShapes.Chip)
                            .background(KairosColors.Primary)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "Direkt",
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Text(
                text = device.subtitle,
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActiveCastMiniCard(
    session: ActiveCastSession,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onDisconnect: () -> Unit
) {
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val safeDuration = session.durationMs.coerceAtLeast(1L)
    val liveFraction = (session.positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val sliderValue = if (dragging) dragFraction else liveFraction
    val displayPos = if (dragging && session.durationMs > 0L) (dragFraction * session.durationMs).toLong() else session.positionMs

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KairosShapes.Card)
            .background(KairosColors.SurfaceElevated)
            .border(1.dp, KairosColors.Primary.copy(alpha = 0.5f), KairosShapes.Card)
            .padding(KairosSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.CastConnected,
                contentDescription = null,
                tint = KairosColors.PrimaryLight,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Verbunden mit ${session.deviceName}",
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.PrimaryLight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (session.title.isNotBlank()) {
                    Text(
                        text = listOf(session.title, session.subtitle).filter(String::isNotBlank).joinToString(" · "),
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (session.durationMs > 0L) {
            Slider(
                value = sliderValue,
                onValueChange = {
                    dragging = true
                    dragFraction = it
                },
                onValueChangeFinished = {
                    dragging = false
                    onSeekTo((dragFraction * session.durationMs).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = KairosColors.PrimaryLight,
                    activeTrackColor = KairosColors.Primary,
                    inactiveTrackColor = KairosColors.Border
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = PlayerFormatters.formatDurationMs(displayPos),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary
                )
                Text(
                    text = PlayerFormatters.formatDurationMs(session.durationMs),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextSecondary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            KairosIconButton(
                icon = Icons.Outlined.Replay10,
                contentDescription = "10 Sekunden zurück",
                onClick = { onSeekBy(-10_000L) }
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(KairosColors.Primary)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center
            ) {
                if (session.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = KairosColors.TextPrimary
                    )
                } else {
                    Icon(
                        imageVector = if (session.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (session.isPlaying) "Pausieren" else "Abspielen",
                        tint = KairosColors.TextPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            KairosIconButton(
                icon = Icons.Outlined.Forward10,
                contentDescription = "10 Sekunden vor",
                onClick = { onSeekBy(10_000L) }
            )
        }

        Spacer(Modifier.height(4.dp))
        KairosSecondaryButton(
            text = "Cast trennen",
            icon = Icons.Outlined.Close,
            modifier = Modifier.fillMaxWidth(),
            onClick = onDisconnect
        )
    }
}

/**
 * Vollbild-Fernbedienungsansicht im Mobile-Player während einer aktiven Google-Cast-Sitzung.
 */
@Composable
fun ActiveCastPlayerSurface(
    session: ActiveCastSession,
    onBack: () -> Unit,
    onOpenDevices: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onDisconnect: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KairosColors.Background)
            .statusBarsPadding()
            .padding(KairosSpacing.Md),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            KairosIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Zurück",
                onClick = onBack
            )
            Text(
                text = "Cast auf ${session.deviceName}",
                style = KairosTextStyles.CardTitle,
                color = KairosColors.PrimaryLight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = KairosSpacing.Sm)
            )
            KairosIconButton(
                icon = Icons.Outlined.CastConnected,
                contentDescription = "Cast-Geräte",
                onClick = onOpenDevices
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Md)
        ) {
            ActiveCastMiniCard(
                session = session,
                onTogglePlayPause = onTogglePlayPause,
                onSeekBy = onSeekBy,
                onSeekTo = onSeekTo,
                onDisconnect = onDisconnect
            )
            KairosPrimaryButton(
                text = "Gerät wechseln",
                icon = Icons.Outlined.Cast,
                onClick = onOpenDevices
            )
        }

        Spacer(Modifier.height(8.dp))
    }
}
