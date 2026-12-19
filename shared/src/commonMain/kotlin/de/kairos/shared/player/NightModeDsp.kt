package de.kairos.shared.player

import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Plattformunabhängiger Echtzeit-PCM-DSP-Kern für den Kairos-Nachtmodus.
 *
 * Signalkette pro Audio-Frame (kanalverkoppelt für stabiles Stereo-/Surround-Klangbild):
 * 1. **Bass-Absenkung (Low-Shelf ~120 Hz, -4,5 dB):** dämpft dröhnende Explosionen und LFE-Rumpeln,
 *    während Stimmen (300 Hz – 4 kHz) neutral bleiben.
 * 2. **Dynamikkompressor (RMS/Peak-Hüllkurve, Threshold -24 dBFS, Ratio 4:1, Soft-Knee 6 dB,
 *    Attack 8 ms, Release 180 ms, Makeup +5,5 dB):** hebt leise Dialoge deutlich an und bändigt laute Effekte.
 * 3. **Soft-Peak-Limiter (Ceiling -1,5 dBFS mit `tanh`-Sättigung):** verhindert hartes Clipping und
 *    erschreckende Lautstärkespitzen.
 * 4. **Klickfreie Überblendung (~20 ms Wet/Dry-Rampe):** ermöglicht verzögerungsfreies Umschalten
 *    im laufenden Betrieb ohne Knackgeräusche; im deaktivierten Ruhezustand erfolgt ein verlustfreier
 *    1:1-Passthrough.
 */
