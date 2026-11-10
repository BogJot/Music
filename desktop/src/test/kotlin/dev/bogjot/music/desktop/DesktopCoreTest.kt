package dev.bogjot.music.desktop

import com.sun.net.httpserver.HttpServer
import dev.bogjot.music.sources.api.HttpProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class DesktopCoreTest {

    @Test
    fun rangeHeaders() {
        assertEquals(0L to null, StreamProxy.parseRange(null))
        assertEquals(100L to null, StreamProxy.parseRange("bytes=100-"))
        assertEquals(100L to 199L, StreamProxy.parseRange("bytes=100-199"))
        assertEquals(5L to 9L, StreamProxy.parseRange("bytes=5-9, 20-30"))
    }

    /**
     * «YouTube» на 127.0.0.1: отдаёт звук только на POST с телом {0x78, 0}, номером запроса rn
     * и кусками по Range — как настоящий. ffmpeg через [StreamProxy] должен прочитать песню
     * целиком и с перемоткой, а загрузка — скачать байт в байт.
     */
    @Test
    fun ffmpegPlaysThroughProxyWithSeeking() {
        val ffmpeg = Ffmpeg.path
        assumeTrue("нужен ffmpeg", ffmpeg != null)
        val dir = Files.createTempDirectory("proxy").toFile()
        val song = File(dir, "song.m4a")
        run(ffmpeg!!, "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=20", "-c:a", "aac", "-b:a", "128k", song.path)
        val bytes = song.readBytes()
        val requests = AtomicInteger()
        val upstream = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/videoplayback") { ex ->
                val ok = ex.requestMethod == "POST" &&
                    ex.requestBody.readBytes().contentEquals(byteArrayOf(0x78, 0)) &&
                    ex.requestURI.query.orEmpty().contains("rn=") &&
                    ex.requestHeaders.getFirst("Range") != null
                if (!ok) {
                    ex.sendResponseHeaders(403, -1)
                    ex.close()
                    return@createContext
                }
                requests.incrementAndGet()
                val (from, to) = StreamProxy.parseRange(ex.requestHeaders.getFirst("Range"))
                val last = minOf(to ?: (bytes.size - 1L), bytes.size - 1L)
                ex.responseHeaders.add("Content-Range", "bytes $from-$last/${bytes.size}")
                ex.sendResponseHeaders(206, last - from + 1)
                ex.responseBody.write(bytes, from.toInt(), (last - from + 1).toInt())
                ex.close()
            }
            start()
        }
        try {
            val proxy = StreamProxy(OkHttpClient())
            val profile = HttpProfile(postBody = byteArrayOf(0x78, 0), requestNumberParam = "rn", urlPathPrefix = "/videoplayback")
            val source = "http://127.0.0.1:${upstream.address.port}/videoplayback?id=1"

            val whole = File(dir, "decoded.raw")
            run(ffmpeg, "-y", "-i", proxy.register(source, profile), "-f", "s16le", "-ac", "2", "-ar", "44100", whole.path)
            val seconds = whole.length() / 4.0 / 44100
            assertEquals(20.0, seconds, 0.2)

            val tail = File(dir, "tail.raw")
            run(ffmpeg, "-y", "-ss", "15", "-i", proxy.register(source, profile), "-f", "s16le", "-ac", "2", "-ar", "44100", tail.path)
            assertEquals(5.0, tail.length() / 4.0 / 44100, 0.2)

            val copy = File(dir, "copy.m4a")
            var lastFraction = 0f
            proxy.download(source, profile, copy) { lastFraction = it }
            assertArrayEquals(bytes, copy.readBytes())
            assertEquals(1f, lastFraction, 1e-6f)
            assertTrue(requests.get() > 2)
        } finally {
            upstream.stop(0)
            dir.deleteRecursively()
        }
    }

    @Test
    fun librarySurvivesRestart() {
        val dir = Files.createTempDirectory("lib").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val file = File(dir, "library.json")
            val store = LibraryStore(file, scope)
            val a = Song("https://music.youtube.com/watch?v=a", "Песня А", "Исполнитель", 200_000, null)
            val b = Song("https://open.spotify.com/track/b", "Песня Б", "Другой", null, null, service = "SPOTIFY", playable = false)
            store.toggleLike(a)
            val id = store.createPlaylist("Вечер", listOf(a, b, a))
            store.rememberMatch(b, "https://music.youtube.com/watch?v=bb")
            store.addSearch("  bring me  ")
            store.addSearch("Bring Me")
            store.setVolume(0.4f)
            store.flush()

            val again = LibraryStore(file, scope).data.value
            assertEquals(listOf(a.url), again.liked.map { it.url })
            val playlist = again.playlists.single { it.id == id }
            assertEquals("Вечер", playlist.name)
            assertEquals(2, playlist.songs.size)
            assertEquals("https://music.youtube.com/watch?v=bb", playlist.songs[1].matchedUrl)
            assertEquals(listOf("Bring Me"), again.searches)
            assertEquals(0.4f, again.volume, 1e-6f)

            store.toggleLike(a)
            assertFalse(store.isLiked(a))
        } finally {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    private fun run(vararg command: String) {
        val p = ProcessBuilder(*command, "-loglevel", "error").redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText()
        assertEquals("ffmpeg: $log", 0, p.waitFor())
    }
}
