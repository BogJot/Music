package dev.bogjot.music.sources.ytm

import dev.bogjot.music.sources.api.CatalogItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogParserTest {

    private fun obj(text: String) = Json.parseToJsonElement(text) as JsonObject

    @Test
    fun albumCard() {
        val item = CatalogParser.twoRowItem(
            obj(
                """{"title":{"runs":[{"text":"White Pony"}]},
                "subtitle":{"runs":[{"text":"Альбом"},{"text":" • "},{"text":"2000"}]},
                "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"s"},{"url":"b"}]}}},
                "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_x"}},
                "thumbnailOverlay":{"musicItemThumbnailOverlayRenderer":{"content":{"musicPlayButtonRenderer":{
                  "playNavigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"OLAK5uy_abc"}}}}}}}""",
            ),
        )!!
        assertEquals(CatalogItem.Kind.PLAYLIST, item.kind)
        assertEquals("OLAK5uy_abc", item.id)
        assertEquals("Альбом • 2000", item.subtitle)
        assertEquals("b", item.artworkUrl)
    }

    @Test
    fun artistAndPlaylistCards() {
        val artist = CatalogParser.twoRowItem(
            obj("""{"title":{"runs":[{"text":"Chino"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"UCabc"}}}"""),
        )!!
        assertEquals(CatalogItem.Kind.ARTIST, artist.kind)
        val playlist = CatalogParser.twoRowItem(
            obj("""{"title":{"runs":[{"text":"Chill"}]},"navigationEndpoint":{"browseEndpoint":{"browseId":"VLRDCLAK1"}}}"""),
        )!!
        assertEquals("RDCLAK1", playlist.id)
        assertNull(CatalogParser.twoRowItem(obj("""{"title":{"runs":[{"text":"?"}]}}""")))
    }

    @Test
    fun moodsAndLyrics() {
        val root = Json.parseToJsonElement(
            """{"contents":[{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Настроение"}]}}},
              "items":[{"musicNavigationButtonRenderer":{"buttonText":{"runs":[{"text":"Спокойное"}]},
                "solid":{"leftStripeColor":4282664004},
                "clickCommand":{"browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"p1"}}}}]}}]}""",
        )
        val groups = CatalogParser.moods(root)
        assertEquals("Настроение", groups.single().title)
        assertEquals("p1", groups.single().moods.single().params)
        assertEquals(4282664004L, groups.single().moods.single().color)

        val next = Json.parseToJsonElement(
            """{"tabs":[{"endpoint":{"browseEndpoint":{"browseId":"FEmusic_up"}}},{"endpoint":{"browseEndpoint":{"browseId":"MPLYt_x"}}}]}""",
        )
        assertEquals("MPLYt_x", CatalogParser.lyricsBrowseId(next))
        val lyrics = Json.parseToJsonElement(
            """{"contents":{"musicDescriptionShelfRenderer":{"description":{"runs":[{"text":"строка 1\nстрока 2"}]}}}}""",
        )
        assertEquals("строка 1\nстрока 2", CatalogParser.lyricsText(lyrics))
    }

    @Test
    fun lrc() {
        val lines = LrcParser.parse("[ar:x]\n[00:12.50]Первая\n[01:02.00][00:05.00]Повтор\n")
        assertEquals(listOf(5_000L, 12_500L, 62_000L), lines.map { it.timeMs })
        assertEquals("Повтор", lines.first().text)
        assertEquals("Song", LrcParser.cleanTitle("Song (feat. Someone)"))
        assertEquals("Song", LrcParser.cleanTitle("Song [Official Video]"))
        assertEquals("A", LrcParser.mainArtist("A, B & C"))
        assertTrue(LrcParser.plain("a\nb").all { it.timeMs == null })
        assertEquals(null, lines.first().wordTimesMs)
    }

    @Test
    fun lrcWordTimes() {
        val line = LrcParser.parse("[00:10.00] <00:10.00>Я <00:10.50>иду <00:11.20>до<00:11.40>мой  слово\n").single()
        assertEquals("Я иду домой  слово", line.text)
        assertEquals(listOf(10_000L, 10_500L, 11_200L, null), line.wordTimesMs)
    }
}
