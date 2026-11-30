package dev.bogjot.music.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

class VoiceAlignmentTest {
    private val v = VoiceAlignment.VOCAB_SIZE

    /** «Выходы модели», где в каждом кадре уверенно звучит один знак ([script] — знак на кадр). */
    private fun logits(script: IntArray): FloatArray {
        val out = FloatArray(script.size * v) { -5f }
        script.forEachIndexed { t, id -> out[t * v + id] = 5f }
        return out
    }

    @Test
    fun tokensSkipNonEnglishAndKeepPositions() {
        val t = VoiceAlignment.tokens("Hi, мир it's")
        // H I | I T ' S  («мир» пропущено, запятая — не буква)
        assertArrayEquals(intArrayOf(11, 10, 4, 10, 6, 27, 12), t.ids)
        assertArrayEquals(intArrayOf(0, 1, -1, 8, 9, 10, 11), t.positions)
        assertArrayEquals(intArrayOf(0, 0, -1, 2, 2, 2, 2), t.words)
        assertEquals(0, VoiceAlignment.tokens("мир 2024").size)
    }

    @Test
    fun alignsLettersWhereTheyAreHeard() {
        // «go»: пусто, G, пусто, O O O O (протяжно), пусто.
        val g = 21
        val o = 8
        val b = VoiceAlignment.BLANK
        val script = intArrayOf(b, b, g, b, o, o, o, o, b)
        val spans = VoiceAlignment.align(VoiceAlignment.logSoftmax(logits(script), script.size), script.size, intArrayOf(g, o))
        assertNotNull(spans)
        assertEquals(2, spans!![0].first)
        assertEquals(4, spans[1].first)
        assertEquals(7, spans[1].last)
        assertTrue(spans[1].peak > 0.9f)
    }

    @Test
    fun doubleLetterNeedsAGapAndShortAudioFails() {
        val l = 15
        val b = VoiceAlignment.BLANK
        val ok = intArrayOf(l, b, l)
        assertNotNull(VoiceAlignment.align(VoiceAlignment.logSoftmax(logits(ok), 3), 3, intArrayOf(l, l)))
        // Два одинаковых знака в одном кадре не уложить.
        assertNull(VoiceAlignment.align(VoiceAlignment.logSoftmax(logits(intArrayOf(l)), 1), 1, intArrayOf(l, l)))
    }

    @Test
    fun lineGetsLetterAndWordEndKeys() {
        // «a go»: A в кадре 1, разделитель в 3, G в 5, O в 6–9.
        val a = 7
        val g = 21
        val o = 8
        val b = VoiceAlignment.BLANK
        val w = VoiceAlignment.WORD
        val script = intArrayOf(b, a, b, w, b, g, o, o, o, o, b)
        val result = VoiceAlignment.alignLine("a go", logits(script), script.size, windowStartMs = 1_000)
        assertNotNull(result)
        val keys = result!!.keys
        assertTrue(TimeKey(0, 1_020) in keys) // «a»
        assertTrue(TimeKey(1, 1_040) in keys) // конец слова «a»
        assertTrue(TimeKey(2, 1_100) in keys) // «g»
        assertTrue(TimeKey(3, 1_120) in keys) // «o»
        assertTrue(result.confidence > 0.9f)
        // По этим отметкам закраска на «o» идёт медленно — до конца строки.
        val timing = Karaoke.lineTiming(KaraokeLine(1_000, "a go", keys = keys), nextMs = 3_000)
        assertTrue(timing.positionAt(1_150) in 3f..4f)
    }

    @Test
    fun logSoftmaxSumsToOne() {
        val lp = VoiceAlignment.logSoftmax(FloatArray(v) { it.toFloat() / 3f }, 1)
        val sum = lp.sumOf { kotlin.math.exp(it.toDouble()) }
        assertEquals(1.0, sum, 1e-5)
        assertTrue(lp.all { it <= 0f && it > ln(1e-12).toFloat() - 20 })
    }
}
