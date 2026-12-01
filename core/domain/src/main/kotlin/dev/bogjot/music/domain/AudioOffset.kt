package dev.bogjot.music.domain

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Где кусок звука (например, акапелла — только голос) стоит внутри песни: насколько он сдвинут.
 *
 * Сравниваются не сами волны (у акапеллы из другого источника они другие), а «где начинаются звуки»
 * в нескольких полосах частот голоса: каждый слог даёт всплеск и там, и там. Для каждого сдвига
 * всплески перемножаются и складываются; где сумма больше всего — там они и совпали.
 */
object AudioOffset {

    /** Сдвиг: время в песне = время в куске + [offsetMs]. [confidence] — насколько совпадение выделяется (больше — надёжнее). */
    class Result(val offsetMs: Long, val confidence: Float)

    /** Ниже — совпадение не отличить от случайного (подобрано на тестах: случайное даёт 3–5). */
    const val MIN_CONFIDENCE = 8f

    /**
     * Найти сдвиг [part] относительно [song] (оба моно, частота [rate]); сдвиг не больше [maxShiftMs]
     * в обе стороны. null — совпадения нет (другая песня или версия).
     */
    fun find(song: FloatArray, part: FloatArray, rate: Int, maxShiftMs: Long = 180_000): Result? {
        val a = onsets(song, rate)
        val b = onsets(part, rate)
        if (a.isEmpty() || b.isEmpty()) return null
        val frames = maxOf(a[0].size, b[0].size)
        var n = 1
        while (n < 2 * frames) n = n shl 1
        val sum = FloatArray(n)
        val re = FloatArray(n)
        val im = FloatArray(n)
        val re2 = FloatArray(n)
        val im2 = FloatArray(n)
        for (band in a.indices) {
            java.util.Arrays.fill(re, 0f); java.util.Arrays.fill(im, 0f)
            java.util.Arrays.fill(re2, 0f); java.util.Arrays.fill(im2, 0f)
            a[band].copyInto(re)
            b[band].copyInto(re2)
            Fft.transform(re, im)
            Fft.transform(re2, im2)
            // Песня × сопряжённый кусок; обратное преобразование — через сопряжение.
            for (k in 0 until n) {
                val r = re[k] * re2[k] + im[k] * im2[k]
                val i = im[k] * re2[k] - re[k] * im2[k]
                re[k] = r
                im[k] = -i
            }
            Fft.transform(re, im)
            for (k in 0 until n) sum[k] += re[k] / n
        }
        // Сдвиг k кадров: индекс k (вперёд) или n - k (назад).
        val maxLag = minOf((maxShiftMs / FRAME_MS).toInt(), n / 2 - 1)
        fun at(lag: Int) = sum[if (lag >= 0) lag else n + lag]
        var best = 0
        var bestValue = Float.NEGATIVE_INFINITY
        var mean = 0.0
        var count = 0
        for (lag in -maxLag..maxLag) {
            val v = at(lag)
            mean += v
            count++
            if (v > bestValue) { bestValue = v; best = lag }
        }
        mean /= count
        var variance = 0.0
        for (lag in -maxLag..maxLag) {
            // Соседей пика не считаем — они часть того же совпадения.
            if (kotlin.math.abs(lag - best) <= PEAK_WIDTH) continue
            val d = at(lag) - mean
            variance += d * d
        }
        val spread = sqrt(variance / maxOf(1, count - 2 * PEAK_WIDTH - 1))
        if (spread <= 0.0) return null
        val confidence = ((bestValue - mean) / spread).toFloat()
        // Точнее кадра: вершина параболы через пик и двух соседей.
        val left = at(best - 1)
        val right = at(best + 1)
        val denom = left - 2 * bestValue + right
        val fine = if (denom < 0f) (0.5f * (left - right) / denom).coerceIn(-0.5f, 0.5f) else 0f
        val offset = ((best + fine) * FRAME_MS).toLong()
        if (confidence < MIN_CONFIDENCE) return null
        return Result(refine(song, part, rate, offset) ?: offset, confidence)
    }

