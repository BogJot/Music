package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class SpectrumTest {

    private fun sine(hz: Double, seconds: Double, rate: Int, amplitude: Double = 0.5): FloatArray =
        FloatArray((rate * seconds).toInt()) { i -> (amplitude * sin(2 * PI * hz * i / rate)).toFloat() }

    @Test
    fun fftFindsTheFrequency() {
        val n = 1024
        val re = FloatArray(n) { i -> sin(2 * PI * 64 * i / n).toFloat() }
        val im = FloatArray(n)
        Fft.transform(re, im)
        val mags = FloatArray(n / 2) { k -> sqrt(re[k] * re[k] + im[k] * im[k]) }
        assertEquals(64, mags.indices.maxBy { mags[it] })
        assertEquals(n / 2f, mags[64], 1f)
    }

    @Test
    fun frameCountMatchesDuration() {
        val a = SpectrumAnalyzer(sampleRate = 44_100, fps = 30, bars = 40)
        val s = sine(440.0, 2.5, 44_100)
        // Подаём кусками, как декодер.
        var i = 0
        while (i < s.size) {
            val n = minOf(4096, s.size - i)
            a.push(s.copyOfRange(i, i + n))
            i += n
        }
        val frames = a.finish()
        assertEquals(75, frames.size)
        assertTrue(frames.all { it.size == 40 && it.all { v -> v in 0f..1f } })
    }

    @Test
    fun loudestBarFollowsThePitch() {
        val rate = 48_000
        fun loudestBar(hz: Double): Int {
            val a = SpectrumAnalyzer(rate, fps = 30, bars = 40)
            a.push(sine(hz, 1.0, rate))
            val mid = a.finish()[15]
            return mid.indices.maxBy { mid[it] }
        }
        val low = loudestBar(100.0)
        val mid = loudestBar(1_000.0)
        val high = loudestBar(8_000.0)
        assertTrue("$low < $mid < $high", low < mid && mid < high)
    }

    @Test
    fun silenceIsFlatAndLoudPartIsTall() {
        val rate = 44_100
        val a = SpectrumAnalyzer(rate, fps = 30, bars = 32)
        a.push(FloatArray(rate)) // секунда тишины
        val noise = java.util.Random(1)
        a.push(FloatArray(rate) { (noise.nextGaussian() * 0.3).toFloat() }) // секунда шума
        val frames = a.finish()
        assertEquals(60, frames.size)
        assertTrue(frames[10].all { abs(it) < 0.01f })
        assertTrue(frames[50].average() > 0.5)
    }
}
