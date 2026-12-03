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
 * Отметка времени внутри строки: закраска доходит до символа [pos] строки (номер символа в
 * тексте строки) в момент [ms]. Две отметки на одном месте — закраска там стоит (слог допет,
 * следующий ещё не начали).
 */
data class TimeKey(val pos: Int, val ms: Long)

/**
 * Строка текста песни для видео. [timeMs] — когда строка начинается в песне (null — время ещё
 * не расставлено, в видео такая строка не показывается). [marks] — отметки слов по их номеру.
 * [keys] — время отдельных слогов и букв (отмечено под музыку или найдено по голосу).
 */
data class KaraokeLine(
    val timeMs: Long?,
    val text: String,
    val marks: Map<Int, WordMark> = emptyMap(),
    val keys: List<TimeKey> = emptyList(),
) {
    /** Новый текст строки; отметки остаются у слов с теми же номерами (время букв — нет). */
    fun withText(newText: String): KaraokeLine {
        val count = Karaoke.words(newText).size
        return copy(
            text = newText,
            marks = marks.filterKeys { it < count },
            keys = if (newText == text) keys else emptyList(),
        )
    }

    fun withMark(word: Int, mark: WordMark): KaraokeLine =
        copy(marks = if (mark.isEmpty) marks - word else marks + (word to mark))

    fun mark(word: Int): WordMark = marks[word] ?: WordMark()

    /** Есть ли у слова [word] отмеченное время слогов. */
    fun hasKeysIn(word: Int): Boolean {
        val range = Karaoke.words(text).getOrNull(word) ?: return false
        return keys.any { it.pos in range.first..range.last + 1 }
    }

    /** Без отмеченного времени слова [word]: его слогов, начала и «допето». */
    fun withoutTiming(word: Int): KaraokeLine {
        val range = Karaoke.words(text).getOrNull(word) ?: return this
        val mark = mark(word)
        return copy(keys = keys.filter { it.pos !in range.first..range.last + 1 })
            .withMark(word, mark.copy(startMs = null, endMs = null))
    }

    /** С отметкой: закраска доходит до символа [pos] в момент [ms]. */
    fun withKey(pos: Int, ms: Long): KaraokeLine = copy(keys = keys + TimeKey(pos, ms))
}

/**
 * Закраска строки во времени: до какого символа строки она дошла в каждый момент. Ломаная —
 * время [ms] (не убывает) и место [pos] (номер символа, не убывает); между точками — плавно.
 */
class LineTiming(private val ms: LongArray, private val pos: FloatArray) {
    val isEmpty: Boolean get() = ms.isEmpty()

    /** Когда строка закрашена целиком. */
    val endMs: Long get() = if (ms.isEmpty()) 0L else ms.last()

