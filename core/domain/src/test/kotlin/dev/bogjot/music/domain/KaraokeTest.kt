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
    fun countsSyllables() {
        assertEquals(1, Karaoke.syllables("strengths"))
        assertEquals(2, Karaoke.syllables("believe"))
        assertEquals(1, Karaoke.syllables("love"))
        assertEquals(2, Karaoke.syllables("little"))
        assertEquals(1, Karaoke.syllables("the"))
        assertEquals(3, Karaoke.syllables("здравствуйте"))
        assertEquals(3, Karaoke.syllables("четыре,"))
        assertEquals(1, Karaoke.syllables("hmm"))
        assertEquals(0, Karaoke.syllables("—"))
    }

    @Test
    fun timeGoesBySyllablesNotLetters() {
        // «strengths» — 9 букв, но один слог: поётся не дольше короткого «go».
        val line = KaraokeLine(0, "go strengths away")
        val t = Karaoke.wordTimes(line, nextMs = 3_000)
        val go = t.ends[0] - t.starts[0]
        val strengths = t.ends[1] - t.starts[1]
        assertTrue(strengths <= go + 1)
    }

    @Test
    fun heldWordEndsWhereMarked() {
        // «now» тянут до 5 с, следующая строка — с 8 с.
        val line = KaraokeLine(0, "over now")
            .withMark(0, WordMark(startMs = 0))
            .withMark(1, WordMark(startMs = 1_000, endMs = 5_000))
        val t = Karaoke.wordTimes(line, nextMs = 8_000)
        assertEquals(1_000L, t.starts[1])
        assertEquals(5_000L, t.ends[1])
        assertEquals(0.5f, Karaoke.progress(t, 1, 3_000), 1e-4f)
        assertEquals(1f, Karaoke.progress(t, 1, 6_000), 0f)
    }

    @Test
    fun endOfWordStartsTheNextOneWhenItHasNoTime() {
        val line = KaraokeLine(0, "a b c").withMark(0, WordMark(endMs = 2_000))
        val t = Karaoke.wordTimes(line, nextMs = 6_000)
        assertEquals(2_000L, t.ends[0])
        assertEquals(2_000L, t.starts[1])
    }

    @Test
    fun wordEndCannotOverlapNextWord() {
        val line = KaraokeLine(0, "a b")
            .withMark(0, WordMark(endMs = 3_000))
            .withMark(1, WordMark(startMs = 1_000))
        val t = Karaoke.wordTimes(line, nextMs = 6_000)
        assertTrue(t.ends[0] <= t.starts[1])
    }

    private fun parts(word: String) = Syllables.split(word).map { word.substring(it) }

    @Test
    fun splitsSyllables() {
        assertEquals(listOf("come", "back"), parts("comeback"))
        assertEquals(listOf("lone", "ly"), parts("lonely"))
        assertEquals(listOf("some", "thing"), parts("something"))
        assertEquals(listOf("re", "mem", "ber"), parts("remember"))
        assertEquals(listOf("lit", "tle"), parts("little"))
        assertEquals(listOf("mon", "ster"), parts("monster"))
        assertEquals(listOf("sing", "er"), parts("singer"))
        assertEquals(listOf("ма", "ма"), parts("мама"))
        assertEquals(listOf("семь", "я"), parts("семья"))
        assertEquals(3, Syllables.count("together"))
        assertEquals(3, Syllables.count("forever"))
        assertEquals(3, Syllables.count("здравствуйте"))
        assertEquals(1, Syllables.count("comes"))
        assertEquals(1, Syllables.count("loved"))
        assertEquals(2, Syllables.count("places"))
        assertEquals(2, Syllables.count("wanted"))
        assertEquals(1, Syllables.count("you"))
        assertEquals(2, Syllables.count("beyond"))
        assertEquals(1, Syllables.count("can't"))
        assertEquals(1, Syllables.count("strife?"))
    }

    @Test
    fun heldSyllableFillsEvenlyOverItsTime() {
        // «back» тянут 2 секунды — он и закрашивается 2 секунды, равномерно (как в Apple Music).
        val line = KaraokeLine(0, "comeback").withKey(4, 1_000).withKey(8, 3_000)
        val timing = Karaoke.lineTiming(line, nextMs = 5_000)
        assertEquals(6f, timing.positionAt(2_000), 1e-3f)
        assertEquals(5f, timing.positionAt(1_500), 1e-3f)
        assertEquals(8f, timing.positionAt(3_000), 1e-4f)
        assertEquals(1_000L, timing.timeAt(4f))
    }

    @Test
    fun keysAtTheSamePlaceHoldTheFill() {
        // «come» допет в 1 с, «back» начинают в 2 с — между ними закраска стоит на месте.
        val line = KaraokeLine(0, "comeback").withKey(4, 1_000).withKey(4, 2_000)
        val timing = Karaoke.lineTiming(line, nextMs = 5_000)
        assertEquals(4f, timing.positionAt(1_000), 1e-4f)
        assertEquals(4f, timing.positionAt(1_500), 1e-4f)
        assertTrue(timing.positionAt(2_300) > 4f)
    }

    @Test
    fun fractionsFollowPosition() {
        val f = Karaoke.wordFractions("ab cd", 3.5f)
        assertEquals(1f, f[0], 0f)
        assertEquals(0.25f, f[1], 1e-4f)
    }

    @Test
    fun editingTextDropsLetterTimes() {
        val line = KaraokeLine(0, "one two").withKey(4, 500)
        assertEquals(1, line.withText("one two").keys.size)
        assertEquals(0, line.withText("one too").keys.size)
        assertEquals(0, line.withoutTiming(1).keys.size)
        assertTrue(line.hasKeysIn(1))
    }

    @Test
    fun fillSpeedAndShift() {
        val line = KaraokeLine(10_000, "one two three four")
        val t = Karaoke.lineTiming(line, 20_000)
        val end = t.endMs - 10_000
        // Вдвое медленнее: середина строки — вдвое позже, но не дальше следующей строки.
        val slow = t.adjusted(0.5f, 0, 20_000)
        assertEquals(10_000L + minOf(end * 2, 20_000 - 80 - 10_000), slow.endMs)
        assertTrue(slow.positionAt(10_000 + end / 2) < t.positionAt(10_000 + end / 2))
        // Быстрее — кончается раньше.
        assertTrue(t.adjusted(1.5f, 0, 20_000).endMs < t.endMs)
        // Сдвиг на 300 мс позже: всё то же, только позже.
        val later = t.adjusted(1f, 300, 20_000)
        assertEquals(t.positionAt(12_000), later.positionAt(12_300), 1e-3f)
        // Без изменений — тот же объект.
        assertTrue(t.adjusted(1f, 0, 20_000) === t)
        // Сильно медленнее при близкой следующей строке — укладывается до неё.
        val tight = Karaoke.lineTiming(KaraokeLine(0, "a b c d e f"), 2_000)
        assertTrue(tight.adjusted(0.5f, 0, 2_000).endMs <= 2_000 - 80)
    }

    @Test
    fun tempoFollowsTheSong() {
        fun song(msPerSyllable: Long) = (0 until 12).map { KaraokeLine(it * 8 * msPerSyllable, "one two three four") }
        // 5 слогов на строку... «one two three four» — 4 слога; промежуток 8×темп/4 слогов → темп×2
        val slow = Karaoke.songTempo(song(600))
        val fast = Karaoke.songTempo(song(150))
        assertTrue("slow=$slow fast=$fast", slow > fast * 2)
        assertEquals(320L, Karaoke.songTempo(listOf(KaraokeLine(0, "a b"), KaraokeLine(1_000, "c d"))))
        // Медленная песня закрашивается дольше быстрой, пока строка не кончится.
        val line = KaraokeLine(0, "one two three four five six")
        val s = Karaoke.autoDurationMs(line.text, 0, 12_000, tempoMs = 700)
        val f = Karaoke.autoDurationMs(line.text, 0, 12_000, tempoMs = 250)
        assertTrue(s > f)
        assertTrue(s <= (12_000 * 0.95).toLong())
    }

    @Test
    fun lineWithoutTimeHasNoStarts() {
        assertEquals(0, Karaoke.wordStarts(KaraokeLine(null, "a b"), 1_000).size)
    }
}
