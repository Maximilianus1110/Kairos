@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package de.kairos.mobile.ui.screens.player

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import java.util.Locale

enum class MobileNightModeStatus { OFF, ACTIVE, UNAVAILABLE }

data class MobileTrackOption(
    val id: String,
    val label: String,
    val selected: Boolean,
    val onSelect: () -> Unit
)

/**
 * Erstellt bei Android 9+ einen Dynamikkompressor für den Nachtmodus (leise Dialoge anheben, Spitzen dämpfen).
 */
fun createMobileNightModeEffect(audioSessionId: Int): AudioEffect? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && audioSessionId > 0) {
        buildCompressor(audioSessionId)
    } else {
        null
    }

@RequiresApi(Build.VERSION_CODES.P)
private fun buildCompressor(audioSessionId: Int): AudioEffect? {
    var effect: DynamicsProcessing? = null
    return runCatching {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
            2,
            false,
            0,
            true,
            1,
            false,
            0,
            true
        ).build()
        val created = DynamicsProcessing(0, audioSessionId, config)
        effect = created
        val band = created.getMbcBandByChannelIndex(0, 0).apply {
            isEnabled = true
            attackTime = 12f
            releaseTime = 100f
            threshold = -24f
            ratio = 3f
            kneeWidth = 6f
            postGain = 3f
        }
        created.setMbcBandAllChannelsTo(0, band)
        val limiter = created.getLimiterByChannelIndex(0).apply {
            isEnabled = true
            threshold = -2f
        }
        created.setLimiterAllChannelsTo(limiter)
        check(created.setEnabled(true) == 0 && created.enabled)
        created
    }.getOrElse {
        effect?.release()
        null
    }
}

/**
 * Erzeugt auswählbare Ton- oder Untertitelspuren für die Player-Bottom-Sheets.
 */
fun buildTrackOptions(player: ExoPlayer, tracks: Tracks, trackType: Int): List<MobileTrackOption> {
    val parameters = player.trackSelectionParameters
    val disabled = trackType in parameters.disabledTrackTypes
    val hasOverride = tracks.groups.any {
        it.type == trackType && it.mediaTrackGroup in parameters.overrides
    }
    val automatic = MobileTrackOption(
        id = "auto",
        label = "Automatisch",
        selected = !disabled && !hasOverride
    ) {
        player.trackSelectionParameters = parameters.buildUpon()
            .setTrackTypeDisabled(trackType, false)
            .clearOverridesOfType(trackType)
            .build()
    }
    val off = MobileTrackOption(
        id = "off",
        label = "Aus",
        selected = disabled
    ) {
        player.trackSelectionParameters = parameters.buildUpon()
            .setTrackTypeDisabled(trackType, true)
            .clearOverridesOfType(trackType)
            .build()
    }
    val individual = tracks.groups.filter { it.type == trackType }.flatMapIndexed { groupIndex, group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            val format = group.getTrackFormat(index)
            val language = format.language?.takeIf { it.isNotBlank() && it != "und" }?.let {
                Locale.forLanguageTag(it).getDisplayLanguage(Locale.GERMAN)
            }
            val label = format.label?.takeIf { it.isNotBlank() } ?: language ?: "Spur ${index + 1}"
            MobileTrackOption(
                id = "$groupIndex:$index",
                label = label,
                selected = group.isTrackSelected(index) && hasOverride
            ) {
                player.trackSelectionParameters = parameters.buildUpon()
                    .setTrackTypeDisabled(trackType, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index))
                    .build()
            }
        }
    }
    return if (trackType == C.TRACK_TYPE_TEXT) {
        listOf(automatic, off) + individual
    } else {
        listOf(automatic) + individual
    }
}
