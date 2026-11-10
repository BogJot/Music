package dev.bogjot.music.desktop

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class PhoneImportTest {
    @Test
    fun readsPhoneFileAndMergesWithoutDuplicates() {
        val text = """
            {"format":"bogjot-music-library","version":1,
             "liked":[{"url":"https://music.youtube.com/watch?v=a","title":"A","artist":"X","durationMs":1000,"artworkUrl":null,"service":"YOUTUBE_MUSIC","playable":true,"matchedUrl":null}],
             "library":[{"url":"https://open.spotify.com/track/s","title":"S","artist":"Y","durationMs":null,"artworkUrl":null,"service":"SPOTIFY","playable":false,"matchedUrl":"https://music.youtube.com/watch?v=m"}],
             "history":[],
             "playlists":[{"name":"Дорога","songs":[{"url":"https://music.youtube.com/watch?v=a","title":"A","artist":"X","durationMs":1000,"artworkUrl":null,"service":"YOUTUBE_MUSIC","playable":true,"matchedUrl":null}]}]}
        """.trimIndent()
        val file = File.createTempFile("lib", ".json").apply { writeText(text) }
        val export = PhoneImport.read(file)
        val (once, r) = PhoneImport.merge(LibraryData(), export)
        assertEquals(2, r.playlists)
        assertEquals(2, r.songs)
        assertEquals(1, once.liked.size)
        assertEquals("https://music.youtube.com/watch?v=m", once.playlists.first { it.name == PhoneImport.LIBRARY_NAME }.songs[0].matchedUrl)
        val (twice, _) = PhoneImport.merge(once, export)
        assertEquals(once.liked, twice.liked)
        assertEquals(2, twice.playlists.size)
        assertEquals(1, twice.playlists.first { it.name == "Дорога" }.songs.size)
    }
}
