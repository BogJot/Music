package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class YearRecapTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private val fever = RecapTrack(1, "Fever", "Buckshot, fakemink", "a1", 180_000, setOf(MoodCategory.PARTY))
    private val fake = RecapTrack(2, "fake ur face", "s0rrow", "a2", 150_000)
    private val london = RecapTrack(3, "type london", "ONDA ANDAR", "a3", 200_000, setOf(MoodCategory.CHILL))
    private val wife = RecapTrack(4, "А ты будешь моей женой", "KSB muzic", "a4", 240_000)

    private fun play(t: Long, track: RecapTrack, listened: Long? = track.durationMs) = RecapPlay(t, listened, track)

    @Test
    fun countsMinutesListensAndSkips() {
        val plays = listOf(
            play(at(2026, 3, 1), fever),
            play(at(2026, 3, 1, 13), fever, listened = 5_000), // пропуск: минуты считаются, прослушивание — нет
            play(at(2026, 3, 2), fake, listened = 90_000),
            play(at(2025, 12, 31, 23, 59), fake), // прошлый год
        )
        val r = YearRecap.compute(2026, plays, emptyList(), zone)
        assertEquals(2, r.listens)
        assertEquals((180_000 + 5_000 + 90_000) / 60_000L, r.minutes)
        assertEquals(2, r.distinctTracks)
        assertEquals(2, r.daysWithMusic)
        assertEquals(2, r.longestStreak)
    }

    @Test
    fun oldPlaysWithoutListenedTimeUseSongLength() {
        val r = YearRecap.compute(2026, listOf(RecapPlay(at(2026, 5, 5), null, wife), RecapPlay(at(2026, 5, 5), null, wife.copy(id = 9, durationMs = null))), emptyList(), zone)
        assertEquals((240_000 + 180_000) / 60_000L, r.minutes)
        assertEquals(2, r.listens)
    }

    @Test
    fun topTracksArtistsAndBestDay() {
        val plays = buildList {
            repeat(5) { add(play(at(2026, 11, 25, 10 + it), fever)) }
            repeat(3) { add(play(at(2026, 6, 10, 20 + it), london)) }
            repeat(4) { add(play(at(2026, 2, it + 1), fake)) }
            add(play(at(2026, 1, 1, 0, 30), wife))
        }
        val r = YearRecap.compute(2026, plays, emptyList(), zone)
        assertEquals(listOf("Fever", "fake ur face", "type london", "А ты будешь моей женой"), r.topTracks.map { it.track.title })
        assertEquals(5, r.topTracks[0].listens)
        assertEquals(15L, r.topTracks[0].minutes)
        // Исполнитель — первый из «Buckshot, fakemink».
        assertEquals("Buckshot", r.topArtists[0].name)
        assertEquals(15L, r.topArtists[0].minutes)
        assertEquals(LocalDate.of(2026, 11, 25), r.bestDay!!.date)
        assertEquals(4, r.longestStreak) // 1–4 февраля
        // На повторе: Fever 5 раз 25 ноября.
        assertEquals(5, r.onRepeat!!.times)
        assertEquals("Fever", r.onRepeat!!.track.title)
        // С чего начался год.
        assertEquals("А ты будешь моей женой", r.firstListen!!.track.title)
        assertEquals(LocalDate.of(2026, 1, 1), r.firstListen!!.date)
        // Месяцы и сезоны.
        assertEquals(15L, r.minutesByMonth[10])
        assertEquals(listOf(YearRecap.Season.WINTER, YearRecap.Season.SUMMER, YearRecap.Season.AUTUMN), r.seasons.map { it.season })
        assertEquals("fake ur face", r.seasons[0].track.title)
        assertEquals(listOf("fake ur face", "type london", "Fever"), r.seasons.map { it.track.title })
        // Время суток: больше всего днём (10–17 часов).
        assertEquals(YearRecap.DayPart.DAY, r.timeOfDay!!.part)
        // Настроение: вечеринка (Fever) — 15 из 38 минут.
        assertEquals(MoodCategory.PARTY, r.topMood!!.mood)
    }

    @Test
    fun eachSeasonGetsItsOwnSong() {
        val plays = buildList {
            for (m in listOf(1, 4, 7, 10)) repeat(10) { add(play(at(2026, m, 5, 10 + it % 8), fever)) }
            repeat(4) { add(play(at(2026, 4, 6), london)) }
            repeat(3) { add(play(at(2026, 7, 6), fake)) }
        }
        val r = YearRecap.compute(2026, plays, emptyList(), zone)
        // Зима — Fever (больше всего), весна и лето — следующие по прослушиваниям, осень — снова Fever (других нет).
        assertEquals(listOf("Fever", "type london", "fake ur face", "Fever"), r.seasons.map { it.track.title })
    }

    @Test
    fun addedToCollection() {
        val added = listOf(RecapAdded(at(2026, 3, 3), fake), RecapAdded(at(2026, 1, 1, 9), london), RecapAdded(at(2025, 7, 7), wife))
        val r = YearRecap.compute(2026, listOf(play(at(2026, 1, 2), fever)), added, zone)
        assertEquals(2, r.addedCount)
        assertEquals("type london", r.firstAdded!!.track.title)
    }

    @Test
    fun emptyYear() {
        val r = YearRecap.compute(2026, emptyList(), emptyList(), zone)
        assertTrue(r.isEmpty)
        assertNull(r.bestDay)
        assertNull(r.timeOfDay)
        assertTrue(r.topTracks.isEmpty())
    }

    @Test
    fun quizHasThreeDistinctOptionsWithTheAnswer() {
        for (minutes in listOf(0L, 1L, 7L, 52L, 610L, 51_749L)) {
            val plays = if (minutes == 0L) emptyList() else listOf(play(at(2026, 4, 4), fever, listened = minutes * 60_000))
            val r = YearRecap.compute(2026, plays, emptyList(), zone)
            val options = r.quizOptions()
            assertEquals("$minutes → $options", 3, options.size)
            assertEquals(3, options.toSet().size)
            assertTrue(maxOf(r.minutes, 1) in options)
            assertTrue(options.all { it > 0 })
        }
    }

    @Test
    fun streakAcrossMonthBoundaryAndYearEnd() {
        val plays = listOf(at(2026, 1, 31), at(2026, 2, 1), at(2026, 2, 2), at(2026, 12, 31, 23, 50)).map { play(it, fever) }
        val r = YearRecap.compute(2026, plays, emptyList(), zone)
        assertEquals(3, r.longestStreak)
        assertEquals(4, r.daysWithMusic)
        assertNotNull(r.bestDay)
    }
}
