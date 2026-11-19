package dev.bogjot.music.sources.newpipe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HlsDownloaderTest {

    @Test
    fun masterPlaylistPicksBestVariant() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="opus"
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=160000,CODECS="mp4a.40.2"
            high/index.m3u8
        """.trimIndent()
        assertEquals("https://cdn.example.com/a/high/index.m3u8", HlsDownloader.pickVariant(master, "https://cdn.example.com/a/master.m3u8"))
    }

    @Test
    fun mediaPlaylistIsNotAVariant() {
        val media = "#EXTM3U\n#EXTINF:10.0,\nseg0.mp3\n"
        assertNull(HlsDownloader.pickVariant(media, "https://x/y.m3u8"))
    }

    @Test
    fun parsesSegmentsKeysAndInit() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:6
            #EXT-X-MEDIA-SEQUENCE:5
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:10.0,
            https://media.example.com/s0.m4s?sig=1
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.example.com/k",IV=0x0000000000000000000000000000000A
            #EXTINF:10.0,
            s1.m4s
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-BYTERANGE:100@200
            #EXTINF:5.0,
            s2.m4s
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = HlsDownloader.parseMedia(text, "https://cdn.example.com/track/playlist.m3u8?x=1")
        assertEquals("https://cdn.example.com/track/init.mp4", p.initUrl)
        assertEquals(3, p.segments.size)
        assertEquals("https://media.example.com/s0.m4s?sig=1", p.segments[0].url)
        assertEquals(5L, p.segments[0].sequence)
        assertNull(p.segments[0].key)
        assertEquals("https://cdn.example.com/track/s1.m4s", p.segments[1].url)
        assertEquals("AES-128", p.segments[1].key?.method)
        assertEquals(10, p.segments[1].key?.iv?.last()?.toInt())
        assertNull(p.segments[2].key)
        assertEquals(200L..299L, p.segments[2].byteRange)
    }

    @Test
    fun ivIsSequenceNumber() {
        val iv = HlsDownloader.ivFor(258)
        assertEquals(16, iv.size)
        assertEquals(1, iv[14].toInt())
        assertEquals(2, iv[15].toInt())
    }

    @Test
    fun sniffsContainers() {
        fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        assertEquals(HlsDownloader.Container.MPEG_TS, HlsDownloader.sniff(b(0x47, 0x40, 0x00, 0x10)))
        assertEquals(HlsDownloader.Container.MP3, HlsDownloader.sniff(b(0xFF, 0xFB, 0x90, 0x64)))
        assertEquals(HlsDownloader.Container.ADTS, HlsDownloader.sniff(b(0xFF, 0xF1, 0x50, 0x80)))
        val id3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 4, 0, 0, 0, 0, 0, 2, 0, 0) +
            b(0xFF, 0xFB, 0x90, 0x64)
        assertEquals(HlsDownloader.Container.MP3, HlsDownloader.sniff(id3))
        val mp4 = b(0, 0, 0, 0x18) + "ftypiso6".toByteArray()
        assertEquals(HlsDownloader.Container.FMP4, HlsDownloader.sniff(mp4))
    }

    @Test
    fun attributesWithQuotedCommas() {
        val a = HlsDownloader.attributes("#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"mp4a.40.2,opus\",X=y")
        assertEquals("mp4a.40.2,opus", a["CODECS"])
        assertEquals("y", a["X"])
        assertArrayEquals(ByteArray(0), ByteArray(0))
    }
}
