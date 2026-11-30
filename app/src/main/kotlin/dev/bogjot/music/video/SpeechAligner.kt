package dev.bogjot.music.video

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.domain.KaraokeLine
import dev.bogjot.music.domain.Resampler
import dev.bogjot.music.domain.SongAlignment
import dev.bogjot.music.domain.VoiceAlignment
import dev.bogjot.music.library.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.sqrt

/**
 * Разметка текста песни по голосу: нейросеть распознавания речи (wav2vec2, английский) слушает
 * песню, и для каждой строки находится, когда звучит каждая её буква ([VoiceAlignment]).
 *
 * Модель (95 МБ) скачивается один раз с Hugging Face и хранится в памяти телефона.
 * Звук — скачанная песня или временная загрузка; размечаются строки выбранного отрезка.
 */
class SpeechAligner(
    private val context: Context,
    private val client: OkHttpClient,
    private val library: LibraryRepository,
    private val downloads: Downloads,
) {
    /** Нейросеть распознавания речи: где лежит, сколько весит, какой у неё словарь. */
    class SpeechModel(
        val fileName: String,
        val url: String,
        val bytes: Long,
        val vocabulary: VoiceAlignment.Vocabulary,
        /** Ниже этой уверенности строка считается неразобранной (подобрано на песнях с разметкой слов). */
        val minConfidence: Float,
    )

    private val model = MODEL
    private val modelFile get() = File(context.filesDir, "models/${model.fileName}")

    /** Модель уже скачана. */
    fun modelReady(): Boolean = modelFile.length() == model.bytes

    /** Сколько мегабайт скачивать (0 — уже скачана). */
    fun downloadMb(): Int = if (modelReady()) 0 else (model.bytes / 1_000_000).toInt()

    /** Что сейчас делается: [stage] — для человека, [fraction] — 0..1. */
    data class Progress(val stage: String, val fraction: Float)

    /** Итог: строки с разметкой, сколько разметили и сколько не удалось (голос не разобрать). */
    class Outcome(val lines: List<KaraokeLine>, val aligned: Int, val unclear: Int, val total: Int)

    /** Песня для разметки. */
    class Song(val playbackUrl: String, val title: String, val artist: String, val durationMs: Long?)

    /**
     * Разметить строки [lines] песни [song], которые звучат в отрезке [fromMs]..[toMs].
     * Строки без времени и без английских слов не трогаются.
     */
    suspend fun align(
        song: Song,
        lines: List<KaraokeLine>,
        fromMs: Long,
        toMs: Long,
        onProgress: (Progress) -> Unit,
    ): Outcome = withContext(Dispatchers.Default) {
        // Строки отрезка: начинаются до его конца, а следующая строка — после его начала.
        val vocab = model.vocabulary
        val timed = lines.indices.filter { lines[it].timeMs != null && VoiceAlignment.tokens(lines[it].text, vocab).size > 0 }
        fun nextTime(i: Int): Long? = (i + 1 until lines.size).firstNotNullOfOrNull { lines[it].timeMs }
        val chosen = timed.filter { i ->
            val start = lines[i].timeMs!!
            val end = nextTime(i) ?: (start + LAST_LINE_MS)
            start < toMs && end > fromMs
        }
        if (chosen.isEmpty()) return@withContext Outcome(lines, 0, 0, 0)

        // 1. Модель (старую, меньшую, удаляем — она больше не нужна).
        withContext(Dispatchers.IO) { OLD_MODELS.forEach { File(context.filesDir, "models/$it").delete() } }
        if (!modelReady()) downloadModel { onProgress(Progress("Скачиваю модель распознавания речи…", it)) }

        // 2. Звук отрезка, 16 кГц (с запасом: текст бывает сдвинут на несколько секунд).
        onProgress(Progress("Готовлю песню…", 0f))
        val audioFile = withContext(Dispatchers.IO) {
            library.localPathFor(song.playbackUrl)?.let(::File)?.takeIf { it.exists() }
        } ?: run {
            val dir = File(context.cacheDir, "align").apply { mkdirs() }
            downloads.fetchToFile(
                url = song.playbackUrl,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationMs,
                target = File(dir, "audio.tmp"),
            ) { onProgress(Progress("Скачиваю песню…", it)) }
        }
        val firstStart = chosen.minOf { lines[it].timeMs!! }
        val lastEnd = chosen.maxOf { (nextTime(it) ?: (lines[it].timeMs!! + LAST_LINE_MS)) }
        val margin = SongAlignment.MAX_SHIFT_MS + SongAlignment.BAND_MS
        val pcm = decode16k(audioFile, (firstStart - margin).coerceAtLeast(0), lastEnd + margin) {
            onProgress(Progress("Готовлю песню…", it))
        }

        // 3. Нейросеть слушает весь кусок — частями по 20 с (с запасом по краям, чтобы на стыках не ошибаться).
        val logits = listen(pcm) { onProgress(Progress("Слушаю песню…", it)) }
        currentCoroutineContext().ensureActive()

        // 4. Разметка всех строк сразу.
        onProgress(Progress("Размечаю строки…", 1f))
        val found = SongAlignment.align(
            logits.first, logits.second, vocab, pcm.startMs,
            chosen.map { SongAlignment.Line(lines[it].text, lines[it].timeMs!!) },
            endMs = pcm.startMs + logits.second * VoiceAlignment.FRAME_MS,
            minConfidence = model.minConfidence,
        )
        val result = lines.toMutableList()
        var aligned = 0
        chosen.forEachIndexed { n, i ->
            val line = lines[i]
            val r = found[n]
            val keys = r.keys
            if (keys != null) {
                aligned++
                // Время слов из разметки по голосу заменяет прежнее (цвета слов остаются).
                val marks = line.marks.mapValues { (_, m) -> m.copy(startMs = null, endMs = null) }.filterValues { !it.isEmpty }
                result[i] = line.copy(timeMs = r.timeMs, marks = marks, keys = keys)
            } else {
                result[i] = line.copy(timeMs = r.timeMs)
            }
        }
        // Если весь текст был сдвинут — так же сдвигаем строки вне отрезка (иначе порядок нарушится).
        val shifts = chosen.indices.filter { found[it].keys == null }.map { found[it].timeMs - lines[chosen[it]].timeMs!! }
            .ifEmpty { chosen.indices.map { found[it].timeMs - lines[chosen[it]].timeMs!! } }.sorted()
        val typical = shifts[shifts.size / 2]
        if (kotlin.math.abs(typical) > 250) {
            lines.indices.filter { it !in chosen && lines[it].timeMs != null }.forEach { i ->
                result[i] = lines[i].copy(timeMs = (lines[i].timeMs!! + typical).coerceAtLeast(0))
            }
        }
        onProgress(Progress("Готово", 1f))
        Outcome(result, aligned, chosen.size - aligned, chosen.size)
    }

    /** Выходы модели для всего куска [pcm]: значения подряд (кадры × словарь) и число кадров. */
    private suspend fun listen(pcm: Pcm, onFraction: (Float) -> Unit): Pair<FloatArray, Int> {
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(minOf(THREADS, Runtime.getRuntime().availableProcessors()))
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val samples = pcm.samples
        val total = samples.size / SAMPLES_PER_FRAME
        val size = model.vocabulary.size
        val out = FloatArray(total * size)
        env.createSession(modelFile.path, options).use { session ->
            val input = session.inputNames.first()
            var core = 0
            while (core < samples.size) {
                currentCoroutineContext().ensureActive()
                onFraction(core.toFloat() / samples.size)
                val from = maxOf(0, core - CONTEXT_SAMPLES)
                val to = minOf(samples.size, core + CHUNK_SAMPLES + CONTEXT_SAMPLES)
                if (to - from >= SAMPLES_PER_FRAME * 4) {
                    val (logits, frames) = run(env, session, input, normalize(samples.copyOfRange(from, to)))
                    // Берём кадры середины (без запаса по краям), кладём на их место в песне.
                    val f0 = from / SAMPLES_PER_FRAME
                    val a = core / SAMPLES_PER_FRAME - f0
                    val b = minOf((core + CHUNK_SAMPLES) / SAMPLES_PER_FRAME, total) - f0
                    for (f in a until minOf(b, frames)) {
                        logits.copyInto(out, (f0 + f) * size, f * size, (f + 1) * size)
                    }
                }
                core += CHUNK_SAMPLES
            }
        }
        onFraction(1f)
        return out to total
    }

    /** Выходы модели: значения подряд (кадры × словарь) и число кадров. */
    private fun run(env: OrtEnvironment, session: OrtSession, input: String, samples: FloatArray): Pair<FloatArray, Int> {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(samples), longArrayOf(1, samples.size.toLong())).use { tensor ->
            session.run(mapOf(input to tensor)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val frames = (out[0].value as Array<Array<FloatArray>>)[0]
                val size = model.vocabulary.size
                val flat = FloatArray(frames.size * size)
                frames.forEachIndexed { t, row -> row.copyInto(flat, t * size, 0, size) }
                return flat to frames.size
            }
        }
    }

    /** Как ждёт модель: среднее — 0, разброс — 1. */
    private fun normalize(x: FloatArray): FloatArray {
        var mean = 0.0
        for (v in x) mean += v
        mean /= x.size
        var variance = 0.0
        for (v in x) variance += (v - mean) * (v - mean)
        variance /= x.size
        val scale = 1.0 / sqrt(variance + 1e-7)
        return FloatArray(x.size) { ((x[it] - mean) * scale).toFloat() }
    }

    // ---------- Модель ----------

    private suspend fun downloadModel(onFraction: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val target = modelFile
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val have = part.length()
                val request = Request.Builder().url(model.url).apply {
                    if (have > 0) header("Range", "bytes=$have-")
                }.build()
                client.newCall(request).execute().use { response ->
                    if (response.code != 200 && response.code != 206) throw IOException("модель не скачалась (код ${response.code})")
                    // Сервер прислал файл с начала — начинаем заново.
                    val append = response.code == 206
                    val body = response.body ?: throw IOException("пустой ответ")
                    RandomAccessFile(part, "rw").use { file ->
                        if (!append) file.setLength(0)
                        file.seek(file.length())
                        var done = file.length()
                        val buffer = ByteArray(64 * 1024)
                        body.byteStream().use { stream ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = stream.read(buffer)
                                if (read < 0) break
                                file.write(buffer, 0, read)
                                done += read
                                onFraction((done.toFloat() / model.bytes).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (part.length() != model.bytes) throw IOException("модель скачалась не целиком")
                if (!part.renameTo(target)) throw IOException("не удалось сохранить модель")
                return@withContext
            } catch (e: IOException) {
                // Обрыв связи — докачиваем с того же места (несколько раз).
                if (++attempt >= 4) throw IOException("не удалось скачать модель: ${e.message}", e)
                if (part.length() > model.bytes) part.delete()
            }
        }
    }

    // ---------- Звук ----------

    /** Звук в 16 кГц, моно; первый отсчёт — момент [startMs] песни. */
    private class Pcm(val samples: FloatArray, val startMs: Long) {
        fun slice(fromMs: Long, toMs: Long): FloatArray {
            val a = ((fromMs - startMs) * RATE / 1000).toInt().coerceIn(0, samples.size)
            val b = ((toMs - startMs) * RATE / 1000).toInt().coerceIn(a, samples.size)
            return samples.copyOfRange(a, b)
        }
    }

    /** Кусок песни [fromMs]..[toMs] в 16 кГц, моно. */
    private suspend fun decode16k(file: File, fromMs: Long, toMs: Long, onFraction: (Float) -> Unit): Pcm =
        withContext(Dispatchers.Default) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(file.path)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: throw IOException("в файле нет звука")
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec = decoder
                decoder.configure(format, null, null, 0)
                decoder.start()

                var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var encoding = AudioFormat.ENCODING_PCM_16BIT
                var mono = FloatArray(1 shl 20)
                var count = 0
                var firstUs = -1L
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                val spanUs = ((toMs - fromMs) * 1000).coerceAtLeast(1)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!inputDone) {
                        val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inIndex >= 0) {
                            val buffer = decoder.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0 || extractor.sampleTime > toMs * 1000) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                onFraction(((extractor.sampleTime - fromMs * 1000).toFloat() / spanUs).coerceIn(0f, 1f))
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
                            if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = out.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        outIndex >= 0 -> {
                            if (firstUs < 0 && info.size > 0) firstUs = info.presentationTimeUs
                            val buffer = decoder.getOutputBuffer(outIndex)!!
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.order(ByteOrder.LITTLE_ENDIAN)
                            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val floats = buffer.asFloatBuffer()
                                val frames = floats.remaining() / channels
                                if (count + frames > mono.size) mono = mono.copyOf(maxOf(mono.size * 2, count + frames))
                                for (i in 0 until frames) {
                                    var sum = 0f
                                    for (c in 0 until channels) sum += floats.get()
                                    mono[count++] = sum / channels
                                }
                            } else {
                                val shorts = buffer.asShortBuffer()
                                val frames = shorts.remaining() / channels
                                if (count + frames > mono.size) mono = mono.copyOf(maxOf(mono.size * 2, count + frames))
                                for (i in 0 until frames) {
                                    var sum = 0f
                                    for (c in 0 until channels) sum += shorts.get()
                                    mono[count++] = sum / channels / 32768f
                                }
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        }
                    }
                }
                if (count == 0) throw IOException("не удалось прочитать звук")
                onFraction(1f)
                val resampled = Resampler.resample(mono.copyOf(count), sampleRate, RATE)
                Pcm(resampled, (firstUs.coerceAtLeast(0)) / 1000)
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                extractor.release()
            }
        }

    private companion object {
        /**
         * Крупная модель wav2vec2-large-xlsr-53-english (квантованная, закреплённая версия). На 9 песнях
         * JamendoLyrics с точной разметкой слов закраска на месте 79 % времени (маленькая wav2vec2-base — 67 %),
         * и она лучше других слышит голос в роке и метале.
         */
        val MODEL = SpeechModel(
            fileName = "wav2vec2-large-xlsr-53-english-q8.onnx",
            url = "https://huggingface.co/Xenova/wav2vec2-large-xlsr-53-english/resolve/" +
                "1069a135be5e7a72b173421acc29111b0763adf8/onnx/model_quantized.onnx",
            bytes = 317_490_718L,
            vocabulary = VoiceAlignment.Vocabulary.XLSR_ENGLISH,
            minConfidence = 0.08f,
        )

        /** Прежние модели — удаляются, чтобы не занимать место. */
        val OLD_MODELS = listOf("wav2vec2-base-960h-q8.onnx")

        const val RATE = 16_000
        const val SAMPLES_PER_FRAME = 320

        /** Нейросеть слушает кусками по 20 с, с запасом по 3 с с каждой стороны (кратно кадру). */
        const val CHUNK_SAMPLES = 20 * RATE
        const val CONTEXT_SAMPLES = 3 * RATE

        /** Если у строки нет следующей — сколько её слушать. */
        const val LAST_LINE_MS = 8_000L

        const val THREADS = 4
        const val TIMEOUT_US = 10_000L
    }
}