class NightModeDsp(
    initialEnabled: Boolean = false,
) {
    /**
     * Thread-sicherer Live-Schalter für den Nachtmodus (z. B. aus UI-/Player-Thread).
     */
    @Volatile
    var enabled: Boolean = initialEnabled

    private var sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ
    private var channelCount: Int = DEFAULT_CHANNEL_COUNT

    // Biquad-Low-Shelf-Koeffizienten (Direct Form II Transposed)
    private var b0: Double = 1.0
    private var b1: Double = 0.0
    private var b2: Double = 0.0
    private var a1: Double = 0.0
    private var a2: Double = 0.0

    // Pro-Kanal-Filterzustände & Scratch-Puffer (keine Allokationen im Audio-Callback)
    private var z1: DoubleArray = DoubleArray(MAX_CHANNELS)
    private var z2: DoubleArray = DoubleArray(MAX_CHANNELS)
    private var dryFrame: DoubleArray = DoubleArray(MAX_CHANNELS)
    private var filteredFrame: DoubleArray = DoubleArray(MAX_CHANNELS)

    // Kompressor-Zeitkonstanten & Zustand
    private var attackCoeff: Double = 0.0
    private var releaseCoeff: Double = 0.0
    private var envelope: Double = 0.0

    // Wet/Dry-Rampe für klickfreies Live-Umschalten
    private var rampStep: Double = 0.0
    private var wetMix: Double = if (initialEnabled) 1.0 else 0.0

    init {
        configure(DEFAULT_SAMPLE_RATE_HZ, DEFAULT_CHANNEL_COUNT)
    }

    /**
     * Konfiguriert Abtastrate und Kanalanzahl (1..8 Kanäle) und berechnet Filter- sowie
     * Zeitkonstanten neu. Setzt interne Filter- und Hüllkurvenzustände sauber zurück.
     */
    fun configure(sampleRateHz: Int, channelCount: Int) {
        val safeRate = sampleRateHz.coerceAtLeast(8_000)
        val safeChannels = channelCount.coerceIn(1, MAX_CHANNELS)
        this.sampleRateHz = safeRate
        this.channelCount = safeChannels

        if (z1.size < safeChannels) {
            z1 = DoubleArray(safeChannels)
            z2 = DoubleArray(safeChannels)
            dryFrame = DoubleArray(safeChannels)
            filteredFrame = DoubleArray(safeChannels)
        }

        computeLowShelfCoefficients(safeRate)
        attackCoeff = exp(-1.0 / (ATTACK_SEC * safeRate))
        releaseCoeff = exp(-1.0 / (RELEASE_SEC * safeRate))
        rampStep = 1.0 / (CROSSFADE_SEC * safeRate)
        reset()
    }

    /**
     * Setzt Filter- und Hüllkurvenzustände zurück (z. B. nach Seek oder Media3-Flush)
     * und synchronisiert die Wet/Dry-Rampe auf den aktuellen [enabled]-Zustand.
     */
    fun reset() {
        resetFilterStates()
        wetMix = if (enabled) 1.0 else 0.0
    }

    /**
     * Verarbeitet verschachtelte (interleaved) 32-Bit-Float-PCM-Samples in-place im Bereich `[-1.0, 1.0]`.
     */
    fun processFloat(samples: FloatArray, sampleCount: Int = samples.size) {
        val count = sampleCount.coerceIn(0, samples.size)
        val chCount = channelCount
        val frameCount = count / chCount
        if (frameCount <= 0) return

        val targetEnabled = enabled
        if (!targetEnabled && wetMix <= 0.0) return

        var offset = 0
        for (frame in 0 until frameCount) {
            val mix = advanceWetMix(targetEnabled)
            if (mix <= 0.0 && !targetEnabled) {
                resetFilterStates()
                return
            }

            for (ch in 0 until chCount) {
                dryFrame[ch] = samples[offset + ch].toDouble()
            }

            val compGain = processFrameDynamics(chCount)
            for (ch in 0 until chCount) {
                val wet = softLimit(filteredFrame[ch] * compGain)
                val dry = dryFrame[ch]
                samples[offset + ch] = (dry + (wet - dry) * mix).toFloat()
            }
            offset += chCount
        }
    }

    /**
     * Verarbeitet verschachtelte 16-Bit-Signed-PCM-Samples (`ShortArray`) in-place.
     */
    fun processPcm16(samples: ShortArray, sampleCount: Int = samples.size) {
        val count = sampleCount.coerceIn(0, samples.size)
        val chCount = channelCount
        val frameCount = count / chCount
        if (frameCount <= 0) return

        val targetEnabled = enabled
        if (!targetEnabled && wetMix <= 0.0) return

        var offset = 0
        for (frame in 0 until frameCount) {
            val mix = advanceWetMix(targetEnabled)
            if (mix <= 0.0 && !targetEnabled) {
                resetFilterStates()
                return
            }

            for (ch in 0 until chCount) {
                dryFrame[ch] = samples[offset + ch].toDouble() * INV_PCM16_SCALE
            }

            val compGain = processFrameDynamics(chCount)
            for (ch in 0 until chCount) {
                val wet = softLimit(filteredFrame[ch] * compGain)
                val dry = dryFrame[ch]
                val out = dry + (wet - dry) * mix
                samples[offset + ch] = doubleToPcm16(out)
            }
            offset += chCount
        }
    }

    /**
     * Verarbeitet verschachtelte 16-Bit-Signed-Little-Endian-PCM-Bytes in-place (z. B. aus Media3-Audio-Puffern).
     */
    fun processPcm16LittleEndian(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
    ) {
        if (offset < 0 || length <= 0 || offset >= bytes.size) return
        val clampedLength = length.coerceAtMost(bytes.size - offset)
        val chCount = channelCount
        val bytesPerFrame = chCount * 2
        val frameCount = clampedLength / bytesPerFrame
        if (frameCount <= 0) return

        val targetEnabled = enabled
        if (!targetEnabled && wetMix <= 0.0) return

        var byteIndex = offset
        for (frame in 0 until frameCount) {
            val mix = advanceWetMix(targetEnabled)
            if (mix <= 0.0 && !targetEnabled) {
                resetFilterStates()
                return
            }

            for (ch in 0 until chCount) {
                val lo = bytes[byteIndex + ch * 2].toInt() and 0xFF
                val hi = bytes[byteIndex + ch * 2 + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort()
                dryFrame[ch] = sample.toDouble() * INV_PCM16_SCALE
            }

            val compGain = processFrameDynamics(chCount)
            for (ch in 0 until chCount) {
                val wet = softLimit(filteredFrame[ch] * compGain)
                val dry = dryFrame[ch]
                val pcm16 = doubleToPcm16(dry + (wet - dry) * mix).toInt()
                bytes[byteIndex + ch * 2] = (pcm16 and 0xFF).toByte()
                bytes[byteIndex + ch * 2 + 1] = ((pcm16 ushr 8) and 0xFF).toByte()
            }
            byteIndex += bytesPerFrame
        }
    }

    private fun advanceWetMix(targetEnabled: Boolean): Double {
        val next = if (targetEnabled) {
            (wetMix + rampStep).coerceAtMost(1.0)
        } else {
            (wetMix - rampStep).coerceAtLeast(0.0)
        }
        wetMix = next
        return next
    }

    private fun processFrameDynamics(chCount: Int): Double {
        var sumSq = 0.0
        var peak = 0.0

        for (ch in 0 until chCount) {
            val x = dryFrame[ch]
            val y = b0 * x + z1[ch]
            var nextZ1 = b1 * x - a1 * y + z2[ch]
            var nextZ2 = b2 * x - a2 * y
            if (abs(nextZ1) < DENORMAL_GUARD) nextZ1 = 0.0
            if (abs(nextZ2) < DENORMAL_GUARD) nextZ2 = 0.0
            z1[ch] = nextZ1
            z2[ch] = nextZ2
            filteredFrame[ch] = y

            sumSq += y * y
            val absY = abs(y)
            if (absY > peak) peak = absY
        }

        val rms = sqrt(sumSq / chCount)
        val detector = max(rms, peak * INV_SQRT2)
        val coeff = if (detector > envelope) attackCoeff else releaseCoeff
        envelope = coeff * envelope + (1.0 - coeff) * detector
        if (envelope < DENORMAL_GUARD) envelope = 0.0

        val levelDb = if (envelope > 1e-9) 20.0 * log10(envelope) else -180.0
        val reductionDb = computeGainReductionDb(levelDb)
        return 10.0.pow((MAKEUP_GAIN_DB - reductionDb) / 20.0)
    }

    private fun computeGainReductionDb(levelDb: Double): Double {
        val lowerKnee = THRESHOLD_DB - HALF_KNEE_DB
        val upperKnee = THRESHOLD_DB + HALF_KNEE_DB
        return when {
            levelDb <= lowerKnee -> 0.0
            levelDb >= upperKnee -> (levelDb - THRESHOLD_DB) * COMP_SLOPE
            else -> {
                val x = levelDb - lowerKnee
                COMP_SLOPE * x * x / (2.0 * KNEE_DB)
            }
        }
    }

    private fun softLimit(sample: Double): Double {
        val magnitude = abs(sample)
        if (magnitude <= LIMITER_SOFT_START) return sample
        val excess = magnitude - LIMITER_SOFT_START
        val limited = LIMITER_SOFT_START + LIMITER_HEADROOM * tanh(excess / LIMITER_HEADROOM)
        return sign(sample) * limited
    }

    private fun computeLowShelfCoefficients(sampleRate: Int) {
        val fc = LOW_SHELF_FREQ_HZ.coerceAtMost(sampleRate * 0.45)
        val a = 10.0.pow(LOW_SHELF_GAIN_DB / 40.0)
        val w0 = 2.0 * PI * fc / sampleRate
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = (sinW0 / 2.0) * sqrt((a + 1.0 / a) * (1.0 / LOW_SHELF_SLOPE - 1.0) + 2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val rawB0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val rawB1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
        val rawB2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val rawA0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
        val rawA1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
        val rawA2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha

        b0 = rawB0 / rawA0
        b1 = rawB1 / rawA0
        b2 = rawB2 / rawA0
        a1 = rawA1 / rawA0
        a2 = rawA2 / rawA0
    }

    private fun resetFilterStates() {
        z1.fill(0.0)
        z2.fill(0.0)
        envelope = 0.0
    }

    private fun doubleToPcm16(value: Double): Short {
        val scaled = (value * PCM16_MAX_SCALE).roundToInt()
        return scaled.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE_HZ: Int = 48_000
        const val DEFAULT_CHANNEL_COUNT: Int = 2
        const val MAX_CHANNELS: Int = 8

        // Bass-Rumble-Absenkung (~120 Hz, -4,5 dB)
        internal const val LOW_SHELF_FREQ_HZ: Double = 120.0
        internal const val LOW_SHELF_GAIN_DB: Double = -4.5
        private const val LOW_SHELF_SLOPE: Double = 0.70710678

        // Dynamikkompressor
        internal const val THRESHOLD_DB: Double = -24.0
        internal const val RATIO: Double = 4.0
        private const val COMP_SLOPE: Double = 1.0 - 1.0 / RATIO
        private const val KNEE_DB: Double = 6.0
        private const val HALF_KNEE_DB: Double = KNEE_DB * 0.5
        private const val ATTACK_SEC: Double = 0.008
        private const val RELEASE_SEC: Double = 0.180
        internal const val MAKEUP_GAIN_DB: Double = 5.5

        // Soft-Peak-Limiter (-1,5 dBFS Ceiling)
        internal val LIMITER_CEILING: Double = 10.0.pow(-1.5 / 20.0)
        private val LIMITER_SOFT_START: Double = LIMITER_CEILING * 0.80
        private val LIMITER_HEADROOM: Double = LIMITER_CEILING - LIMITER_SOFT_START

        // Wet/Dry-Überblendung (20 ms)
        private const val CROSSFADE_SEC: Double = 0.020

        private const val INV_SQRT2: Double = 0.7071067811865475
        private const val INV_PCM16_SCALE: Double = 1.0 / 32768.0
        private const val PCM16_MAX_SCALE: Double = 32767.0
        private const val DENORMAL_GUARD: Double = 1e-18
    }
}
