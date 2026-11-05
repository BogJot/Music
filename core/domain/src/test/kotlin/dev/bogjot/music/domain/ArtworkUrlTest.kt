package dev.bogjot.music.domain

import dev.bogjot.music.sources.api.ArtworkUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkUrlTest {

    @Test
    fun youtubeMusic() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj",
            ArtworkUrl.sized("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj", 1200),
        )
        assertEquals(
            "https://yt3.ggpht.com/x=w226-h226-l90-rj",
            ArtworkUrl.sized("https://yt3.ggpht.com/x=s120", 226),
        )
        // Без размера в адресе — не трогаем.
        assertEquals("https://lh3.googleusercontent.com/abc", ArtworkUrl.sized("https://lh3.googleusercontent.com/abc", 1200))
    }

    @Test
    fun soundCloudAndOthers() {
        assertEquals(
            "https://i1.sndcdn.com/artworks-000-abc-t500x500.jpg",
            ArtworkUrl.sized("https://i1.sndcdn.com/artworks-000-abc-large.jpg", 1200),
        )
        assertEquals(
            "https://i.ytimg.com/vi/ID/hqdefault.jpg",
            ArtworkUrl.sized("https://i.ytimg.com/vi/ID/mqdefault.jpg", 1200),
        )
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b273ff",
            ArtworkUrl.sized("https://i.scdn.co/image/ab67616d00001e02ff", 1200),
        )
        assertEquals(null, ArtworkUrl.sized(null, 100))
    }
}