    /**
     * Уточнить сдвиг до отсчёта по самим волнам — если акапелла из той же записи (тогда волны голоса
     * в ней и в песне совпадают). Берутся самые громкие куски акапеллы. null — волны не похожи,
     * остаётся сдвиг по всплескам (с точностью в пару сотых секунды).
     */
    private fun refine(song: FloatArray, part: FloatArray, rate: Int, offsetMs: Long): Long? {
        val seg = rate * REFINE_SEGMENT_MS / 1000
        val range = rate * REFINE_RANGE_MS / 1000
        val offset = (offsetMs * rate / 1000).toInt()
        // Куски акапеллы, у которых есть место в песне с запасом; самые громкие.
        val starts = (0 until part.size - seg step seg).filter { it + offset - range >= 0 && it + offset + seg + range <= song.size }
            .sortedByDescending { s -> var e = 0.0; for (i in s until s + seg) e += part[i] * part[i]; e }
            .take(REFINE_SEGMENTS)
        if (starts.isEmpty()) return null
        var n = 1
        while (n < seg + 2 * range) n = n shl 1
        val sum = DoubleArray(2 * range + 1)
        val re = FloatArray(n); val im = FloatArray(n); val re2 = FloatArray(n); val im2 = FloatArray(n)
        for (s in starts) {
            java.util.Arrays.fill(re, 0f); java.util.Arrays.fill(im, 0f)
            java.util.Arrays.fill(re2, 0f); java.util.Arrays.fill(im2, 0f)
            val from = s + offset - range
            for (i in 0 until seg + 2 * range) re[i] = song[from + i]
            for (i in 0 until seg) re2[i] = part[s + i]
            var energyA = 0.0; for (i in 0 until seg + 2 * range) energyA += re[i] * re[i]
            var energyB = 0.0; for (i in 0 until seg) energyB += re2[i] * re2[i]
            if (energyA <= 0 || energyB <= 0) continue
            Fft.transform(re, im)
            Fft.transform(re2, im2)
            for (k in 0 until n) {
                val r = re[k] * re2[k] + im[k] * im2[k]
                val i = im[k] * re2[k] - re[k] * im2[k]
                re[k] = r
                im[k] = -i
            }
            Fft.transform(re, im)
            val norm = 1.0 / (n * sqrt(energyA * energyB))
            for (lag in 0..2 * range) sum[lag] += re[lag] * norm
        }
        var best = 0
        for (lag in sum.indices) if (sum[lag] > sum[best]) best = lag
        var mean = 0.0
        for (v in sum) mean += kotlin.math.abs(v)
        mean /= sum.size
        // Пик должен заметно выделяться над обычным уровнем.
        if (sum[best] < REFINE_PEAK * mean) return null
        return ((offset - range + best).toLong() * 1000 + rate / 2) / rate
    }

    /** Всплески звука по полосам: для каждой полосы — ряд по кадрам [FRAME_MS] (среднее 0, разброс 1). */
    fun onsets(x: FloatArray, rate: Int): Array<FloatArray> {
        val hop = rate * FRAME_MS / 1000
        if (x.size < WINDOW || hop <= 0) return emptyArray()
        val frames = (x.size - WINDOW) / hop + 1
        // Полосы — равные по высоте звука (логарифмически) от 150 Гц до 5 кГц.
        val edges = IntArray(BANDS + 1) { i ->
            val hz = LOW_HZ * (HIGH_HZ / LOW_HZ).pow(i.toDouble() / BANDS)
            (hz * WINDOW / rate).toInt().coerceIn(1, WINDOW / 2)
        }
        val window = FloatArray(WINDOW) { (0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * it / WINDOW)).toFloat() }
        val re = FloatArray(WINDOW)
        val im = FloatArray(WINDOW)
        val energy = Array(BANDS) { FloatArray(frames) }
        for (f in 0 until frames) {
            val start = f * hop
            for (j in 0 until WINDOW) {
                re[j] = x[start + j] * window[j]
                im[j] = 0f
            }
            Fft.transform(re, im)
            for (band in 0 until BANDS) {
                var e = 0.0
                for (k in edges[band] until maxOf(edges[band] + 1, edges[band + 1])) e += re[k] * re[k] + im[k] * im[k]
                energy[band][f] = ln(1e-9 + e).toFloat()
            }
        }
        return Array(BANDS) { band ->
            val e = energy[band]
            // Рост громкости (только вверх) — начало звука.
            val d = FloatArray(frames) { f -> if (f == 0) 0f else maxOf(0f, e[f] - e[f - 1]) }
            var mean = 0.0
            for (v in d) mean += v
            mean /= frames
            var variance = 0.0
            for (v in d) variance += (v - mean) * (v - mean)
            val scale = 1.0 / sqrt(variance / frames + 1e-9)
            FloatArray(frames) { ((d[it] - mean) * scale).toFloat() }
        }
    }

    /** Шаг сравнения, мс. */
    const val FRAME_MS = 10

    private const val WINDOW = 1024
    private const val BANDS = 12
    private const val LOW_HZ = 150.0
    private const val HIGH_HZ = 5_000.0
    private const val PEAK_WIDTH = 5

    private const val REFINE_SEGMENT_MS = 2_000
    private const val REFINE_RANGE_MS = 100
    private const val REFINE_SEGMENTS = 8
    private const val REFINE_PEAK = 4.0
}
