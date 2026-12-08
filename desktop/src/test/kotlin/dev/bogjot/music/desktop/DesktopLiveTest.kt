package dev.bogjot.music.desktop

import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.ResolvedStream
import dev.bogjot.music.sources.api.SearchSource
import dev.bogjot.music.sources.newpipe.NewPipeSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Звук в версии для ПК с настоящими сервисами — тем же путём, что и в программе: ссылка →
 * прокси → ffmpeg → PCM. Запускается только в CI с -Plive=true; что получилось — в логе сборки.
 */
class DesktopLiveTest {
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val newPipe = NewPipeSource.create(client)
    private val proxy = StreamProxy(client)
    private val ffmpeg = System.getProperty("ffmpeg") ?: "ffmpeg"

    /** Сколько байт PCM ffmpeg выдал за первые [seconds] секунд песни. */
    private fun decode(resolved: ResolvedStream, seconds: Int = 4): Long {
        val (location, headers) = when (val s = resolved.source) {
            is PlaybackSource.Progressive -> proxy.register(s.url, s.http) to emptyMap()
            is PlaybackSource.DashManifest -> proxy.register(s.baseUrl, s.http) to emptyMap()
            is PlaybackSource.Hls -> s.url to s.http.headers
        }
        val cmd = buildList {
            addAll(listOf(ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error"))
            headers["User-Agent"]?.let { addAll(listOf("-user_agent", it)) }
            addAll(listOf("-i", location, "-t", seconds.toString(), "-vn", "-f", "s16le", "-ac", "2", "-ar", "44100", "pipe:1"))
        }
        val p = ProcessBuilder(cmd).start()
        val err = Thread { println("  ffmpeg: " + p.errorStream.bufferedReader().readText().take(400)) }.apply { start() }
        val bytes = p.inputStream.use { it.readAllBytes().size.toLong() }
        p.waitFor(60, TimeUnit.SECONDS)
        err.join(2_000)
        return bytes
    }

    private fun attempt(label: String, url: String): Boolean = runBlocking {
        val resolved = runCatching { newPipe.resolve(url) }
            .onFailure { println("$label: не получили ссылку — ${it.javaClass.simpleName}: ${it.message} / ${it.cause?.javaClass?.simpleName}") }
            .getOrNull() ?: return@runBlocking false
        println("$label: ${resolved.formatDescription}")
        val bytes = decode(resolved)
        val seconds = bytes / 176_400.0
        println("$label: ffmpeg выдал ${"%.1f".format(seconds)} с звука")
        seconds > 3.5
    }

    @Test
    fun songPlaysOnPc() {
        assumeTrue(System.getProperty("live") == "true")
        val title = "Blinding Lights"; val artist = "The Weeknd"
        val matcher = TrackMatcher(newPipe)
        val youtube = runBlocking { newPipe.search("$artist $title", SearchSource.YOUTUBE_MUSIC) }.take(2)
        val ytOk = youtube.any { attempt("YouTube Music «${it.title}»", it.ref.url) }
        println("ИТОГ YouTube: ${if (ytOk) "играет" else "НЕ играет"}")
        val sc = runBlocking { matcher.findOnSoundCloud(title, artist, 200_000) }
        sc.forEach { println("SoundCloud: ${it.track.title} (${it.track.ref.url}, совпадение ${it.score})") }
        val scOk = sc.any { attempt("SoundCloud ${it.track.ref.url}", it.track.ref.url) }
        println("ИТОГ SoundCloud: ${if (scOk) "играет" else "НЕ играет"}")
        assertTrue("ни YouTube, ни SoundCloud не дали звук", ytOk || scOk)
    }
}
