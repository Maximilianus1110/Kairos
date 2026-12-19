@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package de.kairos.tv

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.ExoPlayer
import de.kairos.shared.player.NightModeDsp
import java.nio.ByteBuffer
import java.util.Locale

internal enum class NightModeStatus { OFF, ACTIVE }

/**
 * Media3-[BaseAudioProcessor] für den Kairos-Nachtmodus auf Basis des geteilten [NightModeDsp].
 *
 * Verarbeitet lineare PCM-Streams (Mono, Stereo und Mehrkanal bis 8 Kanäle) direkt in der
 * Audio-Pipeline von ExoPlayer – vollständig geräteunabhängig ab API 24 ohne plattformspezifische
 * `DynamicsProcessing`-HAL-Ausfälle und mit klickfreiem Live-Umschalten über [enabled].
 */
internal class NightModeAudioProcessor(
    initialEnabled: Boolean = false,
) : BaseAudioProcessor() {

    private val dsp = NightModeDsp(initialEnabled = initialEnabled)
    private var scratchBytes = ByteArray(0)
    private var scratchFloats = FloatArray(0)

    /** Live-Schalter für den Nachtmodus (klickfreie 20-ms-Überblendung, kein AudioSession-Neuaufbau). */
    var enabled: Boolean
        get() = dsp.enabled
        set(value) {
            dsp.enabled = value
        }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount !in 1..NightModeDsp.MAX_CHANNELS
        ) {
            return AudioFormat.NOT_SET
        }
        val outputEncoding = when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> C.ENCODING_PCM_16BIT
            C.ENCODING_PCM_FLOAT -> C.ENCODING_PCM_FLOAT
            C.ENCODING_PCM_8BIT,
            C.ENCODING_PCM_16BIT_BIG_ENDIAN,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_24BIT_BIG_ENDIAN,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> C.ENCODING_PCM_16BIT
            else -> return AudioFormat.NOT_SET
        }
        dsp.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return AudioFormat(inputAudioFormat.sampleRate, inputAudioFormat.channelCount, outputEncoding)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                ensureScratchBytes(remaining)
                inputBuffer.get(scratchBytes, 0, remaining)
                dsp.processPcm16LittleEndian(scratchBytes, 0, remaining)
                val out = replaceOutputBuffer(remaining)
                out.put(scratchBytes, 0, remaining)
                out.flip()
            }

            C.ENCODING_PCM_FLOAT -> {
                val sampleCount = remaining / 4
                val byteCount = sampleCount * 4
                if (sampleCount <= 0) return
                ensureScratchFloats(sampleCount)
                inputBuffer.asFloatBuffer().get(scratchFloats, 0, sampleCount)
                inputBuffer.position(inputBuffer.position() + byteCount)
                dsp.processFloat(scratchFloats, sampleCount)
                val out = replaceOutputBuffer(byteCount)
                out.asFloatBuffer().put(scratchFloats, 0, sampleCount)
                out.position(out.position() + byteCount)
                out.flip()
            }

            else -> {
                val outBytes = convertLinearPcmToPcm16Le(inputBuffer, inputAudioFormat.encoding, remaining)
                if (outBytes <= 0) return
                dsp.processPcm16LittleEndian(scratchBytes, 0, outBytes)
                val out = replaceOutputBuffer(outBytes)
                out.put(scratchBytes, 0, outBytes)
                out.flip()
            }
        }
    }

    override fun onFlush() {
        dsp.reset()
    }

    override fun onReset() {
        dsp.reset()
        scratchBytes = ByteArray(0)
        scratchFloats = FloatArray(0)
    }

    private fun ensureScratchBytes(required: Int) {
        if (scratchBytes.size < required) {
            scratchBytes = ByteArray(required)
        }
    }

    private fun ensureScratchFloats(required: Int) {
        if (scratchFloats.size < required) {
            scratchFloats = FloatArray(required)
        }
    }

    private fun convertLinearPcmToPcm16Le(
        inputBuffer: ByteBuffer,
        encoding: Int,
        remaining: Int,
    ): Int {
        val pos = inputBuffer.position()
        val limit = inputBuffer.limit()
        var outIndex = 0
        when (encoding) {
            C.ENCODING_PCM_8BIT -> {
                val outSize = remaining * 2
                ensureScratchBytes(outSize)
                var i = pos
                while (i < limit) {
                    scratchBytes[outIndex++] = 0
                    scratchBytes[outIndex++] = (inputBuffer.get(i).toInt() xor 0x80).toByte()
                    i++
                }
                inputBuffer.position(limit)
            }

            C.ENCODING_PCM_16BIT_BIG_ENDIAN -> {
                val sampleBytes = (remaining / 2) * 2
                ensureScratchBytes(sampleBytes)
                var i = pos
                val end = pos + sampleBytes
                while (i < end) {
                    scratchBytes[outIndex++] = inputBuffer.get(i + 1)
                    scratchBytes[outIndex++] = inputBuffer.get(i)
                    i += 2
                }
                inputBuffer.position(end)
            }

            C.ENCODING_PCM_24BIT -> {
                val sampleCount = remaining / 3
                val outSize = sampleCount * 2
                ensureScratchBytes(outSize)
                var i = pos
                val end = pos + sampleCount * 3
                while (i < end) {
                    scratchBytes[outIndex++] = inputBuffer.get(i + 1)
                    scratchBytes[outIndex++] = inputBuffer.get(i + 2)
                    i += 3
                }
                inputBuffer.position(end)
            }

            C.ENCODING_PCM_24BIT_BIG_ENDIAN -> {
                val sampleCount = remaining / 3
                val outSize = sampleCount * 2
                ensureScratchBytes(outSize)
                var i = pos
                val end = pos + sampleCount * 3
                while (i < end) {
                    scratchBytes[outIndex++] = inputBuffer.get(i + 1)
                    scratchBytes[outIndex++] = inputBuffer.get(i)
                    i += 3
                }
                inputBuffer.position(end)
            }

            C.ENCODING_PCM_32BIT -> {
                val sampleCount = remaining / 4
                val outSize = sampleCount * 2
                ensureScratchBytes(outSize)
                var i = pos
                val end = pos + sampleCount * 4
                while (i < end) {
                    scratchBytes[outIndex++] = inputBuffer.get(i + 2)
                    scratchBytes[outIndex++] = inputBuffer.get(i + 3)
                    i += 4
                }
                inputBuffer.position(end)
            }

            C.ENCODING_PCM_32BIT_BIG_ENDIAN -> {
                val sampleCount = remaining / 4
                val outSize = sampleCount * 2
                ensureScratchBytes(outSize)
                var i = pos
                val end = pos + sampleCount * 4
                while (i < end) {
                    scratchBytes[outIndex++] = inputBuffer.get(i + 1)
                    scratchBytes[outIndex++] = inputBuffer.get(i)
                    i += 4
                }
                inputBuffer.position(end)
            }
        }
        return outIndex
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