    /** До какого места (номер символа, дробно) дошла закраска в момент [t]. */
    fun positionAt(t: Long): Float {
        if (ms.isEmpty()) return 0f
        if (t < ms[0]) return pos[0]
        if (t >= ms.last()) return pos.last()
        // Последняя точка не позже t.
        var lo = 0
        var hi = ms.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (ms[mid] <= t) lo = mid else hi = mid - 1
        }
        val i = lo
        val j = i + 1
        if (j >= ms.size || ms[j] == ms[i]) return pos[i]
        return pos[i] + (pos[j] - pos[i]) * (t - ms[i]).toFloat() / (ms[j] - ms[i]).toFloat()
    }

    /** Когда закраска доходит до места [p] (первый раз). */
    fun timeAt(p: Float): Long {
        if (ms.isEmpty()) return 0L
        if (p <= pos[0]) return ms[0]
        for (k in 1 until pos.size) {
            if (pos[k] >= p) {
                val dp = pos[k] - pos[k - 1]
                if (dp <= 0f) return ms[k]
                return ms[k - 1] + ((ms[k] - ms[k - 1]) * ((p - pos[k - 1]) / dp)).toLong()
            }
        }
        return ms.last()
    }

    /**
     * Та же закраска, но со скоростью [speed] (0,5 — вдвое медленнее, 2 — вдвое быстрее) и сдвигом
     * [shiftMs] (больше нуля — позже). Строка всё равно закрашивается до [limitMs] (начала следующей
     * строки): медленнее, чем позволяет место до неё, не станет — иначе слова не успеют закраситься.
     */
    fun adjusted(speed: Float, shiftMs: Long, limitMs: Long?): LineTiming {
        if (ms.isEmpty() || (speed == 1f && shiftMs == 0L)) return this
        val k = speed.coerceIn(0.1f, 10f)
        val start = ms[0] + shiftMs
        val out = LongArray(ms.size) { start + ((ms[it] - ms[0]) / k).toLong() }
        val cap = limitMs?.minus(LIMIT_GAP_MS)
        if (cap != null && out.last() > cap && cap > start) {
            val have = (out.last() - start).toDouble()
            val room = (cap - start).toDouble()
            for (i in out.indices) out[i] = start + ((out[i] - start) * room / have).toLong()
        }
        return LineTiming(out, pos)
    }

    companion object {
        val EMPTY = LineTiming(LongArray(0), FloatArray(0))

        /** Закраска кончается хотя бы на столько раньше следующей строки. */
        private const val LIMIT_GAP_MS = 80L
    }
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

    /** Сколько слогов в слове; у слова без гласных («hmm», «2») — один, без букв — ни одного. */
    fun syllables(word: String): Int = Syllables.count(word)

    /** Сколько слогов в строке. */
    private fun syllablesOf(text: String): Int = words(text).sumOf { syllables(text.substring(it)) }

    /**
     * Сколько длится закраска строки, если время не задано: до следующей строки, но не дольше,
     * чем нужно, чтобы спеть столько слогов (в долгих проигрышах последнее слово не тянется).
     */
    fun autoDurationMs(text: String, startMs: Long, nextMs: Long?, tempoMs: Long = MS_PER_SYLLABLE): Long {
        val sung = MIN_LINE_MS + syllablesOf(text) * tempoMs
        val available = nextMs?.let { ((it - startMs) * FILL_SHARE).toLong() } ?: sung
        return available.coerceAtMost(sung).coerceAtLeast(MIN_FILL_MS)
    }

    /**
     * Когда закраска доходит до каждого слова: массив на одно больше числа слов,
     * последний элемент — когда строка закрашена целиком. Пустая строка — пустой массив.
     */
    fun wordStarts(line: KaraokeLine, nextMs: Long?, tempoMs: Long = MS_PER_SYLLABLE): LongArray =
        wordTimes(line, nextMs, tempoMs).starts

    /**
     * Темп песни: сколько мс поётся один слог. Считается по самой песне — по времени между строками
     * (медленную песню не торопим, быструю не тянем); меньше трёх строк со временем — обычный темп.
     */
    fun songTempo(lines: List<KaraokeLine>): Long {
        val perSyllable = ArrayList<Double>()
        for (i in 0 until lines.size - 1) {
            val a = lines[i].timeMs ?: continue
            val b = lines[i + 1].timeMs ?: continue
            val syllables = syllablesOf(lines[i].text)
            val gap = b - a
            if (syllables <= 0 || gap <= 0 || gap > TEMPO_MAX_GAP_MS) continue
            perSyllable += gap.toDouble() / syllables
        }
        if (perSyllable.size < 3) return MS_PER_SYLLABLE
        perSyllable.sort()
        // Берём меньшую часть: между строками бывают паузы, а настоящий темп — быстрее среднего промежутка.
        val typical = perSyllable[(perSyllable.size * TEMPO_QUANTILE).toInt().coerceAtMost(perSyllable.size - 1)]
        return typical.toLong().coerceIn(MIN_TEMPO_MS, MAX_TEMPO_MS)
    }

    /** Когда каждое слово начинает и заканчивает закрашиваться (по [lineTiming]). */
    fun wordTimes(line: KaraokeLine, nextMs: Long?, tempoMs: Long = MS_PER_SYLLABLE): WordTimes {
        val timing = lineTiming(line, nextMs, tempoMs)
        if (timing.isEmpty) return WordTimes.EMPTY
        val words = words(line.text)
        val starts = LongArray(words.size + 1)
        val ends = LongArray(words.size)
        words.forEachIndexed { w, range ->
            starts[w] = timing.timeAt(range.first.toFloat())
            ends[w] = timing.timeAt((range.last + 1).toFloat())
        }
        starts[words.size] = timing.endMs
        return WordTimes(starts, ends)
    }

    /** Насколько закрашено каждое слово строки при закраске до места [position] (0..1). */
    fun wordFractions(text: String, position: Float): FloatArray {
        val words = words(text)
        return FloatArray(words.size) { w ->
            val r = words[w]
            ((position - r.first) / (r.last + 1 - r.first)).coerceIn(0f, 1f)
        }
    }

    /**
     * Закраска строки во времени. Опорные точки — начало строки, отмеченное время слов
     * ([KaraokeLine.marks]) и слогов/букв ([KaraokeLine.keys]), конец закраски. Между ними время
     * делится по слогам, а внутри слога (или куска между отметками) закраска идёт равномерно —
     * как в Apple Music: если слог тянут, он и закрашивается медленно («come·baaack»).
     */
    fun lineTiming(line: KaraokeLine, nextMs: Long?, tempoMs: Long = MS_PER_SYLLABLE): LineTiming {
        val start = line.timeMs ?: return LineTiming.EMPTY
        val text = line.text
        val words = words(text)
        if (words.isEmpty()) return LineTiming.EMPTY
        val shape = Shape(text, words)
        val first = words.first().first
        val textEnd = words.last().last + 1

        // Опорные точки.
        val anchors = ArrayList<TimeKey>()
        line.keys.forEach { if (it.pos in first..textEnd) anchors += it }
        words.forEachIndexed { w, r ->
            line.marks[w]?.startMs?.let { anchors += TimeKey(r.first, it) }
            line.marks[w]?.endMs?.let { anchors += TimeKey(r.last + 1, it) }
        }
        if (anchors.none { it.pos <= first }) anchors += TimeKey(first, start)
        anchors.sortWith(compareBy<TimeKey>({ it.pos }, { it.ms }))
        // Время не идёт назад, даже если отметки расставлены вразнобой.
        for (k in 1 until anchors.size) {
            if (anchors[k].ms < anchors[k - 1].ms) anchors[k] = anchors[k].copy(ms = anchors[k - 1].ms)
        }
        if (anchors.last().pos < textEnd) {
            val last = anchors.last()
            val autoEnd = start + autoDurationMs(text, start, nextMs, tempoMs)
            // Оставшимся слогам после последней отметки — немного времени после неё.
            val tail = last.ms + (shape.weight(last.pos, textEnd) * tempoMs).toLong()
            var end = maxOf(autoEnd, tail)
            if (nextMs != null) end = minOf(end, maxOf(nextMs, last.ms))
            anchors += TimeKey(textEnd, maxOf(end, last.ms))
        }

        val outMs = ArrayList<Long>()
        val outPos = ArrayList<Float>()
        fun point(p: Int, t: Long) {
            outMs += t
            outPos += p.toFloat()
        }
        point(anchors[0].pos, anchors[0].ms)
        for (k in 0 until anchors.size - 1) {
            val a = anchors[k]
            val b = anchors[k + 1]
            if (b.pos > a.pos) shape.fill(a.pos, b.pos, a.ms, b.ms, ::point) else point(b.pos, b.ms)
        }
        return LineTiming(outMs.toLongArray(), outPos.toFloatArray())
    }

    /** Слоги строки: какому слогу принадлежит каждый символ. */
    private class Shape(text: String, words: List<IntRange>) {
        /** Номер слога символа (−1 — пробел или знак вне слов). */
        val syllableOf = IntArray(text.length) { -1 }
        val syllables = ArrayList<IntRange>()
        val weights = ArrayList<Float>()

        init {
            for (r in words) {
                val word = text.substring(r)
                Syllables.split(word).forEachIndexed { k, s ->
                    val id = syllables.size
                    syllables += (r.first + s.first)..(r.first + s.last)
                    weights += 1f + if (k == 0) WORD_EXTRA else 0f
                    for (i in s) syllableOf[r.first + i] = id
                }
            }
        }

        /** Сколько «слогов» (с учётом частей слогов) в символах [from, to). */
        fun weight(from: Int, to: Int): Float {
            var total = 0f
            for (id in syllables.indices) {
                val s = syllables[id]
                val inside = minOf(to, s.last + 1) - maxOf(from, s.first)
                if (inside > 0) total += weights[id] * inside / (s.last - s.first + 1)
            }
            return total
        }

        /** Точки закраски для символов [from, to) за время [t0, t1]. */
        fun fill(from: Int, to: Int, t0: Long, t1: Long, point: (Int, Long) -> Unit) {
            val total = weight(from, to)
            val span = (t1 - t0).toFloat()
            val duration = FloatArray(to - from)
            if (total <= 0f) {
                // Только пробелы и знаки — время делится поровну.
                for (i in duration.indices) duration[i] = span / duration.size
            } else {
                var c = from
                while (c < to) {
                    val id = syllableOf[c]
                    if (id < 0) {
                        c++
                        continue
                    }
                    // Часть слога в этом отрезке.
                    var e = c
                    while (e < to && syllableOf[e] == id) e++
                    val s = syllables[id]
                    val time = span * (weights[id] * (e - c) / (s.last - s.first + 1)) / total
                    // Внутри слога — равномерно (как в Apple Music: кусок с одним временем заливается ровно).
                    for (i in c until e) duration[i - from] = time / (e - c)
                    c = e
                }
            }
            var acc = 0f
            for (i in duration.indices) {
                acc += duration[i]
                point(from + i + 1, if (i == duration.lastIndex) t1 else t0 + acc.toLong().coerceAtMost(t1 - t0))
            }
        }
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

    /** Примерно столько поётся один слог, если время слов не задано. */
    private const val MS_PER_SYLLABLE = 320L

    /** Каждому слову — чуть времени сверху (переход между словами). */
    private const val WORD_EXTRA = 0.3f
    private const val MIN_LINE_MS = 500L
    private const val MIN_FILL_MS = 300L

    /** Закраска заканчивается чуть раньше следующей строки. */
    private const val FILL_SHARE = 0.93

    /** Темп песни: берётся этот «нижний» кусок промежутков между строками (см. [songTempo]) и границы. */
    private const val TEMPO_QUANTILE = 0.35
    private const val TEMPO_MAX_GAP_MS = 9_000L
    private const val MIN_TEMPO_MS = 240L
    private const val MAX_TEMPO_MS = 900L
}
