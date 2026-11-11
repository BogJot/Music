package dev.bogjot.music.video

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.bogjot.music.domain.SpectrumAnalyzer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteOrder

/** Полоски и сила баса для каждого кадра видео, и точная длительность звука. */
/**
 * Разбор песни: полоски и бас по кадрам, а также «сырая» громкость частотных полос ([bands], дБ)
 * и их частоты ([bandHz]) — по ним обложка «танцует» под выбранные инструменты.
 */
class AudioAnalysis(
    val frames: List<FloatArray>,
    val bass: FloatArray,
    val durationMs: Long,
    val bands: List<FloatArray> = emptyList(),
    val bandHz: FloatArray = FloatArray(0),
)

/**
 * Декодирует звук файла (m4a / webm — что угодно, что умеет телефон) и считает высоту
 * полосок для каждого кадра видео ([SpectrumAnalyzer]).
 */
object AudioAnalyzer {

    suspend fun analyze(file: File, fps: Int, bars: Int, onProgress: (Float) -> Unit): AudioAnalysis {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("в файле нет звука")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val totalUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L

            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var analyzer: SpectrumAnalyzer? = null
            var mono = FloatArray(0)
            var samples = 0L

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            while (true) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            if (totalUs > 0) onProgress((extractor.sampleTime.toFloat() / totalUs).coerceIn(0f, 1f))
                            extractor.advance()
                        }
                    }
                }
                val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = decoder.outputFormat
                        sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            encoding = out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }
                    outIndex >= 0 -> {
                        val buffer = decoder.getOutputBuffer(outIndex)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.LITTLE_ENDIAN)
                        val a = analyzer ?: SpectrumAnalyzer(sampleRate, fps, bars, mirrored = true).also { analyzer = it }
                        val count: Int
                        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                            val floats = buffer.asFloatBuffer()
                            count = floats.remaining() / channels
                            if (mono.size < count) mono = FloatArray(count)
                            for (i in 0 until count) {
                                var sum = 0f
                                for (c in 0 until channels) sum += floats.get()
                                mono[i] = sum / channels
                            }
                        } else {
                            val shorts = buffer.asShortBuffer()
                            count = shorts.remaining() / channels
                            if (mono.size < count) mono = FloatArray(count)
                            for (i in 0 until count) {
                                var sum = 0f
                                for (c in 0 until channels) sum += shorts.get()
                                mono[i] = sum / channels / 32768f
                            }
                        }
                        a.push(mono, count)
                        samples += count
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            val a = analyzer ?: throw IOException("не удалось прочитать звук")
            onProgress(1f)
            val spectrum = a.finish()
            return AudioAnalysis(spectrum.bars, spectrum.bass, samples * 1000 / sampleRate, spectrum.bands, spectrum.bandHz)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private const val TIMEOUT_US = 10_000L
}
