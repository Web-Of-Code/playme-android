package com.beyondvision.playme

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** The Windows EQ presets (`EqualizerPresets.cs`), with their bass, mid and treble gains in dB. */
enum class EqPreset(val bass: Double, val mid: Double, val treble: Double) {
    Flat(0.0, 0.0, 0.0),
    BassBoost(7.0, 0.0, 0.0),
    TrebleBoost(0.0, 0.0, 6.0),
    Vocal(-2.0, 4.0, 1.0),
    Loudness(6.0, -1.0, 5.0),
}

/** The preset the audio path uses now. Set by [Settings]; read on the audio thread. */
object EqState {
    @Volatile
    var preset: EqPreset = EqPreset.Flat
}

/**
 * Three-band tone control on interleaved float samples, ported from the Windows `PlayME.Audio/Equalizer.cs`:
 * a low shelf (100 Hz), a mid peak (1 kHz) and a high shelf (8 kHz) as RBJ biquads, with a preamp that cancels
 * the largest boost. Gain changes glide over about 20 ms, so switching presets does not click. A soft limiter
 * catches peaks above 0.9 instead of clipping them hard.
 */
class Equalizer {
    private companion object {
        const val BASS_HZ = 100.0
        const val MID_HZ = 1000.0
        const val MID_Q = 0.7
        const val TREBLE_HZ = 8000.0
        const val BANDS = 3

        /** Frames per coefficient update while gains glide. */
        const val BLOCK = 32
        const val GLIDE_SECONDS = 0.020

        /** Peaks below this pass through the limiter untouched. */
        const val LIMIT_KNEE = 0.9f
    }

    private val b0 = FloatArray(BANDS)
    private val b1 = FloatArray(BANDS)
    private val b2 = FloatArray(BANDS)
    private val a1 = FloatArray(BANDS)
    private val a2 = FloatArray(BANDS)
    private var state = FloatArray(0)
    private var sampleRate = 48000
    private var channels = 2
    private var preamp = 1f

    private var primed = false
    private var bass = 0.0
    private var mid = 0.0
    private var treble = 0.0
    private var targetBass = 0.0
    private var targetMid = 0.0
    private var targetTreble = 0.0
    private var stepBass = 0.0
    private var stepMid = 0.0
    private var stepTreble = 0.0
    private var glideBlocks = 0

    fun configure(sampleRate: Int, channels: Int) {
        this.sampleRate = sampleRate
        this.channels = max(1, channels)
        state = FloatArray(this.channels * BANDS * 2)
        update()
    }

    /** Clears the filters' memory, for a seek or a new song. */
    fun reset() = state.fill(0f)

    /**
     * Sets the tone (dB) to glide towards. The first call snaps to it, since nothing has played yet.
     * Returns false when the audio would pass through unchanged.
     */
    fun prepare(bassDb: Double, midDb: Double, trebleDb: Double): Boolean {
        if (!primed) {
            primed = true
            bass = bassDb; mid = midDb; treble = trebleDb
            targetBass = bassDb; targetMid = midDb; targetTreble = trebleDb
            update()
        } else if (bassDb != targetBass || midDb != targetMid || trebleDb != targetTreble) {
            targetBass = bassDb; targetMid = midDb; targetTreble = trebleDb
            glideBlocks = max(1, ceil(GLIDE_SECONDS * sampleRate / BLOCK).toInt())
            stepBass = (targetBass - bass) / glideBlocks
            stepMid = (targetMid - mid) / glideBlocks
            stepTreble = (targetTreble - treble) / glideBlocks
        }
        return glideBlocks > 0 || !isFlat
    }

    private val isFlat get() = bass == 0.0 && mid == 0.0 && treble == 0.0

    /** Filters [frames] interleaved frames of [samples] in place. */
    fun process(samples: FloatArray, frames: Int) {
        var start = 0
        while (start < frames) {
            if (glideBlocks > 0) {
                if (--glideBlocks == 0) {
                    bass = targetBass; mid = targetMid; treble = targetTreble
                } else {
                    bass += stepBass; mid += stepMid; treble += stepTreble
                }
                update()
                if (isFlat) state.fill(0f) // filters are out of the path now; start clean when they come back
            }
            if (!isFlat) {
                val end = min(frames, start + BLOCK)
                for (i in start until end) {
                    for (ch in 0 until channels) {
                        var x = samples[i * channels + ch] * preamp
                        for (b in 0 until BANDS) {
                            val s = (ch * BANDS + b) * 2
                            // Transposed direct form II.
                            val y = b0[b] * x + state[s]
                            state[s] = b1[b] * x - a1[b] * y + state[s + 1]
                            state[s + 1] = b2[b] * x - a2[b] * y
                            x = y
                        }
                        samples[i * channels + ch] = softLimit(x)
                    }
                }
            }
            start += BLOCK
        }
    }

    private fun update() {
        lowShelf(0, sampleRate.toDouble(), BASS_HZ, bass)
        peak(1, sampleRate.toDouble(), MID_HZ, MID_Q, mid)
        highShelf(2, sampleRate.toDouble(), TREBLE_HZ, treble)
        preamp = 10.0.pow(-max(0.0, max(bass, max(mid, treble))) / 20).toFloat()
    }

    private fun lowShelf(band: Int, rate: Double, hz: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = omega(rate, hz)
        val c = cos(w)
        val beta = 2 * sqrt(a) * (sin(w) / 2 * sqrt(2.0))
        set(
            band,
            a * ((a + 1) - (a - 1) * c + beta),
            2 * a * ((a - 1) - (a + 1) * c),
            a * ((a + 1) - (a - 1) * c - beta),
            (a + 1) + (a - 1) * c + beta,
            -2 * ((a - 1) + (a + 1) * c),
            (a + 1) + (a - 1) * c - beta,
        )
    }

    private fun highShelf(band: Int, rate: Double, hz: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = omega(rate, hz)
        val c = cos(w)
        val beta = 2 * sqrt(a) * (sin(w) / 2 * sqrt(2.0))
        set(
            band,
            a * ((a + 1) + (a - 1) * c + beta),
            -2 * a * ((a - 1) + (a + 1) * c),
            a * ((a + 1) + (a - 1) * c - beta),
            (a + 1) - (a - 1) * c + beta,
            2 * ((a - 1) - (a + 1) * c),
            (a + 1) - (a - 1) * c - beta,
        )
    }

    private fun peak(band: Int, rate: Double, hz: Double, q: Double, db: Double) {
        val a = 10.0.pow(db / 40)
        val w = omega(rate, hz)
        val c = cos(w)
        val alpha = sin(w) / (2 * q)
        set(band, 1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }

    private fun omega(rate: Double, hz: Double) = 2 * PI * min(hz, rate * 0.45) / rate

    /** Stores normalized coefficients (a0 = 1). */
    private fun set(band: Int, nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0[band] = (nb0 / na0).toFloat()
        b1[band] = (nb1 / na0).toFloat()
        b2[band] = (nb2 / na0).toFloat()
        a1[band] = (na1 / na0).toFloat()
        a2[band] = (na2 / na0).toFloat()
    }
}

/** Identity below the knee, then a tanh curve that approaches full scale without a hard corner. */
internal fun softLimit(x: Float): Float {
    val magnitude = abs(x)
    if (magnitude <= 0.9f) return x
    val room = 1f - 0.9f
    val limited = 0.9f + room * tanh((magnitude - 0.9f) / room)
    return if (x < 0) -limited else limited
}
