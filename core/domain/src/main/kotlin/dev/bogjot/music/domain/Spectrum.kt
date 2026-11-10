package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Полоски для видео: для каждого кадра — высота каждой полоски (0..1).
 *
 * Звук режется на окна по кадрам видео; для окна считается спектр (FFT), полоски — частотные
 * полосы от низких к высоким. Чем громче звук в полосе, тем выше полоска. Громкость приводится
 * к общей шкале по всей песне, поэтому тихие и громкие записи выглядят одинаково живо.
 *
 * Использование: [push] — моно-сэмплы по мере декодирования, в конце [finish].
 */
class SpectrumAnalyzer(
    private val sampleRate: Int,
    private val fps: Int,
    private val bars: Int,
    private val fftSize: Int = 2048,
) {
    init {
        require(fftSize > 0 && fftSize and (fftSize - 1) == 0) { "fftSize должен быть степенью двойки" }
        require(sampleRate > 0 && fps > 0 && bars > 0)
    }

    /** Последние [fftSize] сэмплов (кольцевой буфер). */
    private val ring = FloatArray(fftSize)
    private var written = 0L

    /** Номер следующего кадра и сэмпл, на котором его окно заканчивается. */
    private var nextFrame = 0L
    private var nextEnd = windowEnd(0)

    private val window = FloatArray(fftSize) { i -> (0.5 - 0.5 * cos(2 * PI * i / (fftSize - 1))).toFloat() }
    private val windowSum = window.sum()
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)

    /** Границы полос в номерах FFT-корзин: полоса b — корзины [edges[b], edges[b+1]). */
    private val edges = IntArray(bars + 1).also { e ->
        val binHz = sampleRate.toDouble() / fftSize
        val top = min(MAX_HZ, sampleRate / 2.0 * 0.95)
        for (b in 0..bars) {
            val hz = MIN_HZ * (top / MIN_HZ).pow(b.toDouble() / bars)
            e[b] = (hz / binHz).toInt().coerceIn(1, fftSize / 2 - 1)
        }
        for (b in 1..bars) if (e[b] <= e[b - 1]) e[b] = min(e[b - 1] + 1, fftSize / 2)
    }

    /** Поправка на то, что в музыке высокие частоты тише: +3 дБ на октаву от 200 Гц. */
    private val tiltDb = FloatArray(bars) { b ->
        val centerHz = (edges[b] + edges[b + 1]) / 2.0 * sampleRate / fftSize
        (3.0 * ln(max(centerHz, 200.0) / 200.0) / ln(2.0)).toFloat()
    }

    /** Сырые уровни в дБ: кадр за кадром по [bars] значений. */
    private val levels = ArrayList<FloatArray>()

    fun push(mono: FloatArray, count: Int = mono.size) {
        for (i in 0 until count) {
            ring[(written % fftSize).toInt()] = mono[i]
            written++
            if (written == nextEnd) analyzeFrame()
        }
    }

    /** Все кадры (по [bars] значений 0..1). Кадров столько, сколько длится звук × fps. */
    fun finish(): List<FloatArray> {
        val frames = (written * fps + sampleRate - 1) / sampleRate
        while (nextFrame < frames) {
            // Хвост: дополняем тишиной до конца окна последних кадров.
            ring[(written % fftSize).toInt()] = 0f
            written++
            if (written == nextEnd) analyzeFrame()
        }
        return normalize(levels.subList(0, frames.toInt().coerceAtMost(levels.size)))
    }

    private fun windowEnd(frame: Long): Long = frame * sampleRate / fps + fftSize / 2

    private fun analyzeFrame() {
        // Окно — последние fftSize сэмплов; до начала песни там нули.
        val start = written - fftSize
        for (i in 0 until fftSize) {
            val pos = start + i
            val sample = if (pos < 0) 0f else ring[(pos % fftSize).toInt()]
            re[i] = sample * window[i]
            im[i] = 0f
        }
        Fft.transform(re, im)
        val out = FloatArray(bars)
        for (b in 0 until bars) {
            var peak = 0f
            for (k in edges[b] until max(edges[b + 1], edges[b] + 1)) {
                val m = re[k] * re[k] + im[k] * im[k]
                if (m > peak) peak = m
            }
            // Синус с полной громкостью даёт 0 дБ.
            val amplitude = 2f * sqrt(peak) / windowSum
            out[b] = (20 * log10(max(amplitude, 1e-9f).toDouble())).toFloat() + tiltDb[b]
        }
        levels += out
        nextFrame++
        nextEnd = windowEnd(nextFrame)
    }

    /** Приводим к 0..1: верх — почти самый громкий момент песни, низ — на [RANGE_DB] тише. */
    private fun normalize(frames: List<FloatArray>): List<FloatArray> {
        if (frames.isEmpty()) return emptyList()
        val all = FloatArray(frames.size * bars)
        frames.forEachIndexed { f, v -> v.copyInto(all, f * bars) }
        all.sort()
        val top = max(all[((all.size - 1) * 0.995).toInt()], SILENCE_DB + RANGE_DB)
        val floor = top - RANGE_DB
        val result = ArrayList<FloatArray>(frames.size)
        var prev = FloatArray(bars)
        for (v in frames) {
            val next = FloatArray(bars) { b ->
                val target = ((v[b] - floor) / RANGE_DB).coerceIn(0f, 1f)
                // Быстро вверх, плавно вниз — как у настоящих индикаторов.
                if (target >= prev[b]) prev[b] + (target - prev[b]) * ATTACK else max(target, prev[b] - FALL_PER_SECOND / fps)
            }
            result += next
            prev = next
        }
        return result
    }

    private companion object {
        const val MIN_HZ = 50.0
        const val MAX_HZ = 14_000.0
        const val RANGE_DB = 42f
        /** Ниже этого — тишина: тихая запись не растягивается на всю высоту. */
        const val SILENCE_DB = -90f
        const val ATTACK = 0.75f
        const val FALL_PER_SECOND = 2.2f
    }
}

/** Быстрое преобразование Фурье (радикс-2, на месте). Длина — степень двойки. */
object Fft {
    fun transform(re: FloatArray, im: FloatArray) {
        val n = re.size
        require(n == im.size && n and (n - 1) == 0)
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * PI / len
            val wRe = cos(angle).toFloat()
            val wIm = sin(angle).toFloat()
            var i = 0
            while (i < n) {
                var curRe = 1f
                var curIm = 0f
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tRe = re[b] * curRe - im[b] * curIm
                    val tIm = re[b] * curIm + im[b] * curRe
                    re[b] = re[a] - tRe
                    im[b] = im[a] - tIm
                    re[a] += tRe
                    im[a] += tIm
                    val nRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
