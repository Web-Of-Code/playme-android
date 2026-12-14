package com.beyondvision.playme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class EqualizerTest {
    private val rate = 48000

    /** Gain in dB of a mono sine at [hz] through [preset], measured after the filters settle. */
    private fun gainDb(preset: EqPreset, hz: Double, amplitude: Float = 0.1f): Double {
        val eq = Equalizer().apply { configure(rate, 1) }
        eq.prepare(preset.bass, preset.mid, preset.treble)
        val n = rate // one second
        val x = FloatArray(n) { (amplitude * sin(2 * PI * hz * it / rate)).toFloat() }
        val y = x.copyOf()
        eq.process(y, n)
        val from = n / 2
        fun rms(a: FloatArray) = sqrt((from until n).sumOf { (a[it] * a[it]).toDouble() } / (n - from))
        return 20 * log10(rms(y) / rms(x))
    }

    @Test
    fun presetsMatchWindows() {
        assertEquals(listOf(0.0, 0.0, 0.0), EqPreset.Flat.let { listOf(it.bass, it.mid, it.treble) })
        assertEquals(listOf(7.0, 0.0, 0.0), EqPreset.BassBoost.let { listOf(it.bass, it.mid, it.treble) })
        assertEquals(listOf(0.0, 0.0, 6.0), EqPreset.TrebleBoost.let { listOf(it.bass, it.mid, it.treble) })
        assertEquals(listOf(-2.0, 4.0, 1.0), EqPreset.Vocal.let { listOf(it.bass, it.mid, it.treble) })
        assertEquals(listOf(6.0, -1.0, 5.0), EqPreset.Loudness.let { listOf(it.bass, it.mid, it.treble) })
    }

    @Test
    fun flatPassesThroughUntouched() {
        val eq = Equalizer().apply { configure(rate, 2) }
        assertFalse(eq.prepare(0.0, 0.0, 0.0))
        val x = FloatArray(512) { sin(it * 0.1).toFloat() * 0.5f }
        val y = x.copyOf()
        eq.process(y, 256)
        assertTrue(x.contentEquals(y))
    }

    @Test
    fun bassBoostRaisesBassOverTrebleByAboutSevenDb() {
        val low = gainDb(EqPreset.BassBoost, 40.0)
        val high = gainDb(EqPreset.BassBoost, 12000.0)
        // The preamp takes 7 dB off everything, so treble drops and bass stays near 0 dB.
        assertEquals(0.0, low, 1.0)
        assertEquals(-7.0, high, 0.5)
    }

    @Test
    fun trebleBoostRaisesTreble() {
        assertEquals(0.0, gainDb(EqPreset.TrebleBoost, 16000.0), 1.0)
        assertEquals(-6.0, gainDb(EqPreset.TrebleBoost, 50.0), 0.5)
    }

    @Test
    fun vocalLiftsTheMids() {
        assertTrue(gainDb(EqPreset.Vocal, 1000.0) > gainDb(EqPreset.Vocal, 40.0) + 4)
    }

    @Test
    fun changingPresetGlidesInsteadOfJumping() {
        val eq = Equalizer().apply { configure(rate, 1) }
        assertFalse(eq.prepare(0.0, 0.0, 0.0))
        assertTrue(eq.prepare(7.0, 0.0, 0.0)) // a glide is pending
        val y = FloatArray(4800) { 0.1f }
        eq.process(y, y.size)
        // No sample jumps by more than a small step while the gain moves.
        for (i in 1 until y.size) assertTrue("jump at $i", abs(y[i] - y[i - 1]) < 0.02f)
    }

    @Test
    fun softLimitKeepsPeaksUnderFullScale() {
        assertEquals(0.5f, softLimit(0.5f), 0f)
        assertEquals(-0.9f, softLimit(-0.9f), 0f)
        assertTrue(softLimit(0.95f) in 0.9f..0.95f)
        assertTrue(softLimit(3f) <= 1f && softLimit(3f) > 0.9f)
        assertTrue(softLimit(-3f) >= -1f && softLimit(-3f) < -0.9f)
    }
}
