package dev.bogjot.music.domain

import kotlin.math.exp
import kotlin.math.ln

/**
 * Разметка строки по голосу: нейросеть распознавания речи (wav2vec2, английские буквы) даёт для
 * каждого кадра звука (20 мс) вероятность каждой буквы, а здесь находится, где в звуке звучит
 * каждая буква строки — по порядку, самым вероятным путём (выравнивание CTC, алгоритм Витерби).
 *
 * Результат — отметки [TimeKey] для каждой буквы и для конца каждого слова: закраска идёт ровно
 * так, как поют, — быстро по коротким звукам и медленно по протяжным.
 */
object VoiceAlignment {

    /** «Пустой» знак CTC (между буквами и паузы). */
    const val BLANK = 0

    /** Разделитель слов. */
    const val WORD = 4

    /** Сколько знаков у модели (словарь wav2vec2-base-960h). */
    const val VOCAB_SIZE = 32

    /** Длина кадра модели, мс. */
    const val FRAME_MS = 20.0

    /** Словарь модели: буква → номер. */
    private val VOCAB: Map<Char, Int> = mapOf(
        'E' to 5, 'T' to 6, 'A' to 7, 'O' to 8, 'N' to 9, 'I' to 10, 'H' to 11, 'S' to 12, 'R' to 13,
        'D' to 14, 'L' to 15, 'U' to 16, 'M' to 17, 'W' to 18, 'C' to 19, 'F' to 20, 'G' to 21, 'Y' to 22,
        'P' to 23, 'B' to 24, 'V' to 25, 'K' to 26, '\'' to 27, 'X' to 28, 'J' to 29, 'Q' to 30, 'Z' to 31,
    )

    /**
     * Знаки строки для модели: буквы слов (A–Z и апостроф), между словами — разделитель.
     * [positions] — номер символа в тексте строки (−1 у разделителя), [words] — номер слова.
     */
    class Tokens(val ids: IntArray, val positions: IntArray, val words: IntArray) {
        val size: Int get() = ids.size
    }

    /** Знаки строки. Слова без английских букв (цифры, другие алфавиты) пропускаются. */
    fun tokens(text: String): Tokens {
        val ids = ArrayList<Int>()
        val positions = ArrayList<Int>()
        val words = ArrayList<Int>()
        Karaoke.words(text).forEachIndexed { w, range ->
            val letters = range.filter { VOCAB.containsKey(normalize(text[it])) }
            if (letters.isEmpty()) return@forEachIndexed
            if (ids.isNotEmpty()) {
                ids += WORD
                positions += -1
                words += -1
            }
            for (i in letters) {
                ids += VOCAB.getValue(normalize(text[i]))
                positions += i
                words += w
            }
        }
        return Tokens(ids.toIntArray(), positions.toIntArray(), words.toIntArray())
    }

    /** Буква для модели: заглавная латинская; «’» — апостроф; буквы с ударениями — без них. */
    private fun normalize(c: Char): Char {
        val u = c.uppercaseChar()
        return when (u) {
            '’', '‘', '`', 'ʼ' -> '\''
            'À', 'Á', 'Â', 'Ã', 'Ä', 'Å' -> 'A'
            'È', 'É', 'Ê', 'Ë' -> 'E'
            'Ì', 'Í', 'Î', 'Ï' -> 'I'
            'Ò', 'Ó', 'Ô', 'Õ', 'Ö' -> 'O'
            'Ù', 'Ú', 'Û', 'Ü' -> 'U'
            'Ç' -> 'C'
            'Ñ' -> 'N'
            else -> u
        }
    }

    /** Где звучит знак: кадры [first]..[last] и наибольшая вероятность в них ([peak], 0..1). */
    class Span(val first: Int, val last: Int, val peak: Float)

    /**
     * Логарифмы вероятностей из «сырых» выходов модели: [logits] — кадры подряд по [VOCAB_SIZE]
     * значений (как отдаёт модель). Результат — тот же массив размером кадры × словарь.
     */
    fun logSoftmax(logits: FloatArray, frames: Int, vocab: Int = VOCAB_SIZE): FloatArray {
        val out = FloatArray(frames * vocab)
        for (t in 0 until frames) {
            val base = t * vocab
            var max = Float.NEGATIVE_INFINITY
            for (v in 0 until vocab) max = maxOf(max, logits[base + v])
            var sum = 0.0
            for (v in 0 until vocab) sum += exp((logits[base + v] - max).toDouble())
            val log = max + ln(sum).toFloat()
            for (v in 0 until vocab) out[base + v] = logits[base + v] - log
        }
        return out
    }

