package dev.bogjot.music.desktop

import java.io.InputStream
import java.util.Locale
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** Что играть: адрес (http…) или путь к файлу, и заголовки для сервера. */
data class AudioInput(val location: String, val headers: Map<String, String> = emptyMap())

/**
 * Проигрыватель ПК-версии. ffmpeg разбирает любой звук (m4a, webm/opus, mp3, HLS)
 * в простой поток 44,1 кГц стерео, а Java Sound отдаёт его в колонки.
 * Перемотка — новый запуск ffmpeg с нужного места; пауза — остановка вывода.
 */
class AudioEngine(private val ffmpeg: String?) {

    interface Listener {
        /** Песня доиграла ([error] == null) или звук оборвался с ошибкой. */
        fun onFinished(error: String?)
    }

    /** Громкость 0..1 (на слух — квадрат: середина ползунка заметно тише). */
    @Volatile var volume: Float = 0.8f

    @Volatile var paused: Boolean = false
        private set

    private val format = AudioFormat(RATE.toFloat(), 16, 2, true, false)
    private var line: SourceDataLine? = null
    private var session: Session? = null
    private val lock = Any()

    /** Играть [input] с [startMs]. Если стоит пауза — подготовить и ждать [resume]. */
    fun play(input: AudioInput, startMs: Long, listener: Listener, startPaused: Boolean = false) {
        synchronized(lock) {
            stopSession()
            val ff = ffmpeg ?: return listener.onFinished("Не найден ffmpeg — переустановите программу")
            val out = openLine() ?: return listener.onFinished("Не найдено устройство вывода звука")
            paused = startPaused
            val s = Session(ff, input, startMs, out, listener)
            session = s
            if (!paused) out.start()
            s.start()
        }
    }

    fun pause() {
        paused = true
        line?.stop()
    }

    fun resume() {
        paused = false
        line?.start()
    }

    fun stop() = synchronized(lock) { stopSession() }

    /** Сколько уже сыграно в текущей песне. */
    fun positionMs(): Long = session?.positionMs() ?: 0L

    fun close() {
        stop()
        line?.close()
        line = null
    }

    private fun stopSession() {
        val s = session ?: return
        session = null
        s.cancel()
        line?.flush()
        s.join(JOIN_MS)
        line?.flush()
    }

    private fun openLine(): SourceDataLine? {
        line?.let { return it }
        return runCatching {
            AudioSystem.getSourceDataLine(format).apply { open(format, BUFFER_BYTES) }
        }.getOrNull()?.also { line = it }
    }

    private inner class Session(
        private val ffmpeg: String,
        private val input: AudioInput,
        private val startMs: Long,
        private val out: SourceDataLine,
        private val listener: Listener,
    ) : Thread("audio") {
        @Volatile private var cancelled = false
        @Volatile private var process: Process? = null
        private val startFrame = out.longFramePosition
        private val errors = ArrayDeque<String>()

        init {
            isDaemon = true
        }

        fun positionMs(): Long = startMs + (out.longFramePosition - startFrame) * 1000 / RATE

        fun cancel() {
            cancelled = true
            process?.destroyForcibly()
        }

        override fun run() {
            val result = runCatching { decode() }
            if (cancelled) return
            listener.onFinished(result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: result.getOrNull())
        }

        /** Возвращает null, если песня доиграла, или текст ошибки. */
        private fun decode(): String? {
            val p = ProcessBuilder(command()).start()
            process = p
            if (cancelled) {
                p.destroyForcibly()
                return null
            }
            Thread({ collectErrors(p.errorStream) }, "ffmpeg-log").apply { isDaemon = true }.start()
            val buffer = ByteArray(BLOCK)
            var total = 0L
            p.inputStream.use { stream ->
                while (!cancelled) {
                    val n = readBlock(stream, buffer)
                    if (n <= 0) break
                    applyVolume(buffer, n)
                    out.write(buffer, 0, n)
                    total += n
                }
            }
            if (cancelled) return null
            val code = p.waitFor()
            if (total == 0L) return explain(code)
            out.drain()
            return if (code == 0) null else explain(code)
        }

        private fun command(): List<String> = buildList {
            add(ffmpeg)
            addAll(listOf("-nostdin", "-hide_banner", "-loglevel", "error"))
            val remote = input.location.startsWith("http")
            if (remote) {
                // Если связь оборвалась — ffmpeg переподключается сам.
                addAll(listOf("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"))
                input.headers["User-Agent"]?.let { addAll(listOf("-user_agent", it)) }
                val other = input.headers.filterKeys { it != "User-Agent" }
                if (other.isNotEmpty()) {
                    addAll(listOf("-headers", other.entries.joinToString("") { (k, v) -> "$k: $v\r\n" }))
                }
            }
            if (startMs > 0) addAll(listOf("-ss", String.format(Locale.ROOT, "%.3f", startMs / 1000.0)))
            addAll(listOf("-i", input.location))
            addAll(listOf("-vn", "-f", "s16le", "-acodec", "pcm_s16le", "-ac", "2", "-ar", RATE.toString(), "pipe:1"))
        }

        private fun collectErrors(stream: InputStream) {
            runCatching {
                stream.bufferedReader().forEachLine { line ->
                    synchronized(errors) {
                        errors.addLast(line)
                        if (errors.size > 8) errors.removeFirst()
                    }
                }
            }
        }

        private fun explain(code: Int): String {
            val log = synchronized(errors) { errors.joinToString(" ") }
            return when {
                log.contains("403") -> "Ссылка на звук устарела (403)"
                log.contains("404") -> "Звук не найден (404)"
                log.isNotBlank() -> "Не удалось воспроизвести: ${log.take(200)}"
                else -> "Не удалось воспроизвести (код $code)"
            }
        }

        private fun applyVolume(buffer: ByteArray, n: Int) {
            val v = volume.coerceIn(0f, 1f)
            val gain = v * v
            if (gain >= 0.999f) return
            var i = 0
            while (i + 1 < n) {
                val sample = (buffer[i].toInt() and 0xFF) or (buffer[i + 1].toInt() shl 8)
                val scaled = (sample.toShort() * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buffer[i] = scaled.toByte()
                buffer[i + 1] = (scaled shr 8).toByte()
                i += 2
            }
        }
    }

    companion object {
        const val RATE = 44_100
        /** Четверть секунды звука в колонках: пауза и перемотка срабатывают быстро. */
        private const val BUFFER_BYTES = RATE * 4 / 4
        private const val BLOCK = 4096
        private const val JOIN_MS = 400L

        /** Читает до [buffer].size байт; возвращает число целых кадров (кратно 4) или 0 в конце. */
        internal fun readBlock(stream: InputStream, buffer: ByteArray): Int {
            var filled = 0
            while (filled < buffer.size) {
                val n = stream.read(buffer, filled, buffer.size - filled)
                if (n < 0) break
                filled += n
            }
            return filled - filled % 4
        }
    }
}
