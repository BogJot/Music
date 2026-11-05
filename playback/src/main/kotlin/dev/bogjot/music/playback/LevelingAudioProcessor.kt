package dev.bogjot.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.bogjot.music.domain.LoudnessLeveler
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Обработчик звука плеера: прогоняет PCM через [LoudnessLeveler] (одинаковая громкость). */
@OptIn(UnstableApi::class)
internal class LevelingAudioProcessor(private val leveler: LoudnessLeveler) : BaseAudioProcessor() {

    private var buffer = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        // Другие форматы просто пропускаем без обработки (NOT_SET = обработчик выключен).
        return if (supported) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val isFloat = format.encoding == C.ENCODING_PCM_FLOAT
        val sampleBytes = if (isFloat) 4 else 2
        val count = bytes / sampleBytes
        if (buffer.size < count) buffer = FloatArray(count)

        val input = inputBuffer.order(ByteOrder.nativeOrder())
        if (isFloat) {
            for (i in 0 until count) buffer[i] = input.getFloat()
        } else {
            for (i in 0 until count) buffer[i] = input.getShort() / 32768f
        }
        // Хвост, не делящийся на сэмпл (не бывает, но на всякий случай), просто пропускаем.
        input.position(input.limit())

        val frames = count / format.channelCount
        leveler.process(buffer, frames, format.channelCount, format.sampleRate)

        val out = replaceOutputBuffer(count * sampleBytes).order(ByteOrder.nativeOrder())
        if (isFloat) {
            for (i in 0 until count) out.putFloat(buffer[i])
        } else {
            for (i in 0 until count) out.putShort((buffer[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }
}
