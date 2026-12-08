package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Качественная смена скорости «как у пластинки» (скорость и тон вместе): звук читается быстрее или
 * медленнее с интерполяцией окном sinc (окно Кайзера, по [ZEROS] нулей в каждую сторону). Перед
 * ускорением частоты выше новой границы срезаются — нет «звона» и металлических призвуков,
 * которые даёт простая линейная интерполяция.
 *
 * [ratio] — сколько входных кадров на один выходной (1,25 — быстрее и выше, 0,8 — медленнее и ниже).
 * Поток: [process] можно звать кусками любого размера; на конце — [drain].
 */
class SincResampler(private val channels: Int, val ratio: Double) {
    private val cutoff = min(1.0, 1.0 / ratio) * PASSBAND
    private val half = ceil(ZEROS / cutoff).toInt()
    private var hist = FloatArray(4096 * channels)
    private var histFrames = half // в начале — тишина, чтобы первый кадр был на месте
    private var pos = half.toDouble()
    private var out = FloatArray(0)

    /** Выход последнего вызова (каналы чередуются). */
    val output: FloatArray get() = out

    /** Добавить [frames] кадров; вернуть число готовых выходных кадров (в [output]). */
    fun process(input: FloatArray, frames: Int): Int {
        append(input, frames)
        return render()
    }

    /** Конец потока: дописать хвост (он «застрял» в окне фильтра). */
    fun drain(): Int {
        append(FloatArray(half * channels), half)
        val n = render()
        return n
    }

    private fun append(input: FloatArray, frames: Int) {
        val need = (histFrames + frames) * channels
        if (need > hist.size) hist = hist.copyOf(maxOf(need, hist.size * 2))
        System.arraycopy(input, 0, hist, histFrames * channels, frames * channels)
        histFrames += frames
    }

    private fun render(): Int {
        val ch = channels
        val avail = ((histFrames - half - pos) / ratio).toInt().coerceAtLeast(0) + 1
        if (out.size < avail * ch) out = FloatArray(avail * ch)
        var count = 0
        val acc = DoubleArray(ch)
        while (true) {
            val base = floor(pos).toInt()
            if (base + half >= histFrames) break
            val frac = pos - base
            acc.fill(0.0)
            var wsum = 0.0
            for (j in -half + 1..half) {
                val d = j - frac
                val u = abs(d) * cutoff
                if (u >= ZEROS) continue
                val t = u * RES
                val ti = t.toInt()
                val w = TABLE[ti] + (TABLE[ti + 1] - TABLE[ti]) * (t - ti)
                wsum += w
                val idx = (base + j) * ch
                for (c in 0 until ch) acc[c] += w * hist[idx + c]
            }
            val norm = if (wsum > 1e-9) 1.0 / wsum else 0.0
            if (out.size < (count + 1) * ch) out = out.copyOf((count + 1) * ch * 2)
            for (c in 0 until ch) out[count * ch + c] = (acc[c] * norm).toFloat()
            count++
            pos += ratio
        }
        // Выкинуть то, что больше не понадобится.
        val drop = (floor(pos).toInt() - half + 1).coerceIn(0, histFrames)
        if (drop > 0) {
            System.arraycopy(hist, drop * ch, hist, 0, (histFrames - drop) * ch)
            histFrames -= drop
            pos -= drop
        }
        return count
    }

    companion object {
        const val ZEROS = 24
        private const val RES = 512
        private const val PASSBAND = 0.96
        private const val BETA = 9.0

        /** sinc(u)·окно Кайзера(u / ZEROS), u ∈ [0, ZEROS], шаг 1/RES. */
        private val TABLE = DoubleArray(ZEROS * RES + 2) { i ->
            val u = i.toDouble() / RES
            if (u >= ZEROS) return@DoubleArray 0.0
            val sinc = if (u == 0.0) 1.0 else sin(PI * u) / (PI * u)
            val r = u / ZEROS
            sinc * bessel0(BETA * sqrt(1 - r * r)) / bessel0(BETA)
        }

        private fun bessel0(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            var k = 1
            while (term > 1e-12 * sum) {
                val q = x / (2 * k)
                term *= q * q
                sum += term
                k++
            }
            return sum
        }
    }
}
