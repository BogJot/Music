package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SmartShuffleTest {

    @Test
    fun keepsCurrentFirstAndIsPermutation() {
        val artists = List(20) { "A${it % 4}" }
        val order = SmartShuffle.order(artists, current = 7, recent = emptySet(), random = Random(1))
        assertEquals(7, order.first())
        assertEquals((0 until 20).toSet(), order.toSet())
        assertEquals(20, order.size)
    }

    @Test
    fun noSameArtistInARowWhenPossible() {
        // 6 треков одного исполнителя и 6 разных: раскладка без повторов подряд возможна.
        val artists = List(6) { "Deftones" } + List(6) { "Artist $it" }
        repeat(20) { seed ->
            val order = SmartShuffle.order(artists, current = 0, recent = emptySet(), random = Random(seed))
            for (i in 1 until order.size) {
                val same = artists[order[i]] == artists[order[i - 1]]
                assertTrue("повтор подряд при seed=$seed: ${order.toList()}", !same)
            }
        }
    }

    @Test
    fun recentGoLast() {
        val artists = List(10) { "A$it" }
        val recent = setOf(1, 2, 3)
        val order = SmartShuffle.order(artists, current = 0, recent = recent, random = Random(3))
        assertEquals(recent, order.takeLast(3).toSet())
    }
}