    /**
     * Выравнивание: где звучит каждый знак [tokens] в кадрах [logProbs] (кадры × [vocab]).
     * null — кадров меньше, чем нужно, чтобы уложить все знаки.
     */
    fun align(logProbs: FloatArray, frames: Int, tokens: IntArray, vocab: Int = VOCAB_SIZE): Array<Span>? {
        val l = tokens.size
        if (l == 0 || frames <= 0) return null
        // Нужно хотя бы по кадру на знак (и пустой кадр между одинаковыми соседними).
        var needed = l
        for (j in 1 until l) if (tokens[j] == tokens[j - 1]) needed++
        if (frames < needed) return null

        // Состояния: пусто, знак 1, пусто, знак 2, …, знак L, пусто.
        val states = 2 * l + 1
        val label = IntArray(states) { s -> if (s % 2 == 0) BLANK else tokens[s / 2] }
        val neg = -1e30f
        var prev = FloatArray(states) { neg }
        var cur = FloatArray(states)
        // Откуда пришли в состояние: 0 — остались, 1 — с предыдущего, 2 — через одно.
        val from = ByteArray(frames * states)
        prev[0] = logProbs[label[0]]
        if (states > 1) prev[1] = logProbs[label[1]]
        for (t in 1 until frames) {
            val base = t * vocab
            for (s in 0 until states) {
                var best = prev[s]
                var how = 0
                if (s >= 1 && prev[s - 1] > best) {
                    best = prev[s - 1]
                    how = 1
                }
                // Через пустое можно перескочить, только если соседние знаки разные.
                if (s >= 2 && s % 2 == 1 && label[s] != label[s - 2] && prev[s - 2] > best) {
                    best = prev[s - 2]
                    how = 2
                }
                cur[s] = if (best <= neg) neg else best + logProbs[base + label[s]]
                from[t * states + s] = how.toByte()
            }
            val swap = prev
            prev = cur
            cur = swap
        }
        // Конец — на последнем знаке или на пустом после него.
        var s = if (states > 1 && prev[states - 2] > prev[states - 1]) states - 2 else states - 1
        if (prev[s] <= neg) return null
        val path = IntArray(frames)
        for (t in frames - 1 downTo 0) {
            path[t] = s
            s -= from[t * states + s]
        }
        val first = IntArray(l) { -1 }
        val last = IntArray(l) { -1 }
        val peak = FloatArray(l)
        for (t in 0 until frames) {
            val st = path[t]
            if (st % 2 == 0) continue
            val j = st / 2
            if (first[j] < 0) first[j] = t
            last[j] = t
            peak[j] = maxOf(peak[j], exp(logProbs[t * vocab + tokens[j]].toDouble()).toFloat())
        }
        if (first.any { it < 0 }) return null
        return Array(l) { Span(first[it], last[it], peak[it]) }
    }

    /**
     * Разметка строки [text] по выходам модели [logits] (кадры × [VOCAB_SIZE]) для звука,
     * который начинается в песне в [windowStartMs]. null — в строке нет английских слов или
     * выровнять не получилось. [Result.confidence] — насколько модель уверена (0..1): ниже
     * [MIN_CONFIDENCE] голос, скорее всего, не разобран (музыка громче, хор, другой язык).
     */
    fun alignLine(text: String, logits: FloatArray, frames: Int, windowStartMs: Long): Result? {
        val tokens = tokens(text)
        if (tokens.size == 0) return null
        val logProbs = logSoftmax(logits, frames)
        val spans = align(logProbs, frames, tokens.ids) ?: return null
        fun ms(frame: Int): Long = windowStartMs + (frame * FRAME_MS).toLong()

        val keys = ArrayList<TimeKey>()
        var peaks = 0f
        var letters = 0
        for (j in 0 until tokens.size) {
            val pos = tokens.positions[j]
            if (pos < 0) continue
            keys += TimeKey(pos, ms(spans[j].first))
            peaks += spans[j].peak
            letters++
            // Конец слова: после его последней буквы закраска ждёт следующее слово.
            val wordEnds = j + 1 >= tokens.size || tokens.words[j + 1] != tokens.words[j]
            if (wordEnds && j + 1 < tokens.size) {
                val end = ms(spans[j].last + 1)
                val nextStart = ms(spans[minOf(j + 2, tokens.size - 1)].first)
                keys += TimeKey(pos + 1, minOf(end, nextStart))
            }
        }
        return Result(keys, if (letters > 0) peaks / letters else 0f)
    }

    class Result(val keys: List<TimeKey>, val confidence: Float)

    /** Ниже этой уверенности разметку строки не применяем (подобрано на песнях с размеченными словами). */
    const val MIN_CONFIDENCE = 0.1f
}
