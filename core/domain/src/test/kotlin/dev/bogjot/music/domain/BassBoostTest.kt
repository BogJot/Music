package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class BassBoostTest {
    private val rate = 44_100

    private fun sine(hz: Double, amp: Double, seconds: Double = 1.0) =
        FloatArray((rate * seconds).toInt() * 2) { i -> (amp * sin(2 * PI * hz * (i / 2) / rate)).toFloat() }

    private fun rms(x: FloatArray, from: Int) =
        sqrt((from until x.size).sumOf { x[it].toDouble() * x[it] } / (x.size - from))

    private fun run(boost: BassBoost, x: FloatArray): FloatArray {
        val y = x.copyOf()
        var f = 0
        while (f < y.size / 2) {
            // Кусками разного размера, как в плеере.
            val n = minOf(777, y.size / 2 - f)
            val part = y.copyOfRange(f * 2, (f + n) * 2)
            boost.process(part, n, 2, rate)
            part.copyInto(y, f * 2)
            f += n
        }
        return y
    }

    @Test
    fun offPassesSoundThroughOnlyDelayed() {
        val b = BassBoost()
        val x = sine(440.0, 0.5)
        val y = run(b, x)
        val d = b.latencyFrames * 2
        for (i in 2000 until x.size - d) assertEquals(x[i], y[i + d], 1e-6f)
    }

    @Test
    fun liftsBassNotTreble() {
        fun gainAt(hz: Double): Double {
            val b = BassBoost().apply { gainDb = 10f; frequencyHz = 100f }
            val x = sine(hz, 0.1)
            return 20 * log10(rms(run(b, x), rate / 2) / rms(x, rate / 2))
        }
        val low = gainAt(40.0)
        val high = gainAt(3_000.0)
        // Бас поднят почти на 10 дБ относительно верха; верх тише на запас громкости (5 дБ).
        assertTrue("low-high ${low - high}", abs(low - high - 10) < 1.2)
        assertTrue("high $high", abs(high + 5) < 0.3)
    }

    @Test
    fun loudBassNeverClips() {
        val b = BassBoost().apply { gainDb = 15f; frequencyHz = 120f }
        val x = FloatArray(rate * 2 * 2) { i ->
            val t = (i / 2).toDouble() / rate
            (0.7 * sin(2 * PI * 55 * t) + 0.3 * sin(2 * PI * 1_000 * t)).toFloat()
        }
        val y = run(b, x)
        val peak = y.maxOf { abs(it) }
        assertTrue("peak $peak", peak <= BassBoost.CEILING + 1e-4)
        assertTrue(y.none { it.isNaN() })
    }

    @Test
    fun sliderMoveHasNoClicks() {
        val b = BassBoost().apply { gainDb = 0f; frequencyHz = 80f }
        val x = sine(60.0, 0.2, 2.0)
        val y = x.copyOf()
        val half = x.size / 4
        val p1 = y.copyOfRange(0, half * 2); b.process(p1, half, 2, rate); p1.copyInto(y, 0)
        b.gainDb = 12f
        val p2 = y.copyOfRange(half * 2, y.size); b.process(p2, y.size / 2 - half, 2, rate); p2.copyInto(y, half * 2)
        // Соседние отсчёты синуса 60 Гц различаются мало; скачок дал бы большую разницу.
        var maxStep = 0f
        for (i in 4 until y.size step 2) maxStep = maxOf(maxStep, abs(y[i] - y[i - 2]))
        assertTrue("step $maxStep", maxStep < 0.01f)
    }
}
