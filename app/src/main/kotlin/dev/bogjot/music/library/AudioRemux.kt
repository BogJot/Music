package dev.bogjot.music.library

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Перепаковка звука без перекодирования: склеенные кусочки HLS (MPEG-TS или
 * фрагментированный MP4) → обычный файл .m4a, в котором работает перемотка.
 */
object AudioRemux {

    /** true — получилось, [output] готов. При неудаче [output] удаляется. */
    fun toM4a(input: File, output: File): Boolean {
        val ok = remux(input, output)
        if (!ok) output.delete()
        return ok
    }

    private fun remux(input: File, output: File): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(input.absolutePath)
            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return false
            val container = when (mime) {
                MediaFormat.MIMETYPE_AUDIO_AAC -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
                MediaFormat.MIMETYPE_AUDIO_OPUS, MediaFormat.MIMETYPE_AUDIO_VORBIS -> MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG
                else -> return false
            }
            extractor.selectTrack(trackIndex)
            output.delete()
            val m = MediaMuxer(output.absolutePath, container)
            muxer = m
            val outTrack = m.addTrack(format)
            m.start()
            val capacity = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(BUFFER)
            } else {
                BUFFER
            }
            val buffer = ByteBuffer.allocate(capacity)
            val info = MediaCodec.BufferInfo()
            var samples = 0
            var lastTime = -1L
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val time = extractor.sampleTime
                // Muxer не принимает время, идущее назад (бывает на стыках кусочков).
                if (time > lastTime) {
                    info.set(0, size, time, if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    m.writeSampleData(outTrack, buffer, info)
                    lastTime = time
                    samples++
                }
                extractor.advance()
            }
            m.stop()
            return samples > 0 && output.length() > 0
        } catch (e: Exception) {
            return false
        } finally {
            runCatching { muxer?.release() }
            extractor.release()
        }
    }

    private const val BUFFER = 256 * 1024
}
