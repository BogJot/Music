package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlTest {
    private val sample = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:amll="http://www.example.com/ns/amll" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word">
          <head><metadata>
            <amll:meta key="musicName" value="Nod-Krai"/><amll:meta key="musicName" value="ナド・クライ"/>
            <amll:meta key="artists" value="AURORA"/><amll:meta key="artists" value="HOYO-MiX"/>
          </metadata></head>
          <body dur="4:10.610"><div begin="0.835" end="4:10.610">
            <p begin="0.835" end="6.598" itunes:key="L1" ttm:agent="v1"><span begin="0.835" end="1.401">A</span> <span begin="1.401" end="2.287">lu</span><span begin="2.287" end="3.126">na,</span> <span begin="3.500" end="4.000">come</span><span begin="6.000" end="6.598">back</span><span ttm:role="x-translation" xml:lang="zh">翻译</span></p>
            <p begin="12.0" end="14.0" itunes:key="L2"><span begin="12.0" end="13.0">Hello</span> <span begin="13.0" end="14.0">world</span><span ttm:role="x-bg"><span begin="12.5" end="13.5">(ooh)</span></span></p>
            <p begin="15.0" end="16.0">Only a line without word times</p>
          </div></body>
        </tt>
    """.trimIndent()

    @Test
    fun parsesLinesWordsAndSyllables() {
        val r = Ttml.parse(sample)!!
        assertEquals(listOf("Nod-Krai", "ナド・クライ"), r.title)
        assertEquals(listOf("AURORA", "HOYO-MiX"), r.artists)
        assertEquals(250_610L, r.durationMs)
        assertTrue(r.syllables)
        // Между строкой 1 (конец 6,6 с) и 2 (12 с) — пауза больше 2,5 с: пустая строка.
        val texts = r.lines.map { it.text }
        assertEquals(listOf("A luna, comeback", "", "Hello world", "Only a line without word times"), texts)
        val first = r.lines[0]
        assertEquals(835L, first.timeMs)
        // «A»: 0–1; «lu»: 3–5 …
        assertTrue(TimeKey(0, 835) in first.keys)
        assertTrue(TimeKey(1, 1_401) in first.keys)
        assertTrue(TimeKey(2, 1_401) in first.keys)
        assertTrue(TimeKey(4, 2_287) in first.keys)
        // «come» и «back» без пробела — одно слово; между ними пауза: две отметки в одной точке.
        val comeEnd = first.text.indexOf("comeback") + 4
        assertTrue(TimeKey(comeEnd, 4_000) in first.keys)
        assertTrue(TimeKey(comeEnd, 6_000) in first.keys)
        // Перевод и фоновый вокал в текст не попадают.
        assertTrue(r.lines.none { it.text.contains("翻译") || it.text.contains("ooh") })
        // Закраска «come·back» стоит на месте во время паузы 4,0–6,0 с.
        val timing = Karaoke.lineTiming(first, nextMs = 12_000)
        assertEquals(comeEnd.toFloat(), timing.positionAt(5_000), 1e-3f)
        assertTrue(timing.positionAt(6_300) > comeEnd)
        // Строка без времени слов остаётся без отметок.
        assertTrue(r.lines.last().keys.isEmpty())
        assertEquals(15_000L, r.lines.last().timeMs)
    }

    @Test
    fun timeFormats() {
        assertEquals(835L, Ttml.parseTime("0.835"))
        assertEquals(250_610L, Ttml.parseTime("4:10.610"))
        assertEquals(3_723_456L, Ttml.parseTime("1:02:03.456"))
        assertEquals(1_500L, Ttml.parseTime("1.5s"))
        assertEquals(500L, Ttml.parseTime("500ms"))
        assertNull(Ttml.parseTime("abc"))
        assertNull(Ttml.parseTime(null))
    }

    @Test
    fun brokenOrEmptyFilesGiveNull() {
        assertNull(Ttml.parse("not xml"))
        assertNull(Ttml.parse("<tt><body><div></div></body></tt>"))
        assertNotNull(Ttml.parse("<tt><body><div><p begin=\"1.0\">hi</p></div></body></tt>"))
    }
}
