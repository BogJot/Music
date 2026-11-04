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
    fun searchSoundCloud() = runBlocking {
        live()
        val results = source.search("lofi hip hop", SearchSource.SOUNDCLOUD)
        println("LIVE SoundCloud search: ${results.size} результатов")
        results.take(3).forEach { println("  - ${it.artist} — ${it.title} ${it.ref.url}") }
        assertTrue(results.isNotEmpty())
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
