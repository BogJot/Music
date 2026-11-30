package dev.bogjot.music.domain

import dev.bogjot.music.domain.VoiceAlignment.Vocabulary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongAlignmentTest {
    private val vocab = Vocabulary.LIBRISPEECH
    private val v = vocab.size

    /** Звук длиной [frames] кадров, где в указанные кадры уверенно звучат указанные буквы. */
    private fun song(frames: Int, vararg heard: Pair<Int, Char>): FloatArray {
        val out = FloatArray(frames * v) { -5f }
        for (t in 0 until frames) out[t * v + vocab.blank] = 5f
        for ((t, c) in heard) {
            out[t * v + vocab.blank] = -5f
            out[t * v + vocab.id(c)!!] = 5f
        }
        return out
    }

    /** Слово [word] начиная с кадра [at]: буква — кадр, пусто — кадр; затем разделитель слов. */
    private fun word(at: Int, word: String): List<Pair<Int, Char>> =
        word.mapIndexed { i, c -> (at + i * 2) to c }

    @Test
    fun lettersAndWordEndsOfALine() {
        // «a go»: A в кадре 51, G в 55, O в 56–59 (тянут). Звук начинается в 0 мс песни.
        val heard = listOf(51 to 'A', 55 to 'G') + (56..59).map { it to 'O' }
        val logits = song(200, *heard.toTypedArray()).also { l ->
            for (t in 56..59) { l[t * v + vocab.blank] = -5f; l[t * v + vocab.id('O')!!] = 5f }
            l[53 * v + vocab.blank] = -5f; l[53 * v + vocab.wordSeparator] = 5f
        }
        val result = SongAlignment.align(logits, 200, vocab, 0, listOf(SongAlignment.Line("a go", 1_000)))
        val keys = result.single().keys
        assertNotNull(keys)
        assertTrue(TimeKey(0, 1_020) in keys!!) // «a»
        assertTrue(TimeKey(1, 1_040) in keys) // конец «a»
        assertTrue(TimeKey(2, 1_100) in keys) // «g»
        assertTrue(TimeKey(3, 1_120) in keys) // «o»
        // Строка становится текущей чуть раньше первого слова.
        assertEquals(1_020 - SongAlignment.LEAD_MS, result.single().timeMs)
        assertTrue(result.single().confidence > 0.9f)
    }

    @Test
    fun wholeTextShiftedBySecondsIsFound() {
        // Две строки поют в 6,0 и 12,0 с, а в тексте у них 1,0 и 7,0 с — сдвиг на 5 с (другое вступление).
        val heard = word(300, "HELLO") + word(600, "WORLD")
        val logits = song(900, *heard.toTypedArray())
        val result = SongAlignment.align(
            logits, 900, vocab, 0,
            listOf(SongAlignment.Line("hello", 1_000), SongAlignment.Line("world", 7_000)),
        )
        assertEquals(6_000L, result[0].keys!!.first().ms)
        assertEquals(12_000L, result[1].keys!!.first().ms)
        assertEquals(12_000 - SongAlignment.LEAD_MS, result[1].timeMs)
    }

    @Test
    fun unclearLineIsLeftAloneButShifted() {
        // Первую строку слышно (с опозданием на 2 с против текста), вторую — нет (одна музыка).
        val heard = word(150, "HELLO")
        val logits = song(900, *heard.toTypedArray())
        val result = SongAlignment.align(
            logits, 900, vocab, 0,
            listOf(SongAlignment.Line("hello", 1_000), SongAlignment.Line("quiet words", 9_000)),
        )
        assertNotNull(result[0].keys)
        assertNull(result[1].keys)
        // Неразобранная строка сдвинута, как разобранная (+2 с).
        assertEquals(11_000L, result[1].timeMs)
    }

    @Test
    fun noEnglishMeansNoChanges() {
        val result = SongAlignment.align(song(100), 100, vocab, 0, listOf(SongAlignment.Line("привет", 500)))
        assertNull(result.single().keys)
        assertEquals(500L, result.single().timeMs)
    }
}
