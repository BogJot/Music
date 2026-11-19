package dev.bogjot.music.domain

/**
 * Отметка слова в тексте песни для видео: свой цвет и/или своё время, когда до слова
 * доходит закраска. null — как у всех / автоматически.
 */
data class WordMark(val color: Int? = null, val startMs: Long? = null) {
    val isEmpty: Boolean get() = color == null && startMs == null
}

/**
 * Строка текста песни для видео. [timeMs] — когда строка начинается в песне (null — время ещё
 * не расставлено, в видео такая строка не показывается). [marks] — отметки слов по их номеру.
 */
data class KaraokeLine(
    val timeMs: Long?,
    val text: String,
    val marks: Map<Int, WordMark> = emptyMap(),
) {
    /** Новый текст строки; отметки остаются у слов с теми же номерами. */
    fun withText(newText: String): KaraokeLine {
        val count = Karaoke.words(newText).size
        return copy(text = newText, marks = marks.filterKeys { it < count })
    }

    fun withMark(word: Int, mark: WordMark): KaraokeLine =
        copy(marks = if (mark.isEmpty) marks - word else marks + (word to mark))

    fun mark(word: Int): WordMark = marks[word] ?: WordMark()
}

/**
 * Закраска слов («караоке»): слова строки по очереди закрашиваются слева направо.
 * Время каждого слова считается само (по длине слов), а слова с заданным временем
 * становятся опорными точками — так закраска «задерживается» там, где нужно.
 */
object Karaoke {

    /** Слова строки — диапазоны символов (между пробелами). */
    fun words(text: String): List<IntRange> {
        val result = ArrayList<IntRange>()
        var start = -1
        for (i in text.indices) {
            val space = text[i].isWhitespace()
            if (!space && start < 0) start = i
            if (space && start >= 0) {
                result += start until i
                start = -1
            }
        }
        if (start >= 0) result += start until text.length
        return result
    }

    /**
     * Сколько длится закраска строки, если время не задано: до следующей строки, но не дольше,
     * чем нужно, чтобы спеть столько букв (в долгих проигрышах последнее слово не тянется).
     */
    fun autoDurationMs(text: String, startMs: Long, nextMs: Long?): Long {
        val letters = text.count { !it.isWhitespace() }
        val sung = MIN_LINE_MS + letters * MS_PER_LETTER
        val available = nextMs?.let { ((it - startMs) * FILL_SHARE).toLong() } ?: sung
        return available.coerceAtMost(sung).coerceAtLeast(MIN_FILL_MS)
    }

    /**
     * Когда закраска доходит до каждого слова: массив на одно больше числа слов,
     * последний элемент — когда строка закрашена целиком. Пустая строка — пустой массив.
     */
    fun wordStarts(line: KaraokeLine, nextMs: Long?): LongArray {
        val start = line.timeMs ?: return LongArray(0)
        val words = words(line.text)
        val n = words.size
        if (n == 0) return LongArray(0)
        val weights = FloatArray(n) { words[it].count().toFloat() + 1f }

        // Опорные точки: начало строки, слова с заданным временем, конец закраски.
        val anchorIndex = ArrayList<Int>()
        val anchorTime = ArrayList<Long>()
        anchorIndex += 0
        anchorTime += line.mark(0).startMs ?: start
        for (i in 1 until n) {
            val t = line.marks[i]?.startMs ?: continue
            anchorIndex += i
            anchorTime += t
        }
        val lastAnchor = anchorTime.last()
        val autoEnd = start + autoDurationMs(line.text, start, nextMs)
        // Если опорное слово позже обычного конца — оставшимся словам даём немного времени после него.
        val tailWeight = (anchorIndex.last() until n).sumOf { weights[it].toDouble() }.toFloat()
        val end = maxOf(autoEnd, lastAnchor + (tailWeight * MS_PER_LETTER).toLong())
        anchorIndex += n
        anchorTime += nextMs?.let { minOf(end, maxOf(it, lastAnchor)) } ?: end

        // Время не должно идти назад, даже если отметки расставлены вразнобой.
        for (k in 1 until anchorTime.size) {
            if (anchorTime[k] < anchorTime[k - 1]) anchorTime[k] = anchorTime[k - 1]
        }

        val result = LongArray(n + 1)
        for (a in 0 until anchorIndex.size - 1) {
            val from = anchorIndex[a]
            val to = anchorIndex[a + 1]
            val t0 = anchorTime[a]
            val t1 = anchorTime[a + 1]
            val total = (from until to).sumOf { weights[it].toDouble() }.toFloat().coerceAtLeast(1e-3f)
            var acc = 0f
            for (i in from until to) {
                result[i] = t0 + ((t1 - t0) * (acc / total)).toLong()
                acc += weights[i]
            }
        }
        result[n] = anchorTime.last()
        return result
    }

    /** Насколько закрашено слово [word] в момент [timeMs]: 0 — ещё нет, 1 — целиком. */
    fun progress(starts: LongArray, word: Int, timeMs: Long): Float {
        if (word < 0 || word + 1 >= starts.size) return 0f
        val a = starts[word]
        val b = starts[word + 1]
        return when {
            timeMs <= a -> 0f
            timeMs >= b -> 1f
            else -> (timeMs - a).toFloat() / (b - a).toFloat()
        }
    }

    private const val MS_PER_LETTER = 140L
    private const val MIN_LINE_MS = 600L
    private const val MIN_FILL_MS = 300L

    /** Закраска заканчивается чуть раньше следующей строки. */
    private const val FILL_SHARE = 0.92
}
