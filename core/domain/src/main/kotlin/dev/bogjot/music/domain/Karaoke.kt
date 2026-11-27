package dev.bogjot.music.domain

/**
 * Отметка слова в тексте песни для видео: свой цвет, когда до слова доходит закраска ([startMs])
 * и когда слово допето ([endMs] — закраска кончается и ждёт следующего слова).
 * null — как у всех / автоматически.
 */
data class WordMark(val color: Int? = null, val startMs: Long? = null, val endMs: Long? = null) {
    val isEmpty: Boolean get() = color == null && startMs == null && endMs == null
}

/**
 * Время закраски слов строки: слово [i] закрашивается с [starts]`[i]` до [ends]`[i]`.
 * [starts] на один длиннее — последний элемент — когда строка закрашена целиком.
 */
class WordTimes(val starts: LongArray, val ends: LongArray) {
    val size: Int get() = ends.size

    companion object {
        val EMPTY = WordTimes(LongArray(0), LongArray(0))
    }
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
 * Время каждого слова считается само — по числу слогов (поют по слогам, а не по буквам),
 * а слова с заданным временем становятся опорными точками — так закраска «задерживается»
 * там, где нужно. Время слов можно отметить под музыку — тогда закраска идёт точно как поют.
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

    /** Сколько слогов в слове (группы гласных); у слова без гласных («hmm», «2») — один. */
    fun syllables(word: String): Int {
        val lower = word.lowercase()
        var count = 0
        var inVowel = false
        var letters = 0
        for (c in lower) {
            if (c.isLetterOrDigit()) letters++
            val vowel = c in VOWELS
            if (vowel && !inVowel) count++
            inVowel = vowel
        }
        // Английское немое «e» на конце («love», «believe»), но не «le» («little») и не «the».
        val latin = lower.filter { it.isLetter() }
        if (count > 1 && latin.endsWith("e") && !latin.endsWith("le") && latin.all { it in 'a'..'z' }) count--
        return if (count > 0) count else if (letters > 0) 1 else 0
    }

    /** Сколько слогов в строке. */
    private fun syllablesOf(text: String): Int = words(text).sumOf { syllables(text.substring(it)) }

    /**
     * Сколько длится закраска строки, если время не задано: до следующей строки, но не дольше,
     * чем нужно, чтобы спеть столько слогов (в долгих проигрышах последнее слово не тянется).
     */
    fun autoDurationMs(text: String, startMs: Long, nextMs: Long?): Long {
        val sung = MIN_LINE_MS + syllablesOf(text) * MS_PER_SYLLABLE
        val available = nextMs?.let { ((it - startMs) * FILL_SHARE).toLong() } ?: sung
        return available.coerceAtMost(sung).coerceAtLeast(MIN_FILL_MS)
    }

    /**
     * Когда закраска доходит до каждого слова: массив на одно больше числа слов,
     * последний элемент — когда строка закрашена целиком. Пустая строка — пустой массив.
     */
    fun wordStarts(line: KaraokeLine, nextMs: Long?): LongArray = wordTimes(line, nextMs).starts

    /**
     * Когда каждое слово начинает и заканчивает закрашиваться. Слова с отмеченным временем —
     * опорные точки; между ними время делится по слогам. Если у слова отмечено, когда оно
     * допето, закраска на нём заканчивается тогда и ждёт следующего слова.
     */
    fun wordTimes(line: KaraokeLine, nextMs: Long?): WordTimes {
        val start = line.timeMs ?: return WordTimes.EMPTY
        val words = words(line.text)
        val n = words.size
        if (n == 0) return WordTimes.EMPTY
        val weights = FloatArray(n) { syllables(line.text.substring(words[it])) + WORD_EXTRA }

        // Опорные точки: начало строки, слова с заданным временем (или концом предыдущего слова),
        // конец закраски.
        val anchorIndex = ArrayList<Int>()
        val anchorTime = ArrayList<Long>()
        anchorIndex += 0
        anchorTime += line.mark(0).startMs ?: start
        for (i in 1 until n) {
            val t = line.marks[i]?.startMs ?: line.marks[i - 1]?.endMs ?: continue
            anchorIndex += i
            anchorTime += t
        }
        val lastAnchor = anchorTime.last()
        val autoEnd = start + autoDurationMs(line.text, start, nextMs)
        // Если опорное слово позже обычного конца — оставшимся словам даём немного времени после него.
        val tailWeight = (anchorIndex.last() until n).sumOf { weights[it].toDouble() }.toFloat()
        val tail = lastAnchor + (tailWeight * MS_PER_SYLLABLE).toLong()
        val lastEnd = line.marks[n - 1]?.endMs
        val end = lastEnd ?: maxOf(autoEnd, tail)
        anchorIndex += n
        anchorTime += if (lastEnd != null) maxOf(lastEnd, lastAnchor) else nextMs?.let { minOf(end, maxOf(it, lastAnchor)) } ?: end

        // Время не должно идти назад, даже если отметки расставлены вразнобой.
        for (k in 1 until anchorTime.size) {
            if (anchorTime[k] < anchorTime[k - 1]) anchorTime[k] = anchorTime[k - 1]
        }

        val starts = LongArray(n + 1)
        for (a in 0 until anchorIndex.size - 1) {
            val from = anchorIndex[a]
            val to = anchorIndex[a + 1]
            val t0 = anchorTime[a]
            val t1 = anchorTime[a + 1]
            val total = (from until to).sumOf { weights[it].toDouble() }.toFloat().coerceAtLeast(1e-3f)
            var acc = 0f
            for (i in from until to) {
                starts[i] = t0 + ((t1 - t0) * (acc / total)).toLong()
                acc += weights[i]
            }
        }
        starts[n] = anchorTime.last()
        // Конец слова: отмеченный (но не позже начала следующего) или начало следующего.
        val ends = LongArray(n) { i ->
            val next = starts[i + 1]
            (line.marks[i]?.endMs ?: next).coerceIn(starts[i], maxOf(starts[i], next))
        }
        return WordTimes(starts, ends)
    }

    /** Насколько закрашено слово [word] в момент [timeMs]: 0 — ещё нет, 1 — целиком. */
    fun progress(times: WordTimes, word: Int, timeMs: Long): Float {
        if (word < 0 || word >= times.size) return 0f
        val a = times.starts[word]
        val b = times.ends[word]
        return when {
            timeMs <= a -> 0f
            timeMs >= b -> 1f
            else -> (timeMs - a).toFloat() / (b - a).toFloat()
        }
    }

    /** То же по массиву начал слов (конец слова — начало следующего). */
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

    /** Гласные (латиница с ударениями и кириллица) — по ним считаются слоги. */
    private const val VOWELS = "aeiouyàáâãäåæèéêëìíîïòóôõöøùúûüýÿœаеёиоуыэюяіїєў"

    /** Примерно столько поётся один слог, если время слов не задано. */
    private const val MS_PER_SYLLABLE = 320L

    /** Каждому слову — чуть времени сверху (переход между словами). */
    private const val WORD_EXTRA = 0.3f
    private const val MIN_LINE_MS = 500L
    private const val MIN_FILL_MS = 300L

    /** Закраска заканчивается чуть раньше следующей строки. */
    private const val FILL_SHARE = 0.92
}
