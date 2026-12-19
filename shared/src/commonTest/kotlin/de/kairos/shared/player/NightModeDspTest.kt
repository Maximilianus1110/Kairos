package de.kairos.shared.player

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NightModeDspTest {

    private fun generateStereoSineFloat(
        sampleRate: Int,
        durationSec: Double,
        freqHz: Double,
        amplitude: Float,
    ): FloatArray {
        val frames = (sampleRate * durationSec).toInt()
        val out = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).toFloat()
            out[i * 2] = s
            out[i * 2 + 1] = s
        }
        return out
    }

    private fun rmsRange(samples: FloatArray, startIndex: Int, endIndex: Int): Double {
        var sumSq = 0.0
        val count = endIndex - startIndex
        for (i in startIndex until endIndex) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / count)
    }

    private fun peakRange(samples: FloatArray, startIndex: Int, endIndex: Int): Float {
        var maxAbs = 0f
        for (i in startIndex until endIndex) {
            val a = abs(samples[i])
            if (a > maxAbs) maxAbs = a
        }
        return maxAbs
    }

    @Test
    fun disabledBypassIsExactIdentityForFloatPcm16AndLittleEndianBytes() {
        val dsp = NightModeDsp(initialEnabled = false)
        dsp.configure(48_000, 2)

        val floatInput = generateStereoSineFloat(48_000, 0.05, 1_000.0, 0.4f)
        val floatExpected = floatInput.copyOf()
        dsp.processFloat(floatInput)
        assertContentEquals(floatExpected, floatInput)

        val shortInput = ShortArray(400) { idx -> ((idx * 137) % 20_000 - 10_000).toShort() }
        val shortExpected = shortInput.copyOf()
        dsp.processPcm16(shortInput)
        assertContentEquals(shortExpected, shortInput)

        val byteInput = ByteArray(400) { idx -> (idx * 31).toByte() }
        val byteExpected = byteInput.copyOf()
        dsp.processPcm16LittleEndian(byteInput)
        assertContentEquals(byteExpected, byteInput)
    }

    @Test
    fun quietDialogueIsBoostedSignificantly() {
        val dsp = NightModeDsp(initialEnabled = true)
        dsp.configure(48_000, 2)

        // Leiser 1-kHz-Dialog (~-28 dBFS Peak)
        val signal = generateStereoSineFloat(48_000, 0.25, 1_000.0, 0.04f)
        val inputRms = rmsRange(signal, signal.size / 2, signal.size)

        dsp.processFloat(signal)
        val outputRms = rmsRange(signal, signal.size / 2, signal.size)

        val boostRatio = outputRms / inputRms
        assertTrue(
            boostRatio > 1.5,
            "Leise Dialoge müssen deutlich angehoben werden (erwartet > 1,5x, erhalten $boostRatio)"
        )
        assertTrue(
            boostRatio < 2.2,
            "Makeup-Gain darf leise Dialoge nicht übersteuern (erwartet < 2,2x, erhalten $boostRatio)"
        )
    }

    @Test
    fun loudExplosionPeakIsAttenuatedBelowCeilingWithoutClipping() {
        val dsp = NightModeDsp(initialEnabled = true)
        dsp.configure(48_000, 2)

        // Laute Explosion / Bass-Spitze nahe 0 dBFS (80 Hz + Full-Scale-Transiente)
        val signal = generateStereoSineFloat(48_000, 0.25, 80.0, 0.98f)
        // Zusätzlich ein harter 1,5x-Peak als Transiente
        signal[20] = 1.5f
        signal[21] = -1.5f

        val inputSteadyRms = rmsRange(signal, signal.size / 2, signal.size)
        dsp.processFloat(signal)

        val overallPeak = peakRange(signal, 0, signal.size)
        val outputSteadyRms = rmsRange(signal, signal.size / 2, signal.size)

        assertTrue(
            overallPeak <= NightModeDsp.LIMITER_CEILING.toFloat() + 1e-4f,
            "Soft-Limiter muss Spitzen unterhalb des Ceilings halten (Peak=$overallPeak, Ceiling=${NightModeDsp.LIMITER_CEILING})"
        )
        assertTrue(
            outputSteadyRms < inputSteadyRms * 0.45,
            "Laute Bass-/Explosions-Signale müssen stark gedämpft werden (in=$inputSteadyRms, out=$outputSteadyRms)"
        )
    }

    @Test
    fun lowFrequencyRumbleIsAttenuatedMoreThanMidrangeDialogue() {
        val sampleRate = 48_000
        val bassDsp = NightModeDsp(initialEnabled = true).apply { configure(sampleRate, 2) }
        val midDsp = NightModeDsp(initialEnabled = true).apply { configure(sampleRate, 2) }

        // Beide Signale unterhalb des Kompressor-Thresholds (-30 dBFS Peak), sodass der Low-Shelf isoliert messbar ist
        val bass = generateStereoSineFloat(sampleRate, 0.25, 50.0, 0.03f)
        val mid = generateStereoSineFloat(sampleRate, 0.25, 1_500.0, 0.03f)

        bassDsp.processFloat(bass)
        midDsp.processFloat(mid)

        val bassRms = rmsRange(bass, bass.size / 2, bass.size)
        val midRms = rmsRange(mid, mid.size / 2, mid.size)

        assertTrue(
            bassRms < midRms * 0.72,
            "50-Hz-Rumpeln muss gegenüber 1,5-kHz-Stimmen abgesenkt werden (bass=$bassRms, mid=$midRms)"
        )
    }

    @Test
    fun smoothLiveToggleProducesNoLargeStepDiscontinuity() {
        val sampleRate = 48_000
        val dsp = NightModeDsp(initialEnabled = false)
        dsp.configure(sampleRate, 1)

        // Konstantes DC-ähnliches oder langsames 200-Hz-Signal (Amplitude 0.35 -> klarer Unterschied zwischen Dry & Wet)
        val frames = sampleRate / 10 // 100 ms
        val firstHalf = FloatArray(frames) { i -> (sin(2.0 * PI * 200.0 * i / sampleRate) * 0.35).toFloat() }
        val secondHalf = FloatArray(frames) { i ->
            val idx = frames + i
            (sin(2.0 * PI * 200.0 * idx / sampleRate) * 0.35).toFloat()
        }

        // Erste Hälfte ausgeschaltet
        dsp.processFloat(firstHalf)
        val lastBeforeToggle = firstHalf.last()

        // Live einschalten
        dsp.enabled = true
        dsp.processFloat(secondHalf)

        val boundaryJump = abs(secondHalf.first() - lastBeforeToggle)
        assertTrue(
            boundaryJump < 0.03f,
            "Umschalten im Betrieb darf keinen hörbaren Klick-Sprung erzeugen (Sprung=$boundaryJump)"
        )

        // Danach wieder live ausschalten und prüfen, dass nach >20 ms wieder exakter Passthrough gilt
        dsp.enabled = false
        val fadeOutBlock = FloatArray(sampleRate / 20) { i ->
            (sin(2.0 * PI * 200.0 * i / sampleRate) * 0.35).toFloat()
        }
        dsp.processFloat(fadeOutBlock)

        val afterFade = FloatArray(256) { i -> (i / 256f) * 0.25f }
        val expectedPassthrough = afterFade.copyOf()
        dsp.processFloat(afterFade)
        assertContentEquals(expectedPassthrough, afterFade)
    }

    @Test
    fun multichannelAndPcm16LittleEndianMatchPcm16Processing() {
        val sampleRate = 48_000
        val channels = 6 // 5.1 Surround
        val frames = 2_400

        val shortDsp = NightModeDsp(initialEnabled = true).apply { configure(sampleRate, channels) }
        val byteDsp = NightModeDsp(initialEnabled = true).apply { configure(sampleRate, channels) }

        val shorts = ShortArray(frames * channels)
        val bytes = ByteArray(shorts.size * 2)
        for (f in 0 until frames) {
            val base = sin(2.0 * PI * 440.0 * f / sampleRate)
            for (ch in 0 until channels) {
                val amp = if (ch == 3) 0.9 else 0.05 // Kanal 3 = LFE-Spitze, Rest leiser Dialog
                val s = (base * amp * 30_000.0).toInt().toShort()
                val idx = f * channels + ch
                shorts[idx] = s
                bytes[idx * 2] = (s.toInt() and 0xFF).toByte()
                bytes[idx * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
            }
        }

        shortDsp.processPcm16(shorts)
        byteDsp.processPcm16LittleEndian(bytes)

        for (i in shorts.indices) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            val reconstructed = ((hi shl 8) or lo).toShort()
            assertEquals(shorts[i], reconstructed, "Abweichung an Sample $i im 5.1-Stream")
        }
    }
}
