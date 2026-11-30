package dev.bogjot.music.domain

import kotlin.math.exp
import kotlin.math.ln

/**
 * Разметка текста песни по голосу: нейросеть распознавания речи (wav2vec2) даёт для каждого кадра
 * звука (20 мс) вероятность каждой буквы, а здесь находится, где в звуке звучит каждая буква текста —
 * по порядку, самым вероятным путём (выравнивание CTC, алгоритм Витерби).
 *
 * Выравнивается вся песня (отрезок) сразу: буквы всех строк подряд, а каждой строке разрешено
 * звучать только рядом со своим временем из текста песни ([SongAlignment]).
 */
object VoiceAlignment {

    /** Длина кадра модели, мс. */
    const val FRAME_MS = 20L

    /** Словарь модели: какие у неё знаки и под какими номерами. */
    class Vocabulary(
        val size: Int,
        val blank: Int,
        val wordSeparator: Int,
        private val letters: Map<Char, Int>,
    ) {
        /** Номер буквы (null — такой буквы у модели нет). */
        fun id(c: Char): Int? = letters[normalize(c)]

        companion object {
            /** wav2vec2-base-960h и wav2vec2-large-960h-lv60-self: заглавные латинские, 32 знака. */
            val LIBRISPEECH = Vocabulary(
                size = 32, blank = 0, wordSeparator = 4,
                letters = mapOf(
                    'E' to 5, 'T' to 6, 'A' to 7, 'O' to 8, 'N' to 9, 'I' to 10, 'H' to 11, 'S' to 12, 'R' to 13,
                    'D' to 14, 'L' to 15, 'U' to 16, 'M' to 17, 'W' to 18, 'C' to 19, 'F' to 20, 'G' to 21, 'Y' to 22,
                    'P' to 23, 'B' to 24, 'V' to 25, 'K' to 26, '\'' to 27, 'X' to 28, 'J' to 29, 'Q' to 30, 'Z' to 31,
                ),
            )

            /** wav2vec2-large-xlsr-53-english: строчные латинские, апостроф и дефис, 33 знака. */
            val XLSR_ENGLISH = Vocabulary(
                size = 33, blank = 0, wordSeparator = 4,
                letters = buildMap {
                    put('\'', 5)
                    put('-', 6)
                    "ABCDEFGHIJKLMNOPQRSTUVWXYZ".forEachIndexed { i, c -> put(c, 7 + i) }
                },
            )
        }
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

    /**
     * Знаки текста для модели: буквы слов, между словами — разделитель.
     * [positions] — номер символа в тексте строки (−1 у разделителя), [words] — номер слова.
     */
    class Tokens(val ids: IntArray, val positions: IntArray, val words: IntArray) {
        val size: Int get() = ids.size
    }

    /** Знаки строки. Слова без знакомых модели букв (цифры, другие алфавиты) пропускаются. */
    fun tokens(text: String, vocab: Vocabulary = Vocabulary.LIBRISPEECH): Tokens {
        val ids = ArrayList<Int>()
        val positions = ArrayList<Int>()
        val words = ArrayList<Int>()
        Karaoke.words(text).forEachIndexed { w, range ->
            val letters = range.filter { vocab.id(text[it]) != null }
            if (letters.isEmpty()) return@forEachIndexed
            if (ids.isNotEmpty()) {
                ids += vocab.wordSeparator
                positions += -1
                words += -1
            }
            for (i in letters) {
                ids += vocab.id(text[i])!!
                positions += i
                words += w
            }
        }
        return Tokens(ids.toIntArray(), positions.toIntArray(), words.toIntArray())
    }

    /** Где звучит знак: кадры [first]..[last] и наибольшая вероятность в них ([peak], 0..1). */
    class Span(val first: Int, val last: Int, val peak: Float)

    /**
     * Логарифмы вероятностей из «сырых» выходов модели: [logits] — кадры подряд по [vocab]
     * значений (как отдаёт модель). Результат — тот же массив размером кадры × словарь.
     */
    fun logSoftmax(logits: FloatArray, frames: Int, vocab: Int): FloatArray {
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
     * Знаку j разрешены только кадры [lo]`[j]`..[hi]`[j]` (не убывают); без ограничений — весь звук.
     * null — уложить знаки в разрешённые кадры нельзя.
     */
    fun align(
        logProbs: FloatArray,
        frames: Int,
        tokens: IntArray,
        vocab: Int,
        blank: Int = 0,
        lo: IntArray? = null,
        hi: IntArray? = null,
    ): Array<Span>? {
        val l = tokens.size
        if (l == 0 || frames <= 0) return null
        val states = 2 * l + 1
        val label = IntArray(states) { s -> if (s % 2 == 0) blank else tokens[s / 2] }
        // Разрешённые кадры каждого состояния: пустые между знаками — от окна левого до окна правого.
        val sLo = IntArray(states)
        val sHi = IntArray(states)
        for (s in 0 until states) {
            if (s % 2 == 1) {
                sLo[s] = lo?.get(s / 2) ?: 0
                sHi[s] = hi?.get(s / 2) ?: (frames - 1)
            } else {
                val left = s / 2 - 1
                val right = s / 2
                sLo[s] = if (left >= 0) (lo?.get(left) ?: 0) else 0
                sHi[s] = if (right < l) (hi?.get(right) ?: (frames - 1)) else frames - 1
            }
        }
        for (s in 1 until states) if (sLo[s] < sLo[s - 1]) sLo[s] = sLo[s - 1]
        for (s in states - 2 downTo 0) if (sHi[s] > sHi[s + 1]) sHi[s] = sHi[s + 1]
        sLo[0] = 0
        sHi[states - 1] = frames - 1
        // Активные состояния кадра t — подряд: [from[t], to[t]].
        val first = IntArray(frames)
        val last = IntArray(frames)
        var p = 0
        var q = 0
        for (t in 0 until frames) {
            while (p < states && sHi[p] < t) p++
            if (q < p) q = p
            while (q + 1 < states && sLo[q + 1] <= t) q++
            first[t] = p
            last[t] = q
        }
        val offsets = LongArray(frames + 1)
        for (t in 0 until frames) offsets[t + 1] = offsets[t] + maxOf(0, last[t] - first[t] + 1)
        if (offsets[frames] > Int.MAX_VALUE) return null
        // Откуда пришли в состояние: 0 — остались, 1 — с предыдущего, 2 — через одно.
        val from = ByteArray(offsets[frames].toInt())
        val neg = -1e30f
        var prev = FloatArray(states) { neg }
        var cur = FloatArray(states) { neg }
        if (first[0] == 0) {
            prev[0] = logProbs[label[0]]
            if (last[0] >= 1) prev[1] = logProbs[label[1]]
        }
        for (t in 1 until frames) {
            val base = t * vocab
            val a = first[t]
            val b = last[t]
            for (s in a..b) {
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
                cur[s] = if (best <= neg / 2) neg else best + logProbs[base + label[s]]
                from[(offsets[t] + (s - a)).toInt()] = how.toByte()
            }
            val swap = prev
            prev = cur
            cur = swap
            java.util.Arrays.fill(cur, neg)
        }
        var s = if (states > 1 && prev[states - 2] > prev[states - 1]) states - 2 else states - 1
        if (prev[s] <= neg / 2) return null
        val path = IntArray(frames)
        for (t in frames - 1 downTo 0) {
            path[t] = s
            if (t > 0) s -= from[(offsets[t] + (s - first[t])).toInt()]
        }
        val firstFrame = IntArray(l) { -1 }
        val lastFrame = IntArray(l) { -1 }
        val peak = FloatArray(l)
        for (t in 0 until frames) {
            val st = path[t]
            if (st % 2 == 0) continue
            val j = st / 2
            if (firstFrame[j] < 0) firstFrame[j] = t
            lastFrame[j] = t
            peak[j] = maxOf(peak[j], exp(logProbs[t * vocab + tokens[j]].toDouble()).toFloat())
        }
        if (firstFrame.any { it < 0 }) return null
        return Array(l) { Span(firstFrame[it], lastFrame[it], peak[it]) }
    }
}
