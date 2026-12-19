package de.kairos.mobile.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Forward10
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.KairosBottomSheet
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.components.KairosProgressBar
import de.kairos.mobile.ui.components.KairosSecondaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.player.PlayerFormatters
import de.kairos.tv.PlaybackSegment
import de.kairos.tv.PreloadStatus
import de.kairos.tv.UpNextEpisodeInfo
import kotlin.math.abs

enum class MobilePlayerSheet {
    SOURCES,
    SPEED,
    AUDIO,
    SUBTITLES,
    EPISODES,
    CAST
}

data class GestureHudFeedback(
    val isVolume: Boolean,
    val percent: Int
)

fun formatSpeedBadge(speed: Float): String {
    val rounded = (speed * 100f).toInt()
    return when {
        rounded % 100 == 0 -> "${rounded / 100},0×"
        rounded % 10 == 0 -> "${rounded / 100},${(rounded % 100) / 10}×"
        else -> "${rounded / 100},${(rounded % 100).toString().padStart(2, '0')}×"
    }
}

/**
 * Touch-Overlay des mobilen Vollbild-Videoplayers gemäß DESIGN.md Abschnitt 7.8.
 */
@Composable
fun MobilePlayerOverlay(
    title: String,
    subtitle: String?,
    activeSourceLabel: String?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    isBuffering: Boolean,
    isCasting: Boolean,
    isOfflinePlayback: Boolean,
    errorMessage: String?,
    controlsVisible: Boolean,
    inPipMode: Boolean,
    hasNextEpisode: Boolean,
    hasEpisodes: Boolean,
    upNextInfo: UpNextEpisodeInfo?,
    showUpNext: Boolean,
    upNextCountdownSec: Int,
    upNextCountdownTotalSec: Int,
    activeSegment: PlaybackSegment?,
    nightModeEnabled: Boolean,
    nightModeFeedbackText: String?,
    playbackSpeed: Float,
    seekFeedbackText: String?,
    gestureHud: GestureHudFeedback?,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipSegment: () -> Unit,
    onOpenSheet: (MobilePlayerSheet) -> Unit,
    onToggleNightMode: () -> Unit,
    onToggleOrientation: () -> Unit,
    onEnterPip: () -> Unit,
    onNextEpisode: () -> Unit,
    onDismissUpNext: () -> Unit,
    onRetry: () -> Unit
) {
    if (inPipMode) return

    Box(modifier = Modifier.fillMaxSize()) {
        // Controls-Layer mit weichem Fade
        AnimatedVisibility(
            visible = controlsVisible || errorMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.72f),
                                0.25f to Color.Black.copy(alpha = 0.22f),
                                0.72f to Color.Black.copy(alpha = 0.25f),
                                1.0f to Color.Black.copy(alpha = 0.85f)
                            )
                        )
                    )
            ) {
                // Obere Leiste: Zurück, Titel, Quelle/Status-Badges, Cast, Drehen, PiP
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = KairosSpacing.Sm, vertical = KairosSpacing.Xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                ) {
                    KairosIconButton(
                        icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        onClick = onBack
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            style = KairosTextStyles.CardTitle,
                            color = KairosColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val infoLine = listOfNotNull(
                            subtitle,
                            activeSourceLabel.takeUnless { isOfflinePlayback && it.equals("Offline", ignoreCase = true) }
                        ).joinToString(" · ")
                        if (infoLine.isNotBlank() || isOfflinePlayback || nightModeEnabled) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isOfflinePlayback) {
                                    PlayerTopBadge(
                                        icon = Icons.Outlined.DownloadDone,
                                        label = stringResource(R.string.player_offline_badge),
                                        tint = KairosColors.Success
                                    )
                                }
                                if (nightModeEnabled) {
                                    PlayerTopBadge(
                                        icon = Icons.Outlined.Bedtime,
                                        label = stringResource(R.string.player_night_mode_badge),
                                        tint = KairosColors.PrimaryLight
                                    )
                                }
                                if (infoLine.isNotBlank()) {
                                    Text(
                                        text = infoLine,
                                        style = KairosTextStyles.Metadata,
                                        color = KairosColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                            }
                        }
                    }
                    KairosIconButton(
                        icon = if (isCasting) Icons.Outlined.CastConnected else Icons.Outlined.Cast,
                        contentDescription = stringResource(R.string.player_cast),
                        tint = if (isCasting) KairosColors.PrimaryLight else KairosColors.TextPrimary,
                        onClick = { onOpenSheet(MobilePlayerSheet.CAST) }
                    )
                    KairosIconButton(
                        icon = Icons.Outlined.ScreenRotation,
                        contentDescription = stringResource(R.string.player_rotate),
                        onClick = onToggleOrientation
                    )
                    KairosIconButton(
                        icon = Icons.Outlined.PictureInPictureAlt,
                        contentDescription = stringResource(R.string.player_pip),
                        onClick = onEnterPip
                    )
                }

                // Zentrale Steuerung: -10s / Play-Pause / +10s oder Fehleranzeige
                if (errorMessage != null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = KairosSpacing.Lg)
                            .clip(KairosShapes.Card)
                            .background(KairosColors.SurfaceElevated.copy(alpha = 0.94f))
                            .border(1.dp, KairosColors.Border, KairosShapes.Card)
                            .padding(KairosSpacing.Md),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
                    ) {
                        Text(
                            text = errorMessage,
                            style = KairosTextStyles.Body,
                            color = KairosColors.TextPrimary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)) {
                            KairosPrimaryButton(
                                text = stringResource(R.string.action_retry),
                                onClick = onRetry
                            )
                            KairosSecondaryButton(
                                text = stringResource(R.string.player_sources),
                                onClick = { onOpenSheet(MobilePlayerSheet.SOURCES) }
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xl)
                    ) {
                        PlayerCenterButton(
                            icon = Icons.Outlined.Replay10,
                            contentDescription = stringResource(R.string.player_rewind_10),
                            sizeDp = 54,
                            onClick = { onSeekBy(-10_000L) }
                        )

                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(KairosColors.PlayButton)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isBuffering) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(30.dp),
                                    strokeWidth = 3.dp,
                                    color = KairosColors.OnPlayButton
                                )
                            } else {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(
                                        if (isPlaying) R.string.player_pause else R.string.player_play
                                    ),
                                    tint = KairosColors.OnPlayButton,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }

                        PlayerCenterButton(
                            icon = Icons.Outlined.Forward10,
                            contentDescription = stringResource(R.string.player_forward_10),
                            sizeDp = 54,
                            onClick = { onSeekBy(10_000L) }
                        )
                    }
                }

                // Untere Leiste: Seekbar + Zeit + Aktionsbuttons
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = KairosSpacing.Md, vertical = KairosSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    var isDragging by remember { mutableStateOf(false) }
                    var dragFraction by remember { mutableFloatStateOf(0f) }
                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val displayFraction = if (isDragging) {
                        dragFraction
                    } else {
                        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    }
                    val displayPositionMs = if (isDragging) {
                        (dragFraction * safeDuration).toLong()
                    } else {
                        positionMs
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = PlayerFormatters.formatDurationMs(displayPositionMs),
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextPrimary
                        )
                        Text(
                            text = PlayerFormatters.formatDurationMs(durationMs),
                            style = KairosTextStyles.Metadata,
                            color = KairosColors.TextSecondary
                        )
                    }

                    Slider(
                        value = displayFraction,
                        onValueChange = { value ->
                            isDragging = true
                            dragFraction = value
                        },
                        onValueChangeFinished = {
                            isDragging = false
                            onSeekTo((dragFraction * safeDuration).toLong())
                        },
                        enabled = durationMs > 0L,
                        colors = SliderDefaults.colors(
                            thumbColor = KairosColors.PrimaryLight,
                            activeTrackColor = KairosColors.Primary,
                            inactiveTrackColor = KairosColors.TextPrimary.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PlayerBottomAction(
                            icon = Icons.Outlined.Tune,
                            label = stringResource(R.string.player_sources),
                            onClick = { onOpenSheet(MobilePlayerSheet.SOURCES) }
                        )
                        PlayerBottomAction(
                            icon = Icons.Outlined.Speed,
                            label = formatSpeedBadge(playbackSpeed),
                            active = abs(playbackSpeed - 1.0f) > 0.01f,
                            onClick = { onOpenSheet(MobilePlayerSheet.SPEED) }
                        )
                        PlayerBottomAction(
                            icon = Icons.Outlined.Audiotrack,
                            label = stringResource(R.string.player_audio),
                            onClick = { onOpenSheet(MobilePlayerSheet.AUDIO) }
                        )
                        PlayerBottomAction(
                            icon = Icons.Outlined.Subtitles,
                            label = stringResource(R.string.player_subtitles),
                            onClick = { onOpenSheet(MobilePlayerSheet.SUBTITLES) }
                        )
                        if (hasEpisodes) {
                            PlayerBottomAction(
                                icon = Icons.AutoMirrored.Outlined.List,
                                label = stringResource(R.string.player_episodes),
                                onClick = { onOpenSheet(MobilePlayerSheet.EPISODES) }
                            )
                        }
                        PlayerBottomAction(
                            icon = Icons.Outlined.Bedtime,
                            label = stringResource(R.string.player_nightmode),
                            active = nightModeEnabled,
                            onClick = onToggleNightMode
                        )
                        if (hasNextEpisode) {
                            PlayerBottomAction(
                                icon = Icons.Outlined.SkipNext,
                                label = stringResource(R.string.player_next_episode),
                                onClick = onNextEpisode
                            )
                        }
                    }
                }
            }
        }

        // Buffering-Spinner auch bei ausgeblendeten Controls
        if (isBuffering && !controlsVisible && errorMessage == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = KairosColors.Primary
            )
        }

        // TheIntroDB Intro / Rückblick überspringen (manuell, kein Auto-Skip)
        if (activeSegment != null && errorMessage == null && !showUpNext) {
            KairosSecondaryButton(
                text = activeSegment.label,
                icon = Icons.Outlined.SkipNext,
                selected = true,
                onClick = onSkipSegment,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = KairosSpacing.Md, bottom = if (controlsVisible) 136.dp else KairosSpacing.Lg)
            )
        }

        // UpNext-Karte bei Abspann / Outro / Episodenende (Landscape & Portrait ohne Seekbar-Überdeckung)
        AnimatedVisibility(
            visible = showUpNext && upNextInfo != null && errorMessage == null,
            enter = fadeIn(animationSpec = tween(220)) + slideInVertically(animationSpec = tween(220)) { it / 4 },
            exit = fadeOut(animationSpec = tween(180)) + slideOutVertically(animationSpec = tween(180)) { it / 4 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(
                    start = KairosSpacing.Md,
                    end = KairosSpacing.Md,
                    bottom = if (controlsVisible) 144.dp else KairosSpacing.Lg
                )
        ) {
            upNextInfo?.let { info ->
                UpNextGlassCard(
                    info = info,
                    countdownSec = upNextCountdownSec,
                    countdownTotalSec = upNextCountdownTotalSec,
                    onPlayNow = onNextEpisode,
                    onCancel = onDismissUpNext
                )
            }
        }

        // Doppeltipp ±10s Feedback
        if (!seekFeedbackText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(KairosShapes.Chip)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = seekFeedbackText,
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
            }
        }

        // Kurzes HUD-Feedback beim Umschalten des Nachtmodus
        AnimatedVisibility(
            visible = !nightModeFeedbackText.isNullOrBlank() && gestureHud == null,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp)
        ) {
            val feedbackText = nightModeFeedbackText.orEmpty()
            Row(
                modifier = Modifier
                    .clip(KairosShapes.Chip)
                    .background(KairosColors.SurfaceElevated.copy(alpha = 0.92f))
                    .border(
                        1.dp,
                        if (nightModeEnabled) KairosColors.PrimaryLight.copy(alpha = 0.7f) else KairosColors.Border,
                        KairosShapes.Chip
                    )
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bedtime,
                    contentDescription = null,
                    tint = if (nightModeEnabled) KairosColors.PrimaryLight else KairosColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = feedbackText,
                    style = KairosTextStyles.Button,
                    color = KairosColors.TextPrimary
                )
            }
        }

        // Helligkeits- / Lautstärke-HUD bei vertikalem Wischen in den eingegrenzten Seitenzonen
        if (gestureHud != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
                    .clip(KairosShapes.Chip)
                    .background(Color.Black.copy(alpha = 0.84f))
                    .border(1.dp, KairosColors.Border, KairosShapes.Chip)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
            ) {
                Icon(
                    imageVector = if (gestureHud.isVolume) Icons.AutoMirrored.Outlined.VolumeUp else Icons.Outlined.Brightness6,
                    contentDescription = null,
                    tint = KairosColors.PrimaryLight,
                    modifier = Modifier.size(20.dp)
                )
                KairosProgressBar(
                    progress = (gestureHud.percent / 100f).coerceIn(0f, 1f),
                    modifier = Modifier
                        .width(86.dp)
                        .clip(KairosShapes.Chip)
                )
                Text(
                    text = "${gestureHud.percent} %",
                    style = KairosTextStyles.Button,
                    color = KairosColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun PlayerTopBadge(
    icon: ImageVector,
    label: String,
    tint: Color
) {
    Row(
        modifier = Modifier
            .clip(KairosShapes.Chip)
            .background(tint.copy(alpha = 0.16f))
            .border(1.dp, tint.copy(alpha = 0.55f), KairosShapes.Chip)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = label,
            style = KairosTextStyles.Navigation,
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
private fun UpNextGlassCard(
    info: UpNextEpisodeInfo,
    countdownSec: Int,
    countdownTotalSec: Int,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val isCountingDown = countdownSec > 0 && countdownTotalSec > 0
    val targetProgress = if (isCountingDown) {
        ((countdownTotalSec - countdownSec).toFloat() / countdownTotalSec.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 320),
        label = "upNextCountdownProgress"
    )
    val cardBorderColor = if (info.isSeasonTransition) {
        KairosColors.PrimaryLight.copy(alpha = 0.65f)
    } else {
        KairosColors.Border
    }

    Column(
        modifier = Modifier
            .widthIn(max = 390.dp)
            .fillMaxWidth()
            .clip(KairosShapes.Hero)
            .background(KairosColors.SurfaceElevated.copy(alpha = 0.94f))
            .border(1.dp, cardBorderColor, KairosShapes.Hero)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .padding(KairosSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 16:9 Episoden-Vorschaubild
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .aspectRatio(16f / 9f)
                    .clip(KairosShapes.Poster)
                    .background(KairosColors.Surface)
                    .border(1.dp, KairosColors.Border.copy(alpha = 0.7f), KairosShapes.Poster),
                contentAlignment = Alignment.Center
            ) {
                if (!info.stillUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(info.stillUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = info.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(KairosColors.Surface),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = KairosColors.TextMuted,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = KairosColors.TextMuted,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (info.isSeasonTransition) {
                        Text(
                            text = stringResource(R.string.player_up_next_new_season),
                            style = KairosTextStyles.Navigation.copy(fontWeight = FontWeight.SemiBold),
                            color = KairosColors.PrimaryLight,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(KairosShapes.Chip)
                                .background(KairosColors.Primary.copy(alpha = 0.22f))
                                .border(1.dp, KairosColors.PrimaryLight.copy(alpha = 0.6f), KairosShapes.Chip)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.player_up_next_label),
                            style = KairosTextStyles.Navigation.copy(fontWeight = FontWeight.Medium),
                            color = KairosColors.TextSecondary,
                            maxLines = 1
                        )
                    }

                    when (info.preloadStatus) {
                        PreloadStatus.READY -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(KairosColors.Success)
                                )
                                Text(
                                    text = stringResource(R.string.player_up_next_ready),
                                    style = KairosTextStyles.Navigation,
                                    color = KairosColors.Success,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        PreloadStatus.RESOLVING -> {
                            Text(
                                text = stringResource(R.string.player_up_next_preparing),
                                style = KairosTextStyles.Navigation,
                                color = KairosColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        else -> Unit
                    }
                }

                Text(
                    text = "${info.episodeCode} · ${info.title}",
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (isCountingDown) {
                    Text(
                        text = stringResource(R.string.player_up_next_countdown, countdownSec),
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.PrimaryLight,
                        maxLines = 1
                    )
                }
            }
        }

        if (isCountingDown) {
            KairosProgressBar(
                progress = animatedProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(KairosShapes.Chip)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onPlayNow,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp),
                shape = KairosShapes.Button,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = KairosColors.PlayButton,
                    contentColor = KairosColors.OnPlayButton
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.player_up_next_play_now),
                    style = KairosTextStyles.Button,
                    color = KairosColors.OnPlayButton,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.heightIn(min = 42.dp),
                shape = KairosShapes.Button,
                border = BorderStroke(1.dp, KairosColors.Border),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = KairosColors.Surface.copy(alpha = 0.72f),
                    contentColor = KairosColors.TextSecondary
                )
            ) {
                Text(
                    text = stringResource(R.string.player_up_next_cancel),
                    style = KairosTextStyles.Button,
                    color = KairosColors.TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun PlayerCenterButton(
    icon: ImageVector,
    contentDescription: String,
    sizeDp: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = KairosColors.TextPrimary,
            modifier = Modifier.size(30.dp)
        )
    }
}

@Composable
private fun PlayerBottomAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (active) KairosColors.PrimaryLight else KairosColors.TextPrimary
    Column(
        modifier = Modifier
            .clip(KairosShapes.Button)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = KairosTextStyles.Navigation,
            color = tint,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSelectionSheet(
    title: String,
    options: List<MobileTrackOption>,
    onDismiss: () -> Unit
) {
    KairosBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.Md)
                .padding(bottom = KairosSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            Text(
                text = title,
                style = KairosTextStyles.SectionTitle,
                color = KairosColors.TextPrimary
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                contentPadding = PaddingValues(vertical = KairosSpacing.Xxs),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(options, key = { it.id }) { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KairosShapes.Button)
                            .background(
                                if (option.selected) KairosColors.Primary.copy(alpha = 0.18f)
                                else KairosColors.Surface
                            )
                            .border(
                                1.dp,
                                if (option.selected) KairosColors.Primary else KairosColors.Border.copy(alpha = 0.6f),
                                KairosShapes.Button
                            )
                            .clickable {
                                option.onSelect()
                                onDismiss()
                            }
                            .padding(horizontal = KairosSpacing.Md, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = option.label,
                            style = KairosTextStyles.Body.copy(
                                fontWeight = if (option.selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (option.selected) KairosColors.PrimaryLight else KairosColors.TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (option.selected) {
                            Spacer(Modifier.width(KairosSpacing.Xs))
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = KairosColors.PrimaryLight,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
