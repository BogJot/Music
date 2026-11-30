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
import dev.bogjot.music.domain.StreamingVoice
import dev.bogjot.music.domain.VocalSeparator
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
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Разметка текста песни по голосу.
 *
 * 1. Нейросеть Spleeter отделяет голос от музыки (громкая музыка — главная причина ошибок).
 * 2. Нейросеть распознавания речи (wav2vec2, английский) слушает и голос, и исходную песню; её
 *    уверенность по буквам усредняется.
 * 3. Для всех строк сразу находится, когда звучит каждая буква ([SongAlignment]).
 *
 * Модели (95 + 52 МБ) скачиваются один раз с Hugging Face и хранятся в памяти телефона. Звук —
 * скачанная песня или временная загрузка; размечаются строки выбранного отрезка.
 *
 * На 9 песнях с точной разметкой слов (JamendoLyrics) закраска стоит на месте 82 % времени
 * (без отделения голоса — 69 %), и это не меняется, если время строк в тексте сдвинуто на секунды.
 */
class SpeechAligner(
    private val context: Context,
    private val client: OkHttpClient,
    private val library: LibraryRepository,
    private val downloads: Downloads,
) {
    /** Файл нейросети: где лежит в сети, сколько весит. */
    class ModelFile(val fileName: String, val url: String, val bytes: Long)

    private fun file(m: ModelFile) = File(context.filesDir, "models/${m.fileName}")

    private fun ready(m: ModelFile) = file(m).length() == m.bytes

    /** Нужные нейросети скачаны. */
    fun modelReady(): Boolean = MODELS.all(::ready)

    /** Сколько мегабайт скачивать (0 — всё уже скачано). */
    fun downloadMb(): Int = (MODELS.filter { !ready(it) }.sumOf { it.bytes } / 1_000_000).toInt()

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
        val vocab = VOCABULARY
        // Строки отрезка: начинаются до его конца, а следующая строка — после его начала.
        val timed = lines.indices.filter { lines[it].timeMs != null && VoiceAlignment.tokens(lines[it].text, vocab).size > 0 }
        fun nextTime(i: Int): Long? = (i + 1 until lines.size).firstNotNullOfOrNull { lines[it].timeMs }
        val chosen = timed.filter { i ->
            val start = lines[i].timeMs!!
            val end = nextTime(i) ?: (start + LAST_LINE_MS)
            start < toMs && end > fromMs
        }
        if (chosen.isEmpty()) return@withContext Outcome(lines, 0, 0, 0)

        // 1. Нейросети (прежние, большие, удаляем — больше не нужны).
        withContext(Dispatchers.IO) { OLD_MODELS.forEach { File(context.filesDir, "models/$it").delete() } }
        downloadModels { onProgress(Progress("Скачиваю нейросети…", it)) }

        // 2. Песня.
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

        // 3. Звук отрезка (с запасом: текст бывает сдвинут на несколько секунд): голос и исходный.
        val firstStart = chosen.minOf { lines[it].timeMs!! }
        val lastEnd = chosen.maxOf { (nextTime(it) ?: (lines[it].timeMs!! + LAST_LINE_MS)) }
        val margin = SongAlignment.MAX_SHIFT_MS + SongAlignment.BAND_MS
        val env = OrtEnvironment.getEnvironment()
        val threads = minOf(THREADS, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)
        val prepared = SessionOptions(threads).let { options ->
            val vocals = env.createSession(file(SPLEETER_VOCALS).path, options)
            val accompaniment = env.createSession(file(SPLEETER_ACCOMPANIMENT).path, options)
            try {
                val separator = VocalSeparator(network(env, vocals), network(env, accompaniment))
                prepare(audioFile, (firstStart - margin).coerceAtLeast(0), lastEnd + margin, separator) {
                    onProgress(Progress("Отделяю голос от музыки…", it))
                }
            } finally {
                runCatching { vocals.close() }
                runCatching { accompaniment.close() }
            }
        }

        // 4. Нейросеть слушает голос и исходную песню, уверенность усредняется.
        val listened = env.createSession(file(SPEECH_MODEL).path, SessionOptions(threads)).use { session ->
            val voice = listen(env, session, prepared.voice) { onProgress(Progress("Слушаю голос…", it)) }
            val mix = listen(env, session, prepared.mix) { onProgress(Progress("Слушаю песню…", it)) }
            currentCoroutineContext().ensureActive()
            average(voice.first, mix.first, minOf(voice.second, mix.second)) to minOf(voice.second, mix.second)
        }

        // 5. Разметка всех строк сразу.
        onProgress(Progress("Размечаю строки…", 1f))
        val found = SongAlignment.align(
            listened.first, listened.second, vocab, prepared.startMs,
            chosen.map { SongAlignment.Line(lines[it].text, lines[it].timeMs!!) },
            endMs = prepared.startMs + listened.second * VoiceAlignment.FRAME_MS,
            minConfidence = MIN_CONFIDENCE,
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

    // ---------- Нейросети ----------

    private fun SessionOptions(threads: Int) = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
    }

    /** Spleeter: громкость по частотам (2 × куски × 512 × 1024) → оценка голоса или музыки. */
    private fun network(env: OrtEnvironment, session: OrtSession): VocalSeparator.Network {
        val input = session.inputNames.first()
        return VocalSeparator.Network { data, splits ->
            OnnxTensor.createTensor(
                env, FloatBuffer.wrap(data),
                longArrayOf(2, splits.toLong(), VocalSeparator.FRAMES.toLong(), VocalSeparator.BINS.toLong()),
            ).use { tensor ->
                session.run(mapOf(input to tensor)).use { out ->
                    val buffer = (out[0] as OnnxTensor).floatBuffer
                    FloatArray(buffer.remaining()).also { buffer.get(it) }
                }
            }
        }
    }

    /** Выходы модели речи для звука [pcm] (16 кГц): кадры × словарь подряд и число кадров. */
    private suspend fun listen(
        env: OrtEnvironment,
        session: OrtSession,
        samples: FloatArray,
        onFraction: (Float) -> Unit,
    ): Pair<FloatArray, Int> {
        val total = samples.size / SAMPLES_PER_FRAME
        val size = VOCABULARY.size
        val out = FloatArray(total * size)
        val input = session.inputNames.first()
        var core = 0
        while (core < samples.size) {
            currentCoroutineContext().ensureActive()
            onFraction(core.toFloat() / samples.size)
            val from = maxOf(0, core - CONTEXT_SAMPLES)
            val to = minOf(samples.size, core + CHUNK_SAMPLES + CONTEXT_SAMPLES)
            if (to - from >= SAMPLES_PER_FRAME * 4) {
                val part = normalize(samples.copyOfRange(from, to))
                OnnxTensor.createTensor(env, FloatBuffer.wrap(part), longArrayOf(1, part.size.toLong())).use { tensor ->
                    session.run(mapOf(input to tensor)).use { result ->
                        @Suppress("UNCHECKED_CAST")
                        val frames = (result[0].value as Array<Array<FloatArray>>)[0]
                        // Кадры середины (без запаса по краям) — на их место в песне.
                        val f0 = from / SAMPLES_PER_FRAME
                        val a = core / SAMPLES_PER_FRAME - f0
                        val b = minOf((core + CHUNK_SAMPLES) / SAMPLES_PER_FRAME, total) - f0
                        for (f in a until minOf(b, frames.size)) frames[f].copyInto(out, (f0 + f) * size, 0, size)
                    }
                }
            }
            core += CHUNK_SAMPLES
        }
        onFraction(1f)
        return out to total
    }

    /** Усреднение вероятностей двух прослушиваний (в виде логарифмов). */
    private fun average(a: FloatArray, b: FloatArray, frames: Int): FloatArray {
        val size = VOCABULARY.size
        val pa = VoiceAlignment.logSoftmax(a, frames, size)
        val pb = VoiceAlignment.logSoftmax(b, frames, size)
        return FloatArray(frames * size) { ln((exp(pa[it].toDouble()) + exp(pb[it].toDouble())) / 2 + 1e-12).toFloat() }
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

    // ---------- Скачивание ----------

    private suspend fun downloadModels(onFraction: (Float) -> Unit) {
        val missing = MODELS.filter { !ready(it) }
        if (missing.isEmpty()) return
        val total = missing.sumOf { it.bytes }.toFloat()
        var done = 0L
        for (m in missing) {
            val before = done
            download(m) { done = before + (it * m.bytes).toLong(); onFraction(done / total) }
            done = before + m.bytes
        }
    }

    private suspend fun download(m: ModelFile, onFraction: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val target = file(m)
        target.parentFile?.mkdirs()
        val part = File(target.path + ".part")
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                val have = part.length()
                val request = Request.Builder().url(m.url).apply {
                    if (have > 0) header("Range", "bytes=$have-")
                }.build()
                client.newCall(request).execute().use { response ->
                    if (response.code != 200 && response.code != 206) throw IOException("нейросеть не скачалась (код ${response.code})")
                    // Сервер прислал файл с начала — начинаем заново.
                    val append = response.code == 206
                    val body = response.body ?: throw IOException("пустой ответ")
                    RandomAccessFile(part, "rw").use { out ->
                        if (!append) out.setLength(0)
                        out.seek(out.length())
                        var done = out.length()
                        val buffer = ByteArray(64 * 1024)
                        body.byteStream().use { stream ->
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = stream.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                done += read
                                onFraction((done.toFloat() / m.bytes).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (part.length() != m.bytes) throw IOException("нейросеть скачалась не целиком")
                if (!part.renameTo(target)) throw IOException("не удалось сохранить нейросеть")
                return@withContext
            } catch (e: IOException) {
                // Обрыв связи — докачиваем с того же места (несколько раз).
                if (++attempt >= 4) throw IOException("не удалось скачать нейросеть: ${e.message}", e)
                if (part.length() > m.bytes) part.delete()
            }
        }
    }

    // ---------- Звук ----------

    /** Звук для нейросетей: голос и исходный, 16 кГц, моно; первый отсчёт — момент [startMs] песни. */
    private class Prepared(val voice: FloatArray, val mix: FloatArray, val startMs: Long)

    /**
     * Читает кусок песни [fromMs]..[toMs] и для него делает «голос» (Spleeter) и «исходный» звук,
     * оба — 16 кГц, моно. Звук обрабатывается блоками по [BLOCK_MS] (с запасом на стыках), чтобы не
     * держать в памяти всё сразу.
     */
    private suspend fun prepare(
        file: File,
        fromMs: Long,
        toMs: Long,
        separator: VocalSeparator,
        onFraction: (Float) -> Unit,
    ): Prepared = withContext(Dispatchers.Default) {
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

            var stream: StreamingVoice? = null
            var streamRate = 0
            var firstUs = -1L
            var left = FloatArray(0)
            var right = FloatArray(0)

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
                        if (stream == null || streamRate != sampleRate) {
                            // Частота файла становится известна, когда декодер её сообщил.
                            stream = StreamingVoice(separator, sampleRate, BLOCK_MS, OVERLAP_MS)
                            streamRate = sampleRate
                        }
                        val float = encoding == AudioFormat.ENCODING_PCM_FLOAT
                        val floats = if (float) buffer.asFloatBuffer() else null
                        val shorts = if (!float) buffer.asShortBuffer() else null
                        val frames = (if (float) floats!!.remaining() else shorts!!.remaining()) / channels
                        if (left.size < frames) {
                            left = FloatArray(frames)
                            right = FloatArray(frames)
                        }
                        for (i in 0 until frames) {
                            var l = 0f
                            var r = 0f
                            // Больше двух каналов: левый и правый — первые два.
                            for (c in 0 until channels) {
                                val v = if (float) floats!!.get() else shorts!!.get() / 32768f
                                if (c == 0) l = v
                                if (c == 1) r = v
                            }
                            left[i] = l
                            right[i] = if (channels == 1) l else r
                        }
                        stream!!.add(left, right, frames)
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            val result = stream?.finish() ?: throw IOException("не удалось прочитать звук")
            if (result.voice.isEmpty()) throw IOException("не удалось прочитать звук")
            onFraction(1f)
            Prepared(result.voice, result.mix, firstUs.coerceAtLeast(0) / 1000)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private companion object {
        const val REVISION_BASE = "a19f851b3d42865797e410752b4c570c871e4825"
        const val REVISION_SPLEETER = "f315b4e699f7eab644977c7e69988733d877f6ee"

        /** wav2vec2-base-960h (Xenova, квантованная): слышит английскую речь, 32 знака. */
        val SPEECH_MODEL = ModelFile(
            fileName = "wav2vec2-base-960h-q8.onnx",
            url = "https://huggingface.co/Xenova/wav2vec2-base-960h/resolve/$REVISION_BASE/onnx/model_quantized.onnx",
            bytes = 95_286_046L,
        )

        /** Spleeter «2 части» (Deezer, MIT; ONNX от sherpa-onnx): голос и всё остальное. */
        val SPLEETER_VOCALS = ModelFile(
            fileName = "spleeter-vocals-int8.onnx",
            url = "https://huggingface.co/csukuangfj/sherpa-onnx-spleeter-2stems-int8/resolve/$REVISION_SPLEETER/vocals.int8.onnx",
            bytes = 26_238_864L,
        )
        val SPLEETER_ACCOMPANIMENT = ModelFile(
            fileName = "spleeter-accompaniment-int8.onnx",
            url = "https://huggingface.co/csukuangfj/sherpa-onnx-spleeter-2stems-int8/resolve/$REVISION_SPLEETER/accompaniment.int8.onnx",
            bytes = 26_238_869L,
        )
        val MODELS = listOf(SPEECH_MODEL, SPLEETER_VOCALS, SPLEETER_ACCOMPANIMENT)

        /** Прежние модели — удаляются, чтобы не занимать место. */
        val OLD_MODELS = listOf("wav2vec2-large-xlsr-53-english-q8.onnx", "wav2vec2-large-960h-lv60-self-q8.onnx")

        val VOCABULARY = VoiceAlignment.Vocabulary.LIBRISPEECH

        /** Ниже этой уверенности строка считается неразобранной (подобрано на песнях с разметкой слов). */
        const val MIN_CONFIDENCE = 0.05f

        const val RATE = 16_000
        const val SAMPLES_PER_FRAME = 320

        /** Нейросеть слушает кусками по 20 с, с запасом по 3 с с каждой стороны (кратно кадру). */
        const val CHUNK_SAMPLES = 20 * RATE
        const val CONTEXT_SAMPLES = 3 * RATE

        /** Звук обрабатывается блоками по 40 с с запасом в 1 с на стыках. */
        const val BLOCK_MS = 40_000L
        const val OVERLAP_MS = 1_000L

        /** Если у строки нет следующей — сколько её слушать. */
        const val LAST_LINE_MS = 8_000L

        const val THREADS = 4
        const val TIMEOUT_US = 10_000L
    }
}
