package dev.bogjot.music.sources.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ParsersTest {

    @Test
    fun bareYoutubeIdBecomesUrl() {
        assertEquals("https://www.youtube.com/watch?v=jNQXAC9IVRw", InputParser.normalize(" jNQXAC9IVRw "))
    }

    @Test
    fun urlIsExtractedFromSharedText() {
        val shared = "Послушай это: https://music.youtube.com/watch?v=jNQXAC9IVRw&si=abc."
        assertEquals("https://music.youtube.com/watch?v=jNQXAC9IVRw&si=abc", InputParser.normalize(shared))
    }

    @Test
    fun urlWithoutSchemeIsAccepted() {
        assertEquals("https://soundcloud.com/artist/track", InputParser.normalize("soundcloud.com/artist/track"))
    }

    @Test
    fun randomTextIsRejected() {
        assertNull(InputParser.normalize("просто текст"))
    }

    @Test
    fun topicChannelGivesArtist() {
        assertEquals("Кино" to "Группа крови", TitleParser.split("Группа крови", "Кино - Topic"))
    }

    @Test
    fun videoTitleIsSplitAndCleaned() {
        assertEquals(
            "Artist" to "Song",
            TitleParser.split("Artist - Song (Official Music Video)", "ArtistVEVO"),
        )
    }

    @Test
    fun titleWithoutDashKeepsUploader() {
        assertEquals("Uploader" to "Song", TitleParser.split("Song [Lyrics]", "Uploader"))
    }

    @Test
    fun expiryIsParsedFromGooglevideoUrl() {
        val url = "https://rr1---sn-abc.googlevideo.com/videoplayback?expire=1767225600&itag=251"
        assertEquals(1767225600000L, NewPipeSource.parseExpiry(url))
    }
}
