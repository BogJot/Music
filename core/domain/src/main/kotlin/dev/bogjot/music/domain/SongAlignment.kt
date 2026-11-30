package dev.bogjot.music.domain

import kotlin.math.abs
import kotlin.math.exp

/**
 * Разметка куска песни по голосу — всех строк сразу.
 *
 * 1. Общий сдвиг: текст песни бывает от другой версии (вступление длиннее или короче). По тому,
 *    где в звуке есть голос (нейросеть уверена, что звучит не «пусто»), ищется сдвиг до ±10 с, при
 *    котором строки лучше всего попадают на голос. Сдвиг берётся, только если с ним разбирается
 *    больше строк.
 * 2. Выравнивание всех букв всех строк по порядку ([VoiceAlignment.align]); каждой строке разрешено
 *    звучать от своего времени −[BAND_MS] до времени следующей строки +[BAND_MS] — небольшие ошибки
 *    времени в тексте не мешают, а повторы припева не путаются.
 * 3. У каждой строки — уверенность (средняя вероятность её букв). Ниже [minConfidence] голос,
 *    скорее всего, не разобран (громкая музыка, хор) — строка не трогается.
 * 4. Время строк исправляется: разобранная строка начинается чуть раньше своего первого слова,
 *    остальные сдвигаются так же, как в среднем сдвинуты разобранные.
 *
 * Подобрано на 9 песнях JamendoLyrics с точной разметкой слов (поп, рок, хип-хоп, регги, метал).
 */
object SongAlignment {

    /** Строка: текст и время начала из текста песни (мс от начала песни). */
    class Line(val text: String, val timeMs: Long)

    /**
     * Итог строки: [keys] — отметки букв (null — голос не разобран), [confidence] — уверенность,
     * [timeMs] — исправленное время начала строки.
     */
    class Result(val keys: List<TimeKey>?, val confidence: Float, val timeMs: Long)

    /** Строке можно звучать раньше своего времени / позже времени следующей строки на столько. */
    const val BAND_MS = 3_000L

    /** Где искать общий сдвиг текста. */
    const val MAX_SHIFT_MS = 10_000L

    /** Строка, разобранная дальше этого от общего сдвига строк, считается разобранной неверно. */
    const val OUTLIER_MS = 1_500L

    /** Разобранная строка становится текущей чуть раньше первого слова. */
    const val LEAD_MS = 150L

    /**
     * [logits] — выходы модели (кадры × [VoiceAlignment.Vocabulary.size]), первый кадр — момент
     * [startMs] песни. [endMs] — до какого момента может звучать последняя строка.
     */
    fun align(
        logits: FloatArray,
        frames: Int,
        vocab: VoiceAlignment.Vocabulary,
        startMs: Long,
        lines: List<Line>,
        endMs: Long? = null,
        minConfidence: Float = 0.05f,
        outlierMs: Long = OUTLIER_MS,
    ): List<Result> {
        val untouched = lines.map { Result(null, 0f, it.timeMs) }
        if (lines.isEmpty() || frames <= 0) return untouched
        val logProbs = VoiceAlignment.logSoftmax(logits, frames, vocab.size)
        val tokens = tokens(lines, vocab)
        if (tokens.isEmpty()) return untouched

        val shift = findShift(logProbs, frames, vocab, startMs, lines)
        var best = run(logProbs, frames, vocab, startMs, lines, tokens, 0L, endMs, minConfidence, outlierMs)
        if (abs(shift) >= MIN_SHIFT_MS) {
            val moved = run(logProbs, frames, vocab, startMs, lines, tokens, shift, endMs, minConfidence, outlierMs)
            if (moved != null && (best == null || moved.aligned > best.aligned ||
                    (moved.aligned == best.aligned && moved.drift + 200 < best.drift))
            ) {
                best = moved
            }
        }
        val run = best ?: return untouched
        // Общая поправка для неразобранных строк: как в среднем сдвинуты разобранные.
        val fine = if (abs(run.medianLag) > 250) run.medianLag else 0L
        val results = ArrayList<Result>(lines.size)
        var previous = Long.MIN_VALUE
        lines.forEachIndexed { i, line ->
            val keys = run.keys[i]
            val ok = keys != null && run.confidence[i] >= minConfidence
            var time = if (ok) run.firstWord[i] - LEAD_MS else line.timeMs + run.shift + fine
            time = maxOf(time, previous)
            previous = time
            results += Result(if (ok) keys else null, run.confidence[i], time)
        }
        return results
    }

