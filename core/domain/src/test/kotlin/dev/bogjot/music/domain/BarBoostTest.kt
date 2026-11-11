package dev.bogjot.music.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarBoostTest {

    private val levels = floatArrayOf(0.3f, 0.25f, 0.35f, 0.95f, 0.9f, 0.3f, 0.2f, 0.28f)

    @Test
    fun normalStrengthChangesNothing() {
        val out = BarBoost.heights(levels, gains = null, strength = 1f, reach = 1.4f)
        assertArrayEquals(levels, out, 0f)
    }

    @Test
    fun dominantBarsJumpUpToTheLineOthersStay() {
        val reach = 1.35f
        val out = BarBoost.heights(levels, gains = null, strength = 3f, reach = reach)
        // Самые громкие — почти до линии, но не выше.
        assertTrue("громкая ${out[3]}", out[3] > 1.25f && out[3] <= reach)
        assertTrue("громкая ${out[4]}", out[4] > 1.2f && out[4] <= reach)
        // Тихие почти как были.
        for (i in listOf(0, 1, 2, 5, 6, 7)) assertTrue("тихая $i: ${out[i]}", out[i] < levels[i] * 1.35f)
        assertTrue(out.all { it <= reach })
    }

    @Test
    fun weakerStrengthMakesBarsLower() {
        val out = BarBoost.heights(levels, gains = null, strength = 0.5f, reach = 1.4f)
        for (i in levels.indices) assertEquals(levels[i] * 0.5f, out[i], 1e-6f)
    }

    @Test
    fun boostedFrequencyJumpsWhenItDominates() {
        // Бас (полоски 3 и 4) на 200 %, общая сила обычная.
        val gains = floatArrayOf(1f, 1f, 1f, 2f, 2f, 1f, 1f, 1f)
        val reach = 1.3f
        val out = BarBoost.heights(levels, gains, strength = 1f, reach = reach)
        assertTrue("бас ${out[3]}", out[3] > 1.15f && out[3] <= reach)
        // Остальные — как обычно.
        assertEquals(levels[0], out[0], 1e-6f)
        assertEquals(levels[6], out[6], 1e-6f)
        // Если бас тихий — он не «доминирует» и не улетает.
        val quietBass = floatArrayOf(0.6f, 0.6f, 0.6f, 0.2f, 0.2f, 0.6f, 0.6f, 0.6f)
        val calm = BarBoost.heights(quietBass, gains, strength = 1f, reach = reach)
        assertTrue("тихий бас ${calm[3]}", calm[3] < 0.5f)
    }

    @Test
    fun withoutRoomBarsStopAtTheTop() {
        val out = BarBoost.heights(levels, gains = null, strength = 4f, reach = 1f)
        assertTrue(out.all { it <= 1f })
        assertEquals(1f, out[3], 1e-6f)
    }
}
