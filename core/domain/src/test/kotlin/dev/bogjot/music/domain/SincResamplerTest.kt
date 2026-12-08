package dev.bogjot.music.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SincResamplerTest {
    private val rate = 44_100

    private fun resample(ratio: Double, hz: Double, seconds: Double = 1.0): FloatArray {
        val n = (rate * seconds).toInt()
        val x = FloatArray(n * 2) { i -> (0.5 * sin(2 * PI * hz * (i / 2) / rate)).toFloat() }
        val r = SincResampler(2, ratio)
        val out = ArrayList<Float>()
        var f = 0
        while (f < n) {
            val k = minOf(1000, n - f)
            val c = r.process(x.copyOfRange(f * 2, (f + k) * 2), k)
            for (i in 0 until c * 2) out.add(r.output[i])
            f += k
        }
        val c = r.drain()
        for (i in 0 until c * 2) out.add(r.output[i])
        return out.toFloatArray()
    }

    private fun crossings(y: FloatArray): Int {
        var n = 0
        for (i in 2 until y.size step 2) if ((y[i - 2] < 0) != (y[i] < 0)) n++
        return n
    }

    @Test
    fun fasterIsShorterAndHigher() {
        val y = resample(1.25, 1_000.0)
        val frames = y.size / 2
        assertTrue("frames $frames", abs(frames - rate / 1.25) < 30)
        // 1 кГц → 1,25 кГц: переходов через ноль ≈ 2·1250·длительность.
        val hz = crossings(y) / 2.0 / (frames.toDouble() / rate)
        assertTrue("hz $hz", abs(hz - 1_250) < 5)
        val mid = y.copyOfRange(y.size / 4, y.size * 3 / 4)
        val peak = mid.maxOf { abs(it) }
        assertTrue("peak $peak", abs(peak - 0.5) < 0.005)
    }

    @Test
    fun slowerIsLongerAndLower() {
        val y = resample(0.8, 1_000.0)
        val frames = y.size / 2
        assertTrue("frames $frames", abs(frames - rate / 0.8) < 30)
        val hz = crossings(y) / 2.0 / (frames.toDouble() / rate)
        assertTrue("hz $hz", abs(hz - 800) < 5)
        // Первый отсчёт на месте: без сдвига во времени.
        val y0 = resample(0.8, 1_000.0, 0.1)
        assertTrue(abs(y0[0]) < 0.01f && abs(y0[2] - (0.5 * sin(2 * PI * 1000 * 0.8 / rate)).toFloat()) < 0.01f)
    }

    @Test
    fun speedUpDoesNotFoldHighNotesIntoAudibleNoise() {
        // 18 кГц ×1,5 = 27 кГц — выше половины частоты; правильно — убрать, а не «завернуть» в 17 кГц.
        val y = resample(1.5, 18_000.0)
        val mid = y.copyOfRange(y.size / 4, y.size * 3 / 4)
        val rms = sqrt(mid.sumOf { it.toDouble() * it } / mid.size)
        assertTrue("rms $rms", rms < 0.003)
    }
}
