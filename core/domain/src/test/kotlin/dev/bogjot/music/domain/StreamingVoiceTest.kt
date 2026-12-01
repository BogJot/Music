package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class StreamingVoiceTest {
    /** «Нейросети»: голос = весь звук, остальное = тишина — маска 1, звук проходит как есть (до 11 кГц). */
    private val passThrough = VocalSeparator(
        vocals = VocalSeparator.Network { input, _ -> input.copyOf() },
        accompaniment = VocalSeparator.Network { input, _ -> FloatArray(input.size) },
    )

    private fun tone(hz: Double, rate: Int, seconds: Double) =
        FloatArray((rate * seconds).toInt()) { (0.4 * sin(2 * PI * hz * it / rate)).toFloat() }

    @Test
    fun separatorKeepsAToneThatPassesTheMask() {
        val x = tone(1_000.0, 44_100, 3.0)
        val out = passThrough.separate(x, x)
        assertEquals(x.size, out.size)
        var worst = 0f
        for (i in 4_096 until x.size - 4_096) worst = maxOf(worst, abs(out[i] - x[i]))
        assertTrue("worst=$worst", worst < 0.01f)
    }

    @Test
    fun streamingInOddPiecesGivesOneContinuousSound() {
        val rate = 48_000
        val seconds = 7.5
        val x = tone(800.0, rate, seconds)
        // Короткие блоки (3 с, запас 0,5 с), чтобы стыки были: 7,5 с — три блока.
        val stream = StreamingVoice(passThrough, rate, blockMs = 3_000, overlapMs = 500)
        var pos = 0
        val sizes = intArrayOf(1152, 480, 4096, 977)
        var k = 0
        while (pos < x.size) {
            val n = minOf(sizes[k++ % sizes.size], x.size - pos)
            stream.add(x.copyOfRange(pos, pos + n), x.copyOfRange(pos, pos + n), n)
            pos += n
        }
        val r = stream.finish()
        val expected = (seconds * StreamingVoice.RATE).toInt()
        assertTrue("length ${r.voice.size} vs $expected", abs(r.voice.size - expected) <= 2)
        assertEquals(r.voice.size, r.mix.size)
        // Голос и исходный звук — один и тот же тон; на стыках нет скачков.
        var worstDiff = 0f
        var worstJump = 0f
        for (i in 400 until r.voice.size - 400) {
            worstDiff = maxOf(worstDiff, abs(r.voice[i] - r.mix[i]))
            worstJump = maxOf(worstJump, abs(r.voice[i] - r.voice[i - 1]))
        }
        assertTrue("voice vs mix $worstDiff", worstDiff < 0.03f)
        // Тон 800 Гц при 16 кГц: самый большой шаг между соседними отсчётами ≈ 0,4 × 2π × 800 / 16000 ≈ 0,126.
        assertTrue("jump $worstJump", worstJump < 0.2f)
    }

    @Test
    fun shortSoundIsOneBlock() {
        val x = tone(500.0, 44_100, 1.0)
        val stream = StreamingVoice(passThrough, 44_100)
        stream.add(x, x, x.size)
        val r = stream.finish()
        assertTrue(abs(r.voice.size - 16_000) <= 2)
        assertEquals(r.voice.size, r.mix.size)
    }

    @Test
    fun withoutSeparatorOnlyTheSoundIsResampled() {
        val x = tone(700.0, 48_000, 5.0)
        val stream = StreamingVoice(null, 48_000, blockMs = 2_000, overlapMs = 500)
        stream.add(x, x, x.size)
        val r = stream.finish()
        assertEquals(0, r.voice.size)
        assertTrue(abs(r.mix.size - 80_000) <= 2)
        val ref = Resampler.resample(x, 48_000, 16_000)
        var worst = 0f
        for (i in 400 until r.mix.size - 400) worst = maxOf(worst, abs(r.mix[i] - ref[i]))
        assertTrue("worst $worst", worst < 0.01f)
    }
}
