package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodIndexTest {

    private val index = MoodIndex(
        videoIds = mapOf(MoodCategory.FOCUS to setOf("vid1")),
        artists = mapOf(
            MoodCategory.WORKOUT to mapOf("deftones" to 6, "taylor swift" to 2),
            MoodCategory.PARTY to mapOf("taylor swift" to 3),
            MoodCategory.SAD to mapOf("taylor swift" to 3, "deftones" to 1),
            MoodCategory.FOCUS to mapOf("ludovico einaudi" to 1),
        ),
        builtAt = 42,
    )

    @Test
    fun classifiesByArtistAndSong() {
        assertEquals(setOf(MoodCategory.WORKOUT), index.classify(null, "Deftones"))
        // Встречается в нескольких настроениях — попадает во все заметные.
        assertEquals(setOf(MoodCategory.WORKOUT, MoodCategory.PARTY, MoodCategory.SAD), index.classify(null, "Taylor Swift"))
        // Одного упоминания исполнителя мало, но сама песня есть в подборке.
        assertEquals(setOf(MoodCategory.FOCUS), index.classify("vid1", "Ludovico Einaudi"))
        assertTrue(index.classify(null, "Ludovico Einaudi").isEmpty())
        assertTrue(index.classify(null, "Неизвестный").isEmpty())
        // Соавторы тоже считаются.
        assertEquals(setOf(MoodCategory.WORKOUT), index.classify(null, "Someone feat. Deftones"))
    }

    @Test
    fun roundTrip() {
        val copy = MoodIndex.deserialize(index.serialize())!!
        assertEquals(42L, copy.builtAt)
        assertEquals(index.classify(null, "Taylor Swift"), copy.classify(null, "Taylor Swift"))
        assertEquals(index.classify("vid1", "x"), copy.classify("vid1", "x"))
    }

    @Test
    fun parseAndFormat() {
        val set = setOf(MoodCategory.SAD, MoodCategory.WORKOUT)
        assertEquals("WORKOUT,SAD", MoodCategory.format(set))
        assertEquals(set, MoodCategory.parse("WORKOUT,SAD"))
        assertTrue(MoodCategory.parse("").isEmpty())
        assertTrue(MoodCategory.WORKOUT.matches("Заряд энергии"))
        assertTrue(MoodCategory.FOCUS.matches("Концентрация"))
    }
}
