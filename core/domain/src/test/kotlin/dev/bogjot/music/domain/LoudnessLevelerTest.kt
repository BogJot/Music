package dev.bogjot.music.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class LoudnessLevelerTest {

    private fun sine(amplitude: Double, seconds: Int, rate: Int = 44100): FloatArray =
        FloatArray(rate * seconds * 2) { i -> (amplitude * sin(2 * PI * 440 * (i / 2) / rate)).toFloat() }

    private fun rmsDb(s: FloatArray, from: Int): Double {
        var sum = 0.0
        for (i in from until s.size) sum += s[i] * s[i].toDouble()
        return 10 * log10(sum / (s.size - from))
    }

    @Test
    fun quietGetsLouderAndLoudGetsQuieter() {
        val quiet = sine(0.03, 10) // около −33 дБ
        LoudnessLeveler().process(quiet, quiet.size / 2, 2, 44100)
        val loud = sine(0.9, 10) // около −4 дБ
        LoudnessLeveler().process(loud, loud.size / 2, 2, 44100)
        val q = rmsDb(quiet, quiet.size / 2)
        val l = rmsDb(loud, loud.size / 2)
        assertTrue("тихий стал громче: $q", q > -33.0 + 6)
        assertTrue("громкий стал тише: $l", l < -4.0 - 6)
        assertTrue("разница сократилась: ${l - q}", abs(l - q) < 15)
    }

    @Test
    fun neverClipsAndSilenceStaysSilent() {
        val s = sine(1.0, 3)
        LoudnessLeveler(targetDb = 0.0, maxBoostDb = 8.0).process(s, s.size / 2, 2, 44100)
        assertTrue(s.all { abs(it) <= 1f })
        val silence = FloatArray(44100 * 2)
        LoudnessLeveler().process(silence, 44100, 2, 44100)
        assertTrue(silence.all { it == 0f })
    }

    @Test
    fun disabledPassesThrough() {
        val s = sine(0.03, 2)
        val copy = s.copyOf()
        LoudnessLeveler().apply { enabled = false }.process(s, s.size / 2, 2, 44100)
        val diff = sqrt(s.indices.sumOf { ((s[it] - copy[it]) * (s[it] - copy[it])).toDouble() })
        assertTrue("diff=$diff", diff < 1e-3)
    }
}
