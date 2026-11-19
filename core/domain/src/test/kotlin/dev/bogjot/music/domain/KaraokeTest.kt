package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeTest {

    @Test
    fun splitsWords() {
        assertEquals(listOf(0..2, 4..8, 11..14), Karaoke.words("Все хотят  жить"))
        assertEquals(emptyList<IntRange>(), Karaoke.words("   "))
        assertEquals(listOf(1..2), Karaoke.words(" ой "))
    }

    @Test
    fun autoTimesGrowAndFinishBeforeNextLine() {
        val line = KaraokeLine(10_000, "раз два три четыре")
        val starts = Karaoke.wordStarts(line, nextMs = 14_000)
        assertEquals(5, starts.size)
        assertEquals(10_000L, starts[0])
        for (i in 1 until starts.size) assertTrue(starts[i] > starts[i - 1])
        assertTrue(starts.last() <= 14_000)
        // Длинное слово закрашивается дольше короткого.
        assertTrue(starts[4] - starts[3] > starts[1] - starts[0])
    }

    @Test
    fun longPauseDoesNotStretchFill() {
        val line = KaraokeLine(0, "да")
        val starts = Karaoke.wordStarts(line, nextMs = 60_000)
        assertTrue(starts.last() < 2_000)
    }

    @Test
    fun markedWordIsAnAnchor() {
        val line = KaraokeLine(0, "a b c d").withMark(2, WordMark(startMs = 3_000))
        val starts = Karaoke.wordStarts(line, nextMs = 5_000)
        assertEquals(3_000L, starts[2])
        assertTrue(starts[1] in 1..2_999)
        assertTrue(starts[3] in 3_001..5_000)
        assertTrue(starts[4] <= 5_000)
    }

    @Test
    fun anchorsOutOfOrderDoNotGoBackwards() {
        val line = KaraokeLine(1_000, "a b c")
            .withMark(1, WordMark(startMs = 4_000))
            .withMark(2, WordMark(startMs = 2_000))
        val starts = Karaoke.wordStarts(line, nextMs = 6_000)
        for (i in 1 until starts.size) assertTrue(starts[i] >= starts[i - 1])
    }

    @Test
    fun progressGoesFromZeroToOne() {
        val starts = longArrayOf(0, 1_000, 2_000)
        assertEquals(0f, Karaoke.progress(starts, 0, -5), 0f)
        assertEquals(0.5f, Karaoke.progress(starts, 0, 500), 1e-4f)
        assertEquals(1f, Karaoke.progress(starts, 0, 1_500), 0f)
        assertEquals(0.25f, Karaoke.progress(starts, 1, 1_250), 1e-4f)
        assertEquals(0f, Karaoke.progress(starts, 5, 1_250), 0f)
    }

    @Test
    fun editingTextKeepsMarksOfExistingWords() {
        val line = KaraokeLine(0, "one two three")
            .withMark(0, WordMark(color = 1))
            .withMark(2, WordMark(color = 2))
        val edited = line.withText("one two")
        assertEquals(setOf(0), edited.marks.keys)
        assertEquals(line, line.withMark(1, WordMark()))
    }

    @Test
    fun lineWithoutTimeHasNoStarts() {
        assertEquals(0, Karaoke.wordStarts(KaraokeLine(null, "a b"), 1_000).size)
    }
}
