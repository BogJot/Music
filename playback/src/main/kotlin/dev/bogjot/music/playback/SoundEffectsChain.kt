package dev.bogjot.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessorChain
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.bogjot.music.domain.BassBoost
import dev.bogjot.music.domain.Reverb
import dev.bogjot.music.domain.SincResampler
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Звуковой тракт плеера: выравнивание громкости → ревёрб → басс-буст (с защитой от перегруза) → темп (Sonic, тон не меняется) →
 * смена тона качественной интерполяцией.
 *
 * Скорость [PlaybackParameters.speed] и тон [PlaybackParameters.pitch] делятся так: тон (×pitch)
 * даёт [PitchResampler] — он ускоряет звук «как пластинку», и Sonic досдвигает темп на
 * speed / pitch, не трогая тон. Если тон меняется вместе со скоростью (slowed / nightcore), Sonic
 * вообще не работает — только чистая интерполяция без призвуков.
 */
@OptIn(UnstableApi::class)
internal class SoundEffectsChain(leveling: AudioProcessor, reverb: Reverb, bass: BassBoost) : AudioProcessorChain {
    private val sonic = SonicAudioProcessor()
    private val resampler = PitchResampler()
    private val processors = arrayOf<AudioProcessor>(leveling, EffectsAudioProcessor(reverb, bass), sonic, resampler)

    override fun getAudioProcessors(): Array<AudioProcessor> = processors

    override fun applyPlaybackParameters(playbackParameters: PlaybackParameters): PlaybackParameters {
        val speed = playbackParameters.speed
        val pitch = playbackParameters.pitch
        resampler.setRatio(pitch.toDouble())
        sonic.setSpeed(speed / pitch)
        sonic.setPitch(1f)
        return playbackParameters
    }

    override fun applySkipSilenceEnabled(skipSilenceEnabled: Boolean): Boolean = false

    override fun getMediaDuration(playoutDuration: Long): Long {
        // Время на выходе → время до смены тона → время в самой песне.
        val r = resampler.activeRatio
        val beforePitch = if (abs(r - 1.0) > 1e-4) (playoutDuration * r).toLong() else playoutDuration
        return if (sonic.isActive) sonic.getMediaDuration(beforePitch) else beforePitch
    }

    override fun getSkippedOutputFrameCount(): Long = 0
}

/** PCM ↔ float (16 бит или float). */
@OptIn(UnstableApi::class)
private fun supported(format: AudioProcessor.AudioFormat) =
    format.encoding == C.ENCODING_PCM_16BIT || format.encoding == C.ENCODING_PCM_FLOAT

private fun readFloats(input: ByteBuffer, isFloat: Boolean, into: FloatArray, count: Int) {
    val b = input.order(ByteOrder.nativeOrder())
    if (isFloat) for (i in 0 until count) into[i] = b.getFloat()
    else for (i in 0 until count) into[i] = b.getShort() / 32768f
    b.position(b.limit())
}

private fun writeFloats(out: ByteBuffer, isFloat: Boolean, from: FloatArray, count: Int) {
    if (isFloat) for (i in 0 until count) out.putFloat(from[i])
    else for (i in 0 until count) out.putShort((from[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
    out.flip()
}

/** Ревёрб и басс-буст; работает всегда, выключенные эффекты просто пропускают звук. */
@OptIn(UnstableApi::class)
internal class EffectsAudioProcessor(private val reverb: Reverb, private val bass: BassBoost) : BaseAudioProcessor() {
    private var buffer = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (supported(inputAudioFormat)) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        reverb.reset()
        bass.reset()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val sampleBytes = if (isFloat) 4 else 2
        val count = inputBuffer.remaining() / sampleBytes
        if (count == 0) { inputBuffer.position(inputBuffer.limit()); return }
        if (buffer.size < count) buffer = FloatArray(count)
        readFloats(inputBuffer, isFloat, buffer, count)
        val frames = count / inputAudioFormat.channelCount
        reverb.process(buffer, frames, inputAudioFormat.channelCount, inputAudioFormat.sampleRate)
        bass.process(buffer, frames, inputAudioFormat.channelCount, inputAudioFormat.sampleRate)
        writeFloats(replaceOutputBuffer(count * sampleBytes).order(ByteOrder.nativeOrder()), isFloat, buffer, count)
    }
}

/** Смена тона (и скорости вместе с ним) интерполяцией ([SincResampler]). */
@OptIn(UnstableApi::class)
internal class PitchResampler : BaseAudioProcessor() {
    @Volatile private var pendingRatio = 1.0
    /** Отношение, с которым работаем с последнего сброса. */
    @Volatile var activeRatio = 1.0
        private set
    private var resampler: SincResampler? = null
    private var buffer = FloatArray(0)

    fun setRatio(ratio: Double) { pendingRatio = ratio }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (supported(inputAudioFormat)) inputAudioFormat else AudioProcessor.AudioFormat.NOT_SET

    override fun isActive(): Boolean = super.isActive() && abs(pendingRatio - 1.0) > 1e-4

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        activeRatio = pendingRatio
        resampler = if (abs(activeRatio - 1.0) > 1e-4 && inputAudioFormat.channelCount > 0)
            SincResampler(inputAudioFormat.channelCount, activeRatio) else null
    }

    override fun onReset() { resampler = null; activeRatio = 1.0 }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val r = resampler ?: run { inputBuffer.position(inputBuffer.limit()); return }
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val sampleBytes = if (isFloat) 4 else 2
        val count = inputBuffer.remaining() / sampleBytes
        if (count == 0) { inputBuffer.position(inputBuffer.limit()); return }
        if (buffer.size < count) buffer = FloatArray(count)
        readFloats(inputBuffer, isFloat, buffer, count)
        val frames = r.process(buffer, count / inputAudioFormat.channelCount)
        emit(r, frames, isFloat, sampleBytes)
    }

    override fun onQueueEndOfStream() {
        val r = resampler ?: return
        emit(r, r.drain(), C.ENCODING_PCM_FLOAT == inputAudioFormat.encoding, if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 4 else 2)
    }

    private fun emit(r: SincResampler, frames: Int, isFloat: Boolean, sampleBytes: Int) {
        val n = frames * inputAudioFormat.channelCount
        if (n == 0) return
        writeFloats(replaceOutputBuffer(n * sampleBytes).order(ByteOrder.nativeOrder()), isFloat, r.output, n)
    }
}
