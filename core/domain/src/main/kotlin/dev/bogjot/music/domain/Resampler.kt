package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Перевод звука на другую частоту дискретизации (например, 44,1 кГц → 16 кГц для распознавания
 * речи). Каждый новый отсчёт — сумма соседних старых с весами «sinc» в окне Ханна; при понижении
 * частоты верхние звуки, которых в новой частоте быть не может, срезаются (иначе — призвуки).
 */
object Resampler {

    /** Сколько отсчётов НОВОЙ частоты брать с каждой стороны (старых при понижении — во столько же раз больше). */
    private const val HALF_TAPS = 20

    /** Какую долю верхней границы новой частоты оставляем (выше — срез). */
    private const val CUTOFF = 0.9

    /** Форма окна Кайзера: больше — сильнее гасятся лишние звуки за срезом, но шире переход. */
    private const val KAISER_BETA = 7.0

    fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        require(fromRate > 0 && toRate > 0)
        if (fromRate == toRate || input.isEmpty()) return input.copyOf()
        val ratio = toRate.toDouble() / fromRate
        // Срез чуть ниже половины новой частоты.
        val cutoff = min(1.0, ratio) * CUTOFF
        val half = HALF_TAPS / min(1.0, ratio)
        // Веса заранее, с шагом 1/STEPS отсчёта (между ними — линейно): синусы на каждый отсчёт — медленно.
        val table = FloatArray((half * STEPS).toInt() + 2) { i ->
            val x = i.toDouble() / STEPS
            (sinc(x * cutoff) * kaiser(x / half)).toFloat()
        }
        fun kernel(x: Double): Float {
            val f = abs(x) * STEPS
            val i = f.toInt()
            if (i + 1 >= table.size) return 0f
            val t = (f - i).toFloat()
            return table[i] + (table[i + 1] - table[i]) * t
        }
        val outSize = (input.size * ratio).toLong().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val out = FloatArray(outSize)
        for (n in 0 until outSize) {
            val center = n / ratio
            val from = maxOf(0, floor(center - half).toInt() + 1)
            val to = min(input.size - 1, floor(center + half).toInt())
            var sum = 0f
            var weight = 0f
            for (k in from..to) {
                val w = kernel(center - k)
                sum += input[k] * w
                weight += w
            }
            out[n] = if (abs(weight) > 1e-6f) sum / weight else 0f
        }
        return out
    }

    /** Сколько точек таблицы весов на один отсчёт. */
    private const val STEPS = 256

    private fun sinc(x: Double): Double = if (abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)

    private val kaiserNorm = bessel0(KAISER_BETA)

    /** Окно Кайзера на [-1, 1]. */
    private fun kaiser(x: Double): Double = if (abs(x) >= 1.0) 0.0 else bessel0(KAISER_BETA * kotlin.math.sqrt(1.0 - x * x)) / kaiserNorm

    /** Функция Бесселя нулевого порядка (ряд). */
    private fun bessel0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val q = x * x / 4.0
        for (k in 1..40) {
            term *= q / (k.toDouble() * k)
            sum += term
            if (term < 1e-12 * sum) break
        }
        return sum
    }
}
