package com.beyondvision.playme

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs [Equalizer] on ExoPlayer's decoded audio (16-bit or float PCM), using the preset in [EqState].
 * Always active, so a preset chosen mid-song glides in at once.
 */
@OptIn(UnstableApi::class)
class EqAudioProcessor : BaseAudioProcessor() {
    private val eq = Equalizer()
    private var samples = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val e = inputAudioFormat.encoding
        if (e != C.ENCODING_PCM_16BIT && e != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        eq.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val count = if (float) bytes / 4 else bytes / 2
        val channels = maxOf(1, inputAudioFormat.channelCount)
        val out = replaceOutputBuffer(bytes).order(ByteOrder.nativeOrder())
        val p = EqState.preset
        if (!eq.prepare(p.bass, p.mid, p.treble)) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (samples.size < count) samples = FloatArray(count)
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        if (float) for (i in 0 until count) samples[i] = input.getFloat()
        else for (i in 0 until count) samples[i] = input.getShort() / 32768f
        eq.process(samples, count / channels)
        if (float) for (i in 0 until count) out.putFloat(samples[i])
        else for (i in 0 until count) out.putShort((samples[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        out.flip()
    }

    override fun onFlush() = eq.reset()
}
