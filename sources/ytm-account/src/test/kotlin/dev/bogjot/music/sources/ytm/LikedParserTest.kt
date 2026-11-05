package dev.bogjot.music.sources.ytm

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LikedParserTest {

    private fun item(id: String?, title: String, duration: String, vararg artist: String): String {
        val artistRuns = artist.joinToString(", ", "[", "]") { "{\"text\": \"$it\"}" }
        val idPart = if (id != null) ", \"playlistItemData\": {\"videoId\": \"$id\"}" else ""
        return """
        {"musicResponsiveListItemRenderer": {
          "thumbnail": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [
            {"url": "https://i/small.jpg"}, {"url": "https://i/big.jpg"}]}}},
          "flexColumns": [
            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "$title"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": $artistRuns}}},
            {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Альбом"}]}}}
          ],
          "fixedColumns": [
            {"musicResponsiveListItemFixedColumnRenderer": {"text": {"runs": [{"text": "$duration"}]}}}
          ]
          $idPart
        }}
    """
    }

    @Test
    fun firstPage() {
        val json = """
        {"responseContext": {"mainAppWebResponseContext": {"loggedOut": false}},
         "contents": {"twoColumnBrowseResultsRenderer": {"secondaryContents": {"sectionListRenderer": {"contents": [
           {"musicPlaylistShelfRenderer": {"contents": [
             ${item("abc", "Песня", "3:21", "Кино", " & ", "Цой")},
             ${item(null, "Удалённая", "1:00", "X")},
             ${item("def", "Вторая", "1:02:03", "Артист", " • ", "1,2 млн")},
             {"continuationItemRenderer": {"continuationEndpoint": {"continuationCommand": {"token": "NEXT"}}}}
           ]}}
         ]}}}}}
        """
        val page = LikedParser.parse(Json.parseToJsonElement(json))
        assertFalse(page.loggedOut)
        assertEquals(2, page.songs.size)
        val first = page.songs[0]
        assertEquals("abc", first.videoId)
        assertEquals("Песня", first.title)
        assertEquals("Кино & Цой", first.artist)
        assertEquals("Альбом", first.album)
        assertEquals(201_000L, first.durationMs)
        assertEquals("https://i/big.jpg", first.artworkUrl)
        assertEquals("Артист", page.songs[1].artist)
        assertEquals(3_723_000L, page.songs[1].durationMs)
        assertEquals("NEXT", page.continuation)
    }

    @Test
    fun continuationPage() {
        val json = """
        {"onResponseReceivedActions": [{"appendContinuationItemsAction": {"continuationItems": [
           ${item("ghi", "Третья", "2:00", "Кто-то")}
        ]}}]}
        """
        val page = LikedParser.parse(Json.parseToJsonElement(json))
        assertEquals(listOf("ghi"), page.songs.map { it.videoId })
        assertNull(page.continuation)
    }

    @Test
    fun oldContinuationFormat() {
        val json = """
        {"continuationContents": {"musicPlaylistShelfContinuation": {
          "contents": [${item("jkl", "Четвёртая", "4:00", "A")}],
          "continuations": [{"nextContinuationData": {"continuation": "OLD"}}]
        }}}
        """
        val page = LikedParser.parse(Json.parseToJsonElement(json))
        assertEquals(listOf("jkl"), page.songs.map { it.videoId })
        assertEquals("OLD", page.continuation)
    }

    @Test
    fun loggedOut() {
        val page = LikedParser.parse(
            Json.parseToJsonElement("""{"responseContext": {"mainAppWebResponseContext": {"loggedOut": true}}}"""),
        )
        assertTrue(page.loggedOut)
        assertTrue(page.songs.isEmpty())
    }

    @Test
    fun likedLinks() {
        assertTrue(YtmAccount.isLikedLink("https://music.youtube.com/playlist?list=LM"))
        assertTrue(YtmAccount.isLikedLink("https://www.youtube.com/playlist?list=LL&si=x"))
        assertFalse(YtmAccount.isLikedLink("https://music.youtube.com/playlist?list=LMxyz"))
        assertFalse(YtmAccount.isLikedLink("https://music.youtube.com/playlist?list=PL123"))
    }

    @Test
    fun videoIds() {
        assertEquals("dQw4w9WgXcQ", YtmAccount.videoIdOf("https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RD"))
        assertEquals("dQw4w9WgXcQ", YtmAccount.videoIdOf("https://youtu.be/dQw4w9WgXcQ?si=1"))
        assertNull(YtmAccount.videoIdOf("https://soundcloud.com/a/b"))
    }

    @Test
    fun session() {
        val s = YtmSession(cookie = "HSID=1; SAPISID=abc/def; SID=2", visitorData = null, dataSyncId = null)
        assertEquals("abc/def", s.sapisid)
        val hash = YtmAccount.sapisidHash("abc", nowSeconds = 1)
        assertTrue(hash.startsWith("SAPISIDHASH 1_"))
        assertEquals(40, hash.substringAfter('_').length)
    }
}