    /** Сдвиг меньше этого не ищем отдельно (с ним справляется [BAND_MS]). */
    private const val MIN_SHIFT_MS = 1_000L

    private class Token(val id: Int, val line: Int, val pos: Int, val word: Int)

    private fun tokens(lines: List<Line>, vocab: VoiceAlignment.Vocabulary): List<Token> {
        val out = ArrayList<Token>()
        lines.forEachIndexed { li, line ->
            val t = VoiceAlignment.tokens(line.text, vocab)
            if (t.size == 0) return@forEachIndexed
            if (out.isNotEmpty()) out += Token(vocab.wordSeparator, -1, -1, -1)
            for (j in 0 until t.size) out += Token(t.ids[j], if (t.positions[j] < 0) -1 else li, t.positions[j], t.words[j])
        }
        return out
    }

    private class Run(
        val shift: Long,
        val keys: List<List<TimeKey>?>,
        val confidence: FloatArray,
        val firstWord: LongArray,
        /** Сколько строк разобрано. */
        val aligned: Int,
        /** Насколько в среднем (медиана) первое слово разобранных строк позже их времени (со сдвигом). */
        val medianLag: Long,
        /** Медиана |medianLag| по строкам — насколько время строк расходится с голосом. */
        val drift: Long,
    )

    private fun run(
        logProbs: FloatArray,
        frames: Int,
        vocab: VoiceAlignment.Vocabulary,
        startMs: Long,
        lines: List<Line>,
        tokens: List<Token>,
        shift: Long,
        endMs: Long?,
        minConfidence: Float,
        outlierMs: Long,
    ): Run? {
        fun frame(ms: Long): Int = ((ms - startMs) / VoiceAlignment.FRAME_MS).toInt().coerceIn(0, frames - 1)
        val lo = IntArray(tokens.size)
        val hi = IntArray(tokens.size)
        var lastLine = 0
        for (j in tokens.indices) {
            val li = if (tokens[j].line >= 0) tokens[j].line else lastLine
            lastLine = li
            val from = lines[li].timeMs + shift - BAND_MS
            val nextTime = lines.getOrNull(li + 1)?.timeMs?.plus(shift)
            val to = (nextTime ?: endMs ?: (lines[li].timeMs + shift + LAST_LINE_MS)) + BAND_MS
            lo[j] = frame(from)
            hi[j] = frame(to)
        }
        for (j in 1 until tokens.size) if (lo[j] < lo[j - 1]) lo[j] = lo[j - 1]
        for (j in tokens.size - 2 downTo 0) if (hi[j] > hi[j + 1]) hi[j] = hi[j + 1]
        val spans = VoiceAlignment.align(
            logProbs, frames, IntArray(tokens.size) { tokens[it].id }, vocab.size, vocab.blank, lo, hi,
        ) ?: return null
        fun ms(f: Int): Long = startMs + f * VoiceAlignment.FRAME_MS

        val keys = ArrayList<List<TimeKey>?>(lines.size)
        val confidence = FloatArray(lines.size)
        val firstWord = LongArray(lines.size) { Long.MIN_VALUE }
        for (li in lines.indices) {
            val own = tokens.indices.filter { tokens[it].line == li }
            if (own.isEmpty()) {
                keys += null
                continue
            }
            val lineKeys = ArrayList<TimeKey>()
            var peaks = 0f
            for (j in own) {
                val tk = tokens[j]
                lineKeys += TimeKey(tk.pos, ms(spans[j].first))
                peaks += spans[j].peak
                // Конец слова: после его последней буквы закраска ждёт следующее слово строки.
                val next = tokens.getOrNull(j + 1)
                val nextWord = tokens.getOrNull(j + 2)
                if (next != null && next.line < 0 && nextWord != null && nextWord.line == li) {
                    lineKeys += TimeKey(tk.pos + 1, minOf(ms(spans[j].last + 1), ms(spans[j + 2].first)))
                }
            }
            keys += lineKeys
            confidence[li] = peaks / own.size
            firstWord[li] = ms(spans[own.first()].first)
        }
        val passing = lines.indices.filter { keys[it] != null && confidence[it] >= minConfidence }
        fun lagOf(i: Int) = firstWord[i] - (lines[i].timeMs + shift)
        val all = passing.map(::lagOf).sorted()
        val center = if (all.isEmpty()) 0L else all[all.size / 2]
        // Строка, разобранная далеко от своего времени, когда остальные — рядом со своим, скорее всего
        // разобрана неверно (нейросеть «услышала» её в чужом месте) — её не берём.
        for (i in passing) {
            if (abs(lagOf(i) - center) > outlierMs) keys[i] = null
        }
        val lags = passing.filter { keys[it] != null }.map(::lagOf).sorted()
        val median = if (lags.isEmpty()) 0L else lags[lags.size / 2]
        val drift = if (lags.isEmpty()) Long.MAX_VALUE else lags.map { abs(it) }.sorted()[lags.size / 2]
        return Run(shift, keys, confidence, firstWord, lags.size, median, drift)
    }

