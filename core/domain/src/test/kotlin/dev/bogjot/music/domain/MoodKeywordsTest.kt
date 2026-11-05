package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodKeywordsTest {

    @Test
    fun deftonesLikeArtistIsWorkout() {
        val titles = listOf("Только Deftones", "Glastonbury 2025 Other Stage", "Metal Hits 2025", "Мощь Ню-Метал")
        val scores = MoodKeywords.score(titles)
        assertEquals(2, scores[MoodCategory.WORKOUT])
        assertEquals(setOf(MoodCategory.WORKOUT), MoodKeywords.pick(scores))
    }

    @Test
    fun wordStartOnly() {
        // «рок» не должен находиться внутри «широкий», «emo» — внутри «memories», «вечерн» — в «вечеринке».
        val s = MoodKeywords.score(listOf("Широкий простор", "Memories", "Вечеринка у бассейна"))
        assertEquals(0, s[MoodCategory.WORKOUT])
        assertEquals(0, s[MoodCategory.SAD])
        assertEquals(0, s[MoodCategory.CHILL])
        assertEquals(1, s[MoodCategory.PARTY])
    }

    @Test
    fun focusAndChill() {
        val s = MoodKeywords.score(listOf("Классика для концентрации", "Lofi beats to study", "Deep Chill", "Piano Relax"))
        assertEquals(3, s[MoodCategory.FOCUS])
        assertEquals(2, s[MoodCategory.CHILL])
        assertEquals(setOf(MoodCategory.FOCUS, MoodCategory.CHILL), MoodKeywords.pick(s))
        assertTrue(MoodKeywords.pick(MoodKeywords.score(listOf("Ничего похожего"))).isEmpty())
    }

    @Test
    fun parseAndFormat() {
        val set = setOf(MoodCategory.SAD, MoodCategory.WORKOUT)
        assertEquals("WORKOUT,SAD", MoodCategory.format(set))
        assertEquals(set, MoodCategory.parse("WORKOUT,SAD"))
        assertTrue(MoodCategory.parse("").isEmpty())
    }
}
