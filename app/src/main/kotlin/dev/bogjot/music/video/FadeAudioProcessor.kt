@file:OptIn(UnstableApi::class)

package dev.bogjot.music.video

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Плавное появление и затухание звука: первые [fadeInMs] громкость растёт от нуля,
 * последние [fadeOutMs] (до [durationMs]) — падает до нуля. Работает с обычным 16-битным звуком.
 */
class FadeAudioProcessor(
    private val durationMs: Long,
    private val fadeInMs: Long,
    private val fadeOutMs: Long,
) : BaseAudioProcessor() {
    private var sampleRate = 0
    private var channels = 0
    private var framesDone = 0L

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || (fadeInMs <= 0 && fadeOutMs <= 0)) {
            return AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        out.order(ByteOrder.nativeOrder())
        while (input.remaining() >= 2 * channels) {
            val gain = gainAt(framesDone * 1000.0 / sampleRate)
            repeat(channels) {
                val v = input.short
                out.putShort((v * gain).toInt().coerceIn(-32768, 32767).toShort())
            }
            framesDone++
        }
        out.flip()
    }

    private fun gainAt(ms: Double): Float {
        var g = 1.0
        if (fadeInMs > 0) g = minOf(g, ms / fadeInMs)
        if (fadeOutMs > 0) g = minOf(g, (durationMs - ms) / fadeOutMs)
        return g.coerceIn(0.0, 1.0).toFloat()
    }

    override fun onFlush() {
        framesDone = 0
    }

    override fun onReset() {
        framesDone = 0
    }
}
