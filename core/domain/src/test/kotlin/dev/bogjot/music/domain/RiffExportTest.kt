package dev.bogjot.music.domain

import dev.bogjot.music.domain.RiffExport.Playlist
import dev.bogjot.music.domain.RiffExport.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RiffExportTest {
    private val yt = Song("Песня \"в кавычках\" \\ 🎶", "Группа\nдва", "Альбом", 215_400, "https://i/1.jpg", "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RD")
    private val sc = Song("Трек", "Автор", null, 60_000, null, "https://soundcloud.com/author/track-1")
    private val lost = Song("Без ссылки", "Кто-то")

    @Test
    fun `ссылки, секунды и счётчики`() {
        val r = RiffExport.build(listOf(Playlist("Дорога", listOf(yt, sc, lost)), Playlist("Пустой", emptyList())), liked = listOf(yt))
        // Для проверки настоящим кодом Riff (node): переменная RIFF_OUT — куда записать файл
        System.getenv("RIFF_OUT")?.let { File(it).writeText(r.json) }
        assertEquals(2, r.playlists)
        assertEquals(3, r.songs)
        assertEquals(1, r.searched)
        assertTrue(r.json.contains("\"id\":\"dQw4w9WgXcQ\",\"url\":\"https://music.youtube.com/watch?v=dQw4w9WgXcQ\""))
        assertTrue(r.json.contains("\"duration\":215,"))
        assertTrue(r.json.contains("\"platform\":\"soundcloud\""))
        assertTrue(r.json.contains("\"id\":\"sp_"))
        assertFalse(r.json.contains("Пустой"))
    }

    @Test
    fun `разные виды ссылок YouTube`() {
        listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/watch?list=PL1&v=dQw4w9WgXcQ",
            "https://youtu.be/dQw4w9WgXcQ?si=1",
            "https://www.youtube.com/shorts/dQw4w9WgXcQ",
        ).forEach { link ->
            assertEquals(link, 0, RiffExport.build(listOf(Playlist("a", listOf(lost.copy(link = link))))).searched)
        }
        assertEquals(1, RiffExport.build(listOf(Playlist("a", listOf(lost.copy(link = "https://open.spotify.com/track/1"))))).searched)
    }

    @Test
    fun `имя файла`() {
        assertEquals("Riff - Рок 90 х.json", RiffExport.fileName("Рок/90: х?"))
        assertEquals("Riff.json", RiffExport.fileName(null))
        assertEquals("Riff.json", RiffExport.fileName("???"))
    }
}
