package dev.bogjot.music.sources.spotify

import dev.bogjot.music.sources.api.LinkedCollection
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SpotifyLinkTest {

    @Test
    fun parsesSharedTrackLink() {
        val target = SpotifyUrl.parse("Слушай: https://open.spotify.com/intl-ru/track/4cOdK2wGLETKBW3PvgPWqT?si=abc")
        assertEquals(SpotifyUrl.Target("track", "4cOdK2wGLETKBW3PvgPWqT"), target)
    }

    @Test
    fun parsesPlaylistUri() {
        assertEquals(
            SpotifyUrl.Target("playlist", "37i9dQZF1DXcBWIGoYBM5M"),
            SpotifyUrl.parse("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"),
        )
    }

    @Test
    fun ignoresOtherLinks() {
        assertNull(SpotifyUrl.parse("https://music.youtube.com/watch?v=jNQXAC9IVRw"))
    }

    @Test
    fun parsesNextDataPlaylist() {
        val json = """
            {"props":{"pageProps":{"state":{"data":{"entity":{
              "type":"playlist","name":"Мой плейлист",
              "trackList":[
                {"uri":"spotify:track:aaaaaaaaaaaaaaaaaaaaaa","title":"Песня","subtitle":"Исполнитель, Гость","duration":201000},
                {"uri":"spotify:episode:bbbbbbbbbbbbbbbbbbbbbb","title":"Подкаст","subtitle":"Кто-то","duration":1000}
              ]}}}}}}
        """.trimIndent()
        val html = """<html><body><script id="__NEXT_DATA__" type="application/json">$json</script></body></html>"""
        val tracks = parseEmbedHtml(html, SpotifyUrl.Target("playlist", "x".repeat(22)))
        assertNotNull(tracks)
        assertEquals(1, tracks!!.size)
        assertEquals("Песня", tracks[0].title)
        assertEquals("Исполнитель, Гость", tracks[0].artist)
        assertEquals(201000L, tracks[0].durationMs)
        assertEquals("aaaaaaaaaaaaaaaaaaaaaa", tracks[0].origin.id)
    }

    // ---- Проверки с настоящим Spotify: только в CI с флагом -Plive=true ----

    private fun live() = assumeTrue(System.getProperty("live") == "true")

    private val resolver by lazy { SpotifyLinkResolver(OkHttpClient()) }

    private fun print(collection: LinkedCollection) {
        println("LIVE Spotify: ${collection.kind} «${collection.title}», треков: ${collection.tracks.size}, обрезано: ${collection.truncated}")
        collection.tracks.take(5).forEach { println("  - ${it.artist} — ${it.title} (${it.durationMs} мс, обложка: ${it.artworkUrl != null})") }
    }

    @Test
    fun liveTrack() = runBlocking {
        live()
        val result = resolver.resolveLink("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT")
        print(result)
        assertEquals(1, result.tracks.size)
        assertTrue(result.tracks[0].title.isNotBlank())
    }

    @Test
    fun livePlaylist() = runBlocking {
        live()
        val result = resolver.resolveLink("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        print(result)
        assertTrue(result.tracks.size > 10)
    }
}
