package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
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
        val result = a.finish()
        assertEquals(75, result.bars.size)
        assertEquals(75, result.bass.size)
        assertTrue(result.bars.all { it.size == 40 && it.all { v -> v in 0f..1f } })
        assertTrue(result.bass.all { it in 0f..1f })
    }

    @Test
    fun loudestBarFollowsThePitch() {
        val rate = 48_000
        fun loudestBar(hz: Double): Int {
            val a = SpectrumAnalyzer(rate, fps = 30, bars = 40)
            a.push(sine(hz, 1.0, rate))
            val mid = a.finish().bars[15]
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
        val frames = a.finish().bars
        assertEquals(60, frames.size)
        assertTrue(frames[10].all { abs(it) < 0.01f })
        assertTrue(frames[50].average() > 0.5)
    }

    /** Бочка раз в полсекунды поверх ровного аккорда. */
    private fun beat(rate: Int, seconds: Int): FloatArray = FloatArray(rate * seconds) { i ->
        val t = i.toDouble() / rate
        (0.7 * exp(-(t % 0.5) * 14) * sin(2 * PI * 60 * t) + 0.12 * sin(2 * PI * 440 * t)).toFloat()
    }

    @Test
    fun bassPulsesOnEveryKickAndFadesBetween() {
        val rate = 44_100
        val fps = 60
        val a = SpectrumAnalyzer(rate, fps, bars = 48, mirrored = true)
        a.push(beat(rate, 4))
        val bass = a.finish().bass
        // Со второй секунды: на каждом ударе высоко, перед следующим — низко.
        for (kick in 4..6) {
            val start = kick * fps / 2
            val peak = (start until start + fps / 4).maxOf { bass[it] }
            val before = bass[start - 2]
            assertTrue("удар $kick: пик $peak", peak > 0.6f)
            assertTrue("удар $kick: перед ним $before", before < peak * 0.5f)
        }
        // Плавно: без скачков больше чем на треть за кадр.
        assertTrue((1 until bass.size).all { abs(bass[it] - bass[it - 1]) < 0.4f })
    }

    @Test
    fun mirroredBarsAreSymmetricAndKickLiftsTheCentre() {
        val rate = 44_100
        val fps = 60
        val a = SpectrumAnalyzer(rate, fps, bars = 48, mirrored = true)
        a.push(beat(rate, 4))
        val result = a.finish()
        val frame = (0 until result.bass.size).maxBy { result.bass[it] }
        val bars = result.bars[frame]
        for (i in 0 until 24) assertEquals(bars[23 - i], bars[24 + i], 1e-6f)
        // Басы — в середине: на ударе середина выше краёв.
        assertTrue(bars[23] > bars[0] + 0.3f)
        // Между ударами середина опускается.
        val quiet = result.bars[frame + fps / 2 - 4]
        assertTrue(quiet[23] < bars[23] * 0.6f)
    }

    @Test
    fun silenceHasNoBass() {
        val a = SpectrumAnalyzer(44_100, 30, 16)
        a.push(FloatArray(44_100))
        assertTrue(a.finish().bass.all { it == 0f })
    }
}
