package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class MdxSeparatorTest {
    /** «Нейросеть», которая возвращает спектр как есть: голос = весь звук (до ≈ 8,8 кГц). */
    private val identity = MdxSeparator { input -> input.copyOf() }

    @Test
    fun passThroughGivesBackTheSoundAcrossChunks() {
        val rate = MdxSeparator.SAMPLE_RATE
        // 14 с — три куска с лишним: проверяются стыки.
        val n = 14 * rate
        val left = FloatArray(n) { (0.3 * sin(2 * PI * 440.0 * it / rate) + 0.1 * sin(2 * PI * 2_500.0 * it / rate)).toFloat() }
        val right = FloatArray(n) { (0.3 * sin(2 * PI * 660.0 * it / rate)).toFloat() }
        val out = identity.separate(left, right)
        assertEquals(n, out.size)
        var worst = 0f
        // Края песни не считаем: там звук обрывается, а срез частот выше ≈ 8,8 кГц даёт рябь у обрыва.
        for (i in 300 until n - 300) worst = maxOf(worst, abs(out[i] - (left[i] + right[i]) / 2))
        assertTrue("worst=$worst", worst < 1e-3f)
    }

    @Test
    fun silenceNetworkGivesSilence() {
        val zero = MdxSeparator { input -> FloatArray(input.size) }
        val x = FloatArray(3 * MdxSeparator.SAMPLE_RATE) { sin(it * 0.05).toFloat() }
        val out = zero.separate(x, x)
        assertTrue(out.all { it == 0f })
    }

    @Test
    fun shortSoundWorks() {
        val x = FloatArray(1_000) { sin(it * 0.1).toFloat() * 0.5f }
        val out = identity.separate(x, x)
        assertEquals(x.size, out.size)
        var worst = 0f
        for (i in 300 until x.size - 300) worst = maxOf(worst, abs(out[i] - x[i]))
        assertTrue("worst=$worst", worst < 1e-3f)
    }
}
