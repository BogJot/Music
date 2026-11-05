package dev.bogjot.music.sources.ytm

import dev.bogjot.music.sources.newpipe.NewPipeSource
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Проверки с настоящим YouTube Music и LRCLIB. Запускаются только с -Plive=true (в CI). */
class CatalogLiveTest {

    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private val catalog = YtmCatalog(InnerTube(client, session = { null }))

    @Before
    fun onlyLive() = assumeTrue(System.getProperty("live") == "true")

    private val newPipe by lazy { NewPipeSource.create(client) }

    @Test
    fun searchArtistsAlbumsSuggestions() = runBlocking {
        val artists = newPipe.searchArtists("Deftones")
        println("ARTISTS " + artists.take(3).joinToString { "${it.title}:${it.id}" })
        val albums = newPipe.searchAlbums("Deftones White Pony")
        println("ALBUMS " + albums.take(3).joinToString { "${it.title}:${it.id}:${it.subtitle}" })
        println("SUGGEST " + newPipe.suggestions("deft"))
        check(artists.isNotEmpty() && albums.isNotEmpty())
    }

    @Test
    fun artistPage() = runBlocking {
        val id = newPipe.searchArtists("Deftones").first().id
        val page = catalog.artist(id)
        println("ARTIST ${page.name} art=${page.artworkUrl} songs=${page.songs.size} all=${page.allSongsPlaylistId}")
        page.songs.take(5).forEach { println("  SONG ${it.title} — ${it.artist} ${it.durationMs}") }
        page.sections.forEach { s -> println("  SECTION ${s.title}: " + s.items.take(4).joinToString { "${it.kind}:${it.title}:${it.id}" }) }
        check(page.name.isNotBlank()) { "нет имени исполнителя" }
    }

    @Test
    fun moods() = runBlocking {
        val groups = catalog.moods()
        groups.forEach { g -> println("MOODS ${g.title}: " + g.moods.take(6).joinToString { it.title }) }
        check(groups.isNotEmpty()) { "нет настроений" }
        val first = groups.first().moods.first()
        val sections = catalog.moodPlaylists(first)
        sections.forEach { s -> println("  ${first.title} / ${s.title}: " + s.items.take(4).joinToString { "${it.kind}:${it.title}:${it.id}" }) }
        check(sections.isNotEmpty()) { "нет плейлистов настроения" }
    }

    @Test
    fun lyrics() = runBlocking {
        val provider = LyricsProvider(client, catalog)
        val l = provider.find("Change (In the House of Flies)", "Deftones", 299_000, null)
        println("LRCLIB synced=${l?.synced} lines=${l?.lines?.size} first=${l?.lines?.take(3)}")
        val videoId = catalog.artist(newPipe.searchArtists("Deftones").first().id).songs.first().videoId
        val ytm = catalog.lyrics(videoId)
        println("YTM lyrics: ${ytm?.take(120)}")
        check(l != null) { "LRCLIB не нашёл текст" }
    }

    @Test
    fun artistMoods() = runBlocking {
        val moods = ArtistMoods(catalog, newPipe)
        val artists = listOf(
            "Deftones", "Ludovico Einaudi", "Rammstein", "Lana Del Rey", "Кино", "Дора",
            "Miyagi & Andy Panda", "Hans Zimmer", "Billie Eilish", "David Guetta", "kobzx2z", "Нервы",
        )
        var known = 0
        artists.forEach { name ->
            val r = moods.of(name)
            if (r.moods.isNotEmpty()) known++
            println("MOOD $name → ${r.moods.joinToString { it.title }.ifEmpty { "—" }}   ${r.playlistTitles.take(6)}")
        }
        println("MOOD определено: $known из ${artists.size}")
        check(known > 0)
    }
}
