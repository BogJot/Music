package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class ResamplerTest {
    private fun tone(hz: Double, rate: Int, seconds: Double) =
        FloatArray((rate * seconds).toInt()) { sin(2 * PI * hz * it / rate).toFloat() * 0.5f }

    private fun rms(x: FloatArray, from: Int, to: Int): Double {
        var s = 0.0
        for (i in from until to) s += x[i] * x[i]
        return sqrt(s / (to - from))
    }

    @Test
    fun keepsSpeechFrequenciesAndLength() {
        val out = Resampler.resample(tone(1_000.0, 44_100, 1.0), 44_100, 16_000)
        assertEquals(16_000, out.size)
        // Тон 1 кГц остаётся той же громкости.
        assertEquals(0.5 / sqrt(2.0), rms(out, 1_000, 15_000), 0.01)
        // И той же частоты: сверяем с тоном, посчитанным сразу в 16 кГц.
        val direct = tone(1_000.0, 16_000, 1.0)
        var diff = 0.0
        for (i in 1_000 until 15_000) diff = maxOf(diff, kotlin.math.abs((out[i] - direct[i]).toDouble()))
        assertTrue("diff=$diff", diff < 0.02)
    }

    @Test
    fun removesTonesAboveTheNewLimit() {
        // 12 кГц не помещается в 16 кГц (предел — 8 кГц): должен почти исчезнуть, а не стать призвуком.
        val out = Resampler.resample(tone(12_000.0, 48_000, 0.5), 48_000, 16_000)
        assertTrue(rms(out, 500, out.size - 500) < 0.02)
    }

    @Test
    fun sameRateIsACopy() {
        val x = floatArrayOf(1f, 2f, 3f)
        assertEquals(x.toList(), Resampler.resample(x, 16_000, 16_000).toList())
    }
}