    /** Если у последней строки нет следующей — сколько её слушать. */
    private const val LAST_LINE_MS = 15_000L

    /**
     * Общий сдвиг строк (мс): где «есть голос» (1 − P(пусто), сглажено ~0,3 с) лучше всего совпадает
     * с тем, когда поют строки (от времени строки — столько, сколько нужно спеть её слоги).
     */
    private fun findShift(
        logProbs: FloatArray,
        frames: Int,
        vocab: VoiceAlignment.Vocabulary,
        startMs: Long,
        lines: List<Line>,
    ): Long {
        val window = 15
        val prefix = DoubleArray(frames + 1)
        var acc = 0.0
        val raw = DoubleArray(frames) { 1.0 - exp(logProbs[it * vocab.size + vocab.blank].toDouble()) }
        for (t in 0 until frames) {
            acc += raw[t]
            if (t >= window) acc -= raw[t - window]
            prefix[t + 1] = prefix[t] + acc / minOf(t + 1, window)
        }
        val average = prefix[frames] / frames
        val sung = LongArray(lines.size) { i ->
            val text = lines[i].text
            val need = 500 + Karaoke.words(text).sumOf { Karaoke.syllables(text.substring(it)) } * 320L
            val gap = lines.getOrNull(i + 1)?.let { it.timeMs - lines[i].timeMs } ?: need
            minOf(need, gap).coerceAtLeast(0)
        }
        var best = 0L
        var bestScore = Double.NEGATIVE_INFINITY
        var lag = -MAX_SHIFT_MS
        while (lag <= MAX_SHIFT_MS) {
            var inside = 0.0
            var count = 0
            for (i in lines.indices) {
                val a = ((lines[i].timeMs + lag - startMs) / VoiceAlignment.FRAME_MS).toInt().coerceIn(0, frames)
                val b = ((lines[i].timeMs + lag + sung[i] - startMs) / VoiceAlignment.FRAME_MS).toInt().coerceIn(0, frames)
                if (b > a) {
                    inside += prefix[b] - prefix[a]
                    count += b - a
                }
            }
            if (count > 0) {
                val score = inside / count - average
                // При равенстве — меньший сдвиг.
                if (score > bestScore + 1e-9 || (abs(score - bestScore) <= 1e-9 && abs(lag) < abs(best))) {
                    bestScore = score
                    best = lag
                }
            }
            lag += SHIFT_STEP_MS
        }
        return best
    }

    private const val SHIFT_STEP_MS = 100L
}
