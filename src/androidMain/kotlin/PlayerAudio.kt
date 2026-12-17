@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package de.kairos.tv

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import androidx.annotation.RequiresApi
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import java.util.Locale

internal enum class NightModeStatus { OFF, ACTIVE, UNAVAILABLE }

internal fun nightModeEffect(audioSessionId: Int): AudioEffect? =
    if (Build.VERSION.SDK_INT >= 28 && audioSessionId > 0) createCompressor(audioSessionId) else null

@RequiresApi(28)
private fun createCompressor(audioSessionId: Int): AudioEffect? {
    var effect: DynamicsProcessing? = null
    return runCatching {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION, 2,
            false, 0, true, 1, false, 0, true,
        ).build()
        val created = DynamicsProcessing(0, audioSessionId, config)
        effect = created
        val band = created.getMbcBandByChannelIndex(0, 0).apply {
            setEnabled(true)
            setAttackTime(12f)
            setReleaseTime(100f)
            setThreshold(-24f)
            setRatio(3f)
            setKneeWidth(6f)
            setPostGain(3f)
        }
        created.setMbcBandAllChannelsTo(0, band)
        val limiter = created.getLimiterByChannelIndex(0).apply {
            setEnabled(true)
            setThreshold(-2f)
        }
        created.setLimiterAllChannelsTo(limiter)
        check(created.setEnabled(true) == 0 && created.enabled)
        created
    }.getOrElse {
        effect?.release()
        null
    }
}

internal fun playbackTrackOptions(player: ExoPlayer, tracks: Tracks, type: Int): List<PlayerOption> {
    val parameters = player.trackSelectionParameters
    val disabled = type in parameters.disabledTrackTypes
    val hasOverride = tracks.groups.any {
        it.type == type && it.mediaTrackGroup in parameters.overrides
    }
    val automatic = PlayerOption("Automatisch", !disabled && !hasOverride) {
        player.trackSelectionParameters = parameters.buildUpon().setTrackTypeDisabled(type, false)
            .clearOverridesOfType(type).build()
    }
    val off = PlayerOption("Aus", disabled) {
        player.trackSelectionParameters = parameters.buildUpon().setTrackTypeDisabled(type, true)
            .clearOverridesOfType(type).build()
    }
    val individual = tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index ->
            val format = group.getTrackFormat(index)
            val language = format.language?.takeIf { it.isNotBlank() && it != "und" }?.let {
                Locale.forLanguageTag(it).getDisplayLanguage(Locale.GERMAN)
            }
            val label = format.label?.takeIf { it.isNotBlank() } ?: language ?: "Spur " + (index + 1)
            PlayerOption(label, group.isTrackSelected(index) && hasOverride) {
                player.trackSelectionParameters = parameters.buildUpon().setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
            }
        }
    }
    return listOf(automatic) + if (type == C.TRACK_TYPE_TEXT) listOf(off) + individual else individual
}
