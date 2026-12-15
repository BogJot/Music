package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class ListenTimerTest {
    private var clock = 0L
    private val reports = mutableListOf<Pair<String, Long>>()
    private val timer = ListenTimer<String>(key = { it.substringBefore('#') }, now = { clock }, report = { item, ms -> reports += item to ms })

    @Test
    fun countsOnlyPlayingTime() {
        timer.setPlaying("a", true)
        clock += 60_000
        timer.setPlaying("a", false) // пауза 10 минут не считается
        clock += 600_000
        timer.setPlaying("a", true)
        clock += 30_000
        timer.switchTo("b", newListen = false)
        clock += 5_000
        timer.finish()
        assertEquals(listOf("a" to 90_000L, "b" to 5_000L), reports)
    }

    @Test
    fun freshLinkForSameSongContinuesTheListen() {
        timer.setPlaying("a#1", true)
        clock += 20_000
        timer.switchTo("a#2", newListen = false)
        clock += 40_000
        timer.finish()
        assertEquals(listOf("a#2" to 60_000L), reports)
    }

    @Test
    fun repeatStartsNewListen() {
        timer.setPlaying("a", true)
        clock += 200_000
        timer.switchTo("a", newListen = true)
        clock += 100_000
        timer.finish()
        assertEquals(listOf("a" to 200_000L, "a" to 100_000L), reports)
    }

    @Test
    fun skippedInstantlyIsNotReported() {
        timer.setPlaying("a", true)
        clock += 400
        timer.switchTo("b", newListen = false)
        clock += 3_000
        timer.setPlaying("b", false)
        timer.finish()
        assertEquals(listOf("b" to 3_000L), reports)
    }

    @Test
    fun playingChangeOnAnotherItemSwitchesFirst() {
        timer.setPlaying("a", true)
        clock += 10_000
        // Переход пришёл раньше, чем событие о смене трека.
        timer.setPlaying("b", true)
        clock += 7_000
        timer.finish()
        assertEquals(listOf("a" to 10_000L, "b" to 7_000L), reports)
    }
}
