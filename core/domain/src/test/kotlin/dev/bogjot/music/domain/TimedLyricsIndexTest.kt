package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimedLyricsIndexTest {
    private fun e(file: String, titles: List<String>, artists: List<String>) = TimedLyricsIndex.Entry(file, titles, artists)

    private val index = TimedLyricsIndex(
        listOf(
            e("1-a.ttml", listOf("Love Story"), listOf("Taylor Swift", "テイラー・スウィフト")),
            e("2-a.ttml", listOf("In My Head (Raven & Kreyn Remix)"), listOf("Famba", "Raven & Kreyn")),
            e("3-a.ttml", listOf("In My Head"), listOf("Famba")),
            e("4-a.ttml", listOf("Idol", "アイドル"), listOf("YOASOBI")),
            e("4-b.ttml", listOf("Idol"), listOf("YOASOBI")),
            e("5-a.ttml", listOf("Blossom (Live)"), listOf("Porter Robinson")),
            e("6-a.ttml", listOf("Nameless Faces (English Ver.)", "何者"), listOf("HOYO-MiX", "幾田りら")),
            e("7-a.ttml", listOf("Moves Like Jagger"), listOf("Maroon 5", "Christina Aguilera")),
        ),
    )

    private fun files(title: String, artist: String) = index.candidates(title, artist).map { it.file }

    @Test
    fun matchesTitleAndArtistIgnoringHarmlessDecorations() {
        assertEquals(listOf("1-a.ttml"), files("Love Story (Taylor's Version)", "Taylor Swift"))
        assertEquals(listOf("1-a.ttml"), files("Love Story - Remastered 2011", "Taylor Swift, Ed Sheeran"))
        assertEquals(listOf("7-a.ttml"), files("Moves Like Jagger (feat. Christina Aguilera) [Explicit]", "Maroon 5"))
        assertEquals(listOf("1-a.ttml"), files("LOVE STORY", "テイラー・スウィフト"))
    }

    @Test
    fun differentRecordingsDoNotMatch() {
        // Ремикс — другая запись: на обычную песню он не подходит и наоборот.
        assertEquals(listOf("3-a.ttml"), files("In My Head", "Famba"))
        assertEquals(listOf("2-a.ttml"), files("In My Head (Raven & Kreyn Remix)", "Famba"))
        assertTrue(files("Blossom", "Porter Robinson").isEmpty())
        assertEquals(listOf("5-a.ttml"), files("Blossom (Live)", "Porter Robinson"))
        assertTrue(files("Nameless Faces", "HOYO-MiX").isEmpty())
        assertEquals(listOf("6-a.ttml"), files("Nameless Faces (English Ver.)", "HOYO-MiX"))
    }

    @Test
    fun otherArtistOrSongDoesNotMatch() {
        assertTrue(files("Love Story", "Some Cover Band").isEmpty())
        assertTrue(files("Love Story Part 2", "Taylor Swift").isEmpty())
        assertTrue(files("", "Taylor Swift").isEmpty())
        assertTrue(files("Love Story", "").isEmpty())
    }

    @Test
    fun newestSubmissionComesFirst() {
        assertEquals(listOf("4-b.ttml", "4-a.ttml"), files("Idol", "YOASOBI"))
        // Японское название есть только у первой записи.
        assertEquals(listOf("4-a.ttml"), files("アイドル", "YOASOBI"))
    }
}
