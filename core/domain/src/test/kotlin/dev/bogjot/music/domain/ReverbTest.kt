package dev.bogjot.music.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.random.Random

class ReverbTest {
    private val rate = 44_100

    private fun run(r: Reverb, x: FloatArray): FloatArray {
        val y = x.copyOf()
        var f = 0
        while (f < y.size / 2) {
            val n = minOf(512, y.size / 2 - f)
            val part = y.copyOfRange(f * 2, (f + n) * 2)
            r.process(part, n, 2, rate)
            part.copyInto(y, f * 2)
            f += n
        }
        return y
    }

    private fun noise(seconds: Double, amp: Float, seed: Int = 1): FloatArray {
        val rnd = Random(seed)
        return FloatArray((rate * seconds).toInt() * 2) { i -> if (i % 2 == 0) (rnd.nextFloat() * 2 - 1) * amp else 0f }
            .also { for (i in it.indices step 2) it[i + 1] = it[i] }
    }

    private fun rms(x: FloatArray, from: Int, to: Int, ch: Int = 0): Double {
        var s = 0.0; var n = 0
        var i = from * 2 + ch
        while (i < to * 2) { s += x[i].toDouble() * x[i]; n++; i += 2 }
        return sqrt(s / n)
    }

    @Test
    fun offLeavesSoundUntouched() {
        val x = noise(0.5, 0.5f)
        assertArrayEquals(x, run(Reverb(), x), 0f)
    }

    @Test
    fun tailFadesInAboutTheRightTime() {
        for (size in listOf(0.3f, 0.8f)) {
            val r = Reverb().apply { mix = 1f; this.size = size; damping = 0f; preDelayMs = 0f }
            run(r, FloatArray(2_000)) // включить и дать сгладиться «сколько эха»
            val x = FloatArray(rate * 10 * 2)
            x[0] = 1f; x[1] = 1f
            val y = run(r, x).also { it[0] -= 0.7f; it[1] -= 0.7f } // без самого щелчка — только эхо
            // Уровень по 20 мс; время, за которое хвост стих на 30 дБ, ×2 = T60.
            val win = rate / 50
            val levels = (0 until y.size / 2 / win).map { 20 * log10(rms(y, it * win, (it + 1) * win) + 1e-12) }
            val peak = levels.indices.maxBy { levels[it] }
            val drop = (peak until levels.size).first { levels[it] < levels[peak] - 30 }
            val t60 = (drop - peak) * 0.02 * 2
            val expected = 0.4 * (7.0 / 0.4).let { Math.pow(it, size.toDouble()) }
            assertTrue("size $size t60 $t60 expected $expected", abs(t60 - expected) / expected < 0.35)
        }
    }

    @Test
    fun echoLoudnessDoesNotDependOnHallSize() {
        fun wetDb(size: Float): Double {
            val r = Reverb().apply { mix = 1f; this.size = size; damping = 0.3f }
            val x = noise(6.0, 0.2f)
            val y = run(r, x)
            val from = rate * 4; val to = rate * 6
            // Мокрая часть = выход − 0,7·вход.
            val wet = FloatArray(y.size) { y[it] - 0.7f * x[it] }
            return 20 * log10(rms(wet, from, to) / rms(x, from, to))
        }
        val small = wetDb(0.1f); val big = wetDb(1f)
        assertTrue("small $small big $big", abs(small - big) < 4 && abs(small) < 6 && abs(big) < 6)
    }

    @Test
    fun stableWithLongestTailAndLoudInput() {
        val r = Reverb().apply { mix = 1f; size = 1f; damping = 0f }
        val y = run(r, noise(10.0, 0.9f))
        assertTrue(y.none { it.isNaN() || it.isInfinite() })
        assertTrue("peak ${y.maxOf { abs(it) }}", y.maxOf { abs(it) } < 4f)
    }

    @Test
    fun echoIsWideStereo() {
        val r = Reverb().apply { mix = 1f; size = 0.6f }
        val x = noise(4.0, 0.3f)
        val y = run(r, x)
        var lr = 0.0; var ll = 0.0; var rr = 0.0
        for (i in rate * 2 until rate * 4) {
            val l = y[2 * i] - 0.7 * x[2 * i]; val rt = y[2 * i + 1] - 0.7 * x[2 * i + 1]
            lr += l * rt; ll += l * l; rr += rt * rt
        }
        val corr = lr / sqrt(ll * rr)
        assertTrue("corr $corr", abs(corr) < 0.5)
    }

    @Test
    fun sizeSliderMoveHasNoClicks() {
        val r = Reverb().apply { mix = 0.5f; size = 0.2f }
        val x = FloatArray(rate * 2 * 2) { i -> (0.3 * kotlin.math.sin(2 * Math.PI * 220 * (i / 2) / rate)).toFloat() }
        val a = x.copyOfRange(0, x.size / 2); r.process(a, a.size / 2, 2, rate)
        r.size = 0.9f
        val b = x.copyOfRange(x.size / 2, x.size); r.process(b, b.size / 2, 2, rate)
        val y = a + b
        var maxStep = 0f
        for (i in 4 until y.size step 2) maxStep = maxOf(maxStep, abs(y[i] - y[i - 2]))
        assertTrue("step $maxStep", maxStep < 0.08f)
    }
}
