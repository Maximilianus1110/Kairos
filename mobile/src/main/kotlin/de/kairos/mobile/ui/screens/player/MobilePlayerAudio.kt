@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package de.kairos.mobile.ui.screens.player

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import de.kairos.shared.player.NightModeDsp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.roundToInt

data class MobileTrackOption(
    val id: String,
    val label: String,
    val selected: Boolean,
    val onSelect: () -> Unit
)

/**
 * Media3-[BaseAudioProcessor] für den Kairos-Nachtmodus auf Basis von [NightModeDsp].
 *
 * Konvertiert beliebige lineare PCM-Eingangsformate (Mono, Stereo, Mehrkanal bis 8 Kanäle)
 * auf 16-Bit-Little-Endian-PCM und verarbeitet sie direkt im Player-Audio-Pipeline-Thread.
 * Funktioniert deterministisch auf allen Android-Versionen (API 24–35) ohne OEM-HAL-Abhängigkeiten
 * und unterstützt klickfreies Live-Umschalten über [enabled].
 */
class NightModeAudioProcessor(
    initialEnabled: Boolean = false
) : BaseAudioProcessor() {

    private val dsp = NightModeDsp(initialEnabled = initialEnabled)
    private var scratchBytes = ByteArray(0)

    /**
     * Thread-sicherer Live-Schalter für den Nachtmodus (delegiert an das `@Volatile`-Flag in [NightModeDsp]).
     */
    var enabled: Boolean
        get() = dsp.enabled
        set(value) {
            dsp.enabled = value
        }

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat
    ): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (
            !Util.isEncodingLinearPcm(encoding) ||
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount !in 1..NightModeDsp.MAX_CHANNELS
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        dsp.configure(
            sampleRateHz = inputAudioFormat.sampleRate,
            channelCount = inputAudioFormat.channelCount
        )
        return AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            inputAudioFormat.channelCount,
            C.ENCODING_PCM_16BIT
        )
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val outputBytes = convertToPcm16LittleEndian(inputBuffer, remaining, inputAudioFormat.encoding)
        if (outputBytes <= 0) return

        dsp.processPcm16LittleEndian(scratchBytes, 0, outputBytes)
        val outBuffer = replaceOutputBuffer(outputBytes)
        outBuffer.put(scratchBytes, 0, outputBytes)
        outBuffer.flip()
    }

    override fun onFlush() {
        dsp.reset()
    }

    override fun onReset() {
        dsp.reset()
        scratchBytes = ByteArray(0)
    }

    private fun ensureScratchCapacity(requiredBytes: Int) {
        if (scratchBytes.size < requiredBytes) {
            scratchBytes = ByteArray(requiredBytes)
        }
    }

    private fun convertToPcm16LittleEndian(
        inputBuffer: ByteBuffer,
        remaining: Int,
        encoding: Int
    ): Int {
        return when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                ensureScratchCapacity(remaining)
                inputBuffer.get(scratchBytes, 0, remaining)
                remaining
            }
            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> {
                val sampleCount = remaining / 2
                val outSize = sampleCount * 2
                ensureScratchCapacity(outSize)
                var outIdx = 0
                for (i in 0 until sampleCount) {
                    val hi = inputBuffer.get()
                    val lo = inputBuffer.get()
                    scratchBytes[outIdx++] = lo
                    scratchBytes[outIdx++] = hi
                }
                outSize
            }
            C.ENCODING_PCM_8BIT -> {
                val outSize = remaining * 2
                ensureScratchCapacity(outSize)
                var outIdx = 0
                for (i in 0 until remaining) {
                    val signed = (inputBuffer.get().toInt() and 0xFF) - 128
                    scratchBytes[outIdx++] = 0
                    scratchBytes[outIdx++] = signed.toByte()
                }
                outSize
            }
            C.ENCODING_PCM_24BIT -> {
                val sampleCount = remaining / 3
                val outSize = sampleCount * 2
                ensureScratchCapacity(outSize)
                var outIdx = 0
                for (i in 0 until sampleCount) {
                    inputBuffer.get() // LSB verwerfen
                    scratchBytes[outIdx++] = inputBuffer.get()
                    scratchBytes[outIdx++] = inputBuffer.get()
                }
                outSize
            }
            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                val sampleCount = remaining / 3
                val outSize = sampleCount * 2
                ensureScratchCapacity(outSize)
                var outIdx = 0
                for (i in 0 until sampleCount) {
                    val hi = inputBuffer.get()
                    val lo = inputBuffer.get()
                    inputBuffer.get() // LSB verwerfen
                    scratchBytes[outIdx++] = lo
                    scratchBytes[outIdx++] = hi
                }
                outSize
            }
            C.ENCODING_PCM_32BIT -> {
                val sampleCount = remaining / 4
                val outSize = sampleCount * 2
                ensureScratchCapacity(outSize)
                var outIdx = 0
                for (i in 0 until sampleCount) {
                    inputBuffer.get()
                    inputBuffer.get()
                    scratchBytes[outIdx++] = inputBuffer.get()
                    scratchBytes[outIdx++] = inputBuffer.get()
                }
                outSize
            }
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> {
                val sampleCount = remaining / 4
                val outSize = sampleCount * 2
                ensureScratchCapacity(outSize)
                var outIdx = 0
                for (i in 0 until sampleCount) {
                    val hi = inputBuffer.get()
                    val lo = inputBuffer.get()
                    inputBuffer.get()
                    inputBuffer.get()
                    scratchBytes[outIdx++] = lo
                    scratchBytes[outIdx++] = hi
                }
                outSize
            }
            C.ENCODING_PCM_FLOAT -> {
                val sampleCount = remaining / 4
                val outSize = sampleCount * 2
                ensureScratchCapacity(outSize)
                val littleEndian = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                var outIdx = 0
                for (i in 0 until sampleCount) {
                    val sample = littleEndian.getFloat().coerceIn(-1f, 1f)
                    val pcm16 = (sample * 32767f).roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    scratchBytes[outIdx++] = (pcm16 and 0xFF).toByte()
                    scratchBytes[outIdx++] = ((pcm16 ushr 8) and 0xFF).toByte()
                }
                inputBuffer.position(inputBuffer.position() + sampleCount * 4)
                outSize
            }
            else -> {
                inputBuffer.position(inputBuffer.limit())
                0
            }
        }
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
