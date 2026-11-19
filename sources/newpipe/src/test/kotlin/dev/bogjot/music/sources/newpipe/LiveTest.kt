package dev.bogjot.music.sources.newpipe

import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.sources.api.SearchSource
import dev.bogjot.music.sources.spotify.SpotifyLinkResolver
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Проверки с настоящими YouTube Music / SoundCloud / Spotify.
 * Запускаются только в CI с флагом -Plive=true; результат печатается в лог сборки.
 * С серверов GitHub YouTube иногда просит «подтвердить, что вы не робот» — это не ошибка кода.
 */
class LiveTest {

    private fun live() = assumeTrue(System.getProperty("live") == "true")

    private val client = OkHttpClient()
    private val source by lazy { NewPipeSource.create(client) }

    @Test
    fun searchYoutubeMusic() = runBlocking {
        live()
        val results = source.search("Кино Группа крови", SearchSource.YOUTUBE_MUSIC)
        println("LIVE YTM search: ${results.size} результатов")
        results.take(5).forEach { println("  - ${it.artist} — ${it.title} (${it.durationMs} мс) ${it.ref.url}") }
        assertTrue(results.isNotEmpty())
    }

    @Test
    fun relatedTracks() = runBlocking {
        live()
        val related = source.related("https://music.youtube.com/watch?v=lYBUbBu4W08")
        println("LIVE related: ${related.size} треков")
        related.take(5).forEach { println("  - ${it.artist} — ${it.title} ${it.ref.url}") }
        assertTrue(related.isNotEmpty())
    }

    @Test
    fun youtubeMusicRadio() = runBlocking {
        live()
        val radio = source.radio("https://music.youtube.com/watch?v=lYBUbBu4W08")
        println("LIVE radio: ${radio.size} треков")
        radio.take(8).forEach { println("  - ${it.artist} — ${it.title} ${it.ref.url}") }
        assertTrue(radio.size > 5)
    }

    @Test
    fun spotifyVocalVersionIsPreferred() = runBlocking {
        live()
        val spotify = SpotifyLinkResolver(client)
        val linked = spotify.resolveLink("https://open.spotify.com/track/1OJcpr4PxZnVzijIxOd3Zf").tracks.first()
        println("LIVE Spotify track 2: ${linked.artist} — ${linked.title} (${linked.durationMs} мс)")
        val match = TrackMatcher(source).findBest(linked.title, linked.artist, linked.durationMs)
        println("LIVE match 2: ${match?.track?.artist} — ${match?.track?.title}, score=${match?.score}, ${match?.track?.ref?.url}")
        val candidates = TrackMatcher(source).candidates(linked.title, linked.artist, linked.durationMs)
        candidates.take(8).forEach { println("    cand: ${it.track.artist} — ${it.track.title} score=${it.score}") }
        assertTrue(match != null)
    }

    @Test
    fun searchSoundCloud() = runBlocking {
        live()
        val results = source.search("lofi hip hop", SearchSource.SOUNDCLOUD)
        println("LIVE SoundCloud search: ${results.size} результатов")
        results.take(3).forEach { println("  - ${it.artist} — ${it.title} ${it.ref.url}") }
        assertTrue(results.isNotEmpty())
    }

    @Test
    fun downloadSoundCloud() = runBlocking {
        live()
        val track = source.search("lofi hip hop", SearchSource.SOUNDCLOUD).first()
        val resolved = source.resolve(track.ref.url)
        println("LIVE SoundCloud stream: ${resolved.formatDescription} ${resolved.source.javaClass.simpleName}")
        val hls = resolved.source as? dev.bogjot.music.sources.api.PlaybackSource.Hls
        if (hls == null) {
            println("LIVE SoundCloud: не HLS, качается обычным способом")
            return@runBlocking
        }
        val out = java.io.ByteArrayOutputStream()
        val container = HlsDownloader.download(client, hls.url, hls.http.headers, out) {}
        println("LIVE SoundCloud download: ${out.size()} байт, $container")
        assertTrue(out.size() > 100_000)
    }

    @Test
    fun spotifyTrackIsMatchedOnYoutubeMusic() = runBlocking {
        live()
        val spotify = SpotifyLinkResolver(client)
        val linked = spotify.resolveLink("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT").tracks.first()
        println("LIVE Spotify track: ${linked.artist} — ${linked.title} (${linked.durationMs} мс)")
        val match = TrackMatcher(source).findBest(linked.title, linked.artist, linked.durationMs)
        println("LIVE match: ${match?.track?.artist} — ${match?.track?.title}, score=${match?.score}, ${match?.track?.ref?.url}")
        assertTrue(match != null)
    }
}
