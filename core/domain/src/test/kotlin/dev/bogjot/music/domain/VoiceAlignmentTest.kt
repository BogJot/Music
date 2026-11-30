package dev.bogjot.music.domain

import dev.bogjot.music.domain.VoiceAlignment.Vocabulary
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAlignmentTest {
    private val vocab = Vocabulary.LIBRISPEECH
    private val v = vocab.size

    /** «Выходы модели», где в каждом кадре уверенно звучит один знак ([script] — знак на кадр). */
    private fun logits(script: IntArray, size: Int = v): FloatArray {
        val out = FloatArray(script.size * size) { -5f }
        script.forEachIndexed { t, id -> out[t * size + id] = 5f }
        return out
    }

    private fun lp(script: IntArray) = VoiceAlignment.logSoftmax(logits(script), script.size, v)

    @Test
    fun tokensSkipNonEnglishAndKeepPositions() {
        val t = VoiceAlignment.tokens("Hi, мир it's", vocab)
        // H I | I T ' S  («мир» пропущено, запятая — не буква)
        assertArrayEquals(intArrayOf(11, 10, 4, 10, 6, 27, 12), t.ids)
        assertArrayEquals(intArrayOf(0, 1, -1, 8, 9, 10, 11), t.positions)
        assertArrayEquals(intArrayOf(0, 0, -1, 2, 2, 2, 2), t.words)
        assertEquals(0, VoiceAlignment.tokens("мир 2024", vocab).size)
    }

    @Test
    fun xlsrVocabularyUsesItsOwnNumbers() {
        val x = Vocabulary.XLSR_ENGLISH
        assertEquals(7, x.id('a'))
        assertEquals(32, x.id('Z'))
        assertEquals(5, x.id('’'))
        assertNull(x.id('ж'))
        assertArrayEquals(intArrayOf(14, 15, 4, 7, 10), VoiceAlignment.tokens("hi ad", x).ids)
    }

    @Test
    fun alignsLettersWhereTheyAreHeard() {
        // «go»: пусто, G, пусто, O O O O (протяжно), пусто.
        val g = 21
        val o = 8
        val b = vocab.blank
        val script = intArrayOf(b, b, g, b, o, o, o, o, b)
        val spans = VoiceAlignment.align(lp(script), script.size, intArrayOf(g, o), v)
        assertNotNull(spans)
        assertEquals(2, spans!![0].first)
        assertEquals(4, spans[1].first)
        assertEquals(7, spans[1].last)
        assertTrue(spans[1].peak > 0.9f)
    }

    @Test
    fun doubleLetterNeedsAGapAndShortAudioFails() {
        val l = 15
        val b = vocab.blank
        assertNotNull(VoiceAlignment.align(lp(intArrayOf(l, b, l)), 3, intArrayOf(l, l), v))
        // Два одинаковых знака в одном кадре не уложить.
        assertNull(VoiceAlignment.align(lp(intArrayOf(l)), 1, intArrayOf(l, l), v))
    }

    @Test
    fun windowsKeepLettersInPlace() {
        // Буква A звучит дважды: громче в кадре 2, тише в кадре 10. Без окна берётся громкая, а если
        // ей разрешены только кадры 6–12 — вторая.
        val a = 7
        val b = vocab.blank
        val script = IntArray(14) { b }.also { it[2] = a; it[10] = a }
        val raw = logits(script).also { it[2 * v + a] = 8f }
        val probs = VoiceAlignment.logSoftmax(raw, script.size, v)
        val free = VoiceAlignment.align(probs, script.size, intArrayOf(a), v)!!
        assertEquals(2, free[0].first)
        val boxed = VoiceAlignment.align(probs, script.size, intArrayOf(a), v, lo = intArrayOf(6), hi = intArrayOf(12))!!
        assertEquals(10, boxed[0].first)
    }

    @Test
    fun logSoftmaxSumsToOne() {
        val lp = VoiceAlignment.logSoftmax(FloatArray(v) { it.toFloat() / 3f }, 1, v)
        val sum = lp.sumOf { kotlin.math.exp(it.toDouble()) }
        assertEquals(1.0, sum, 1e-5)
        assertTrue(lp.all { it <= 0f })
    }
}
