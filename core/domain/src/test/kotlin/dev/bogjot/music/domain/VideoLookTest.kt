package dev.bogjot.music.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Настройки вида видео: сила полосок по частотам, частицы, размытие, превью. */
class VideoLookTest {

    @Test
    fun neutralGainsChangeNothing() {
        val gains = BandGains()
        for (hz in listOf(30f, 100f, 400f, 2000f, 11000f)) assertEquals(1f, gains.gainAt(hz), 1e-6f)
        for (level in listOf(0f, 0.3f, 0.75f, 1f)) assertEquals(level, BandGains.apply(level, 1f), 1e-6f)
    }

    @Test
    fun strongerBassRaisesOnlyTheMiddleBars() {
        val bars = 48
        val gains = BandGains(bass = 2f, voice = 0f).forBars(bars, mirrored = true)
        // Басы — в середине, высокие — по краям.
        assertEquals(2f, gains[bars / 2], 1e-3f)
        assertEquals(2f, gains[bars / 2 - 1], 1e-3f)
        assertEquals(1f, gains[0], 1e-3f)
        assertEquals(1f, gains[bars - 1], 1e-3f)
        // Где-то между ними — голос, его полоски почти стоят.
        assertTrue(gains.any { it < 0.05f })
        // Зеркально.
        for (i in 0 until bars / 2) assertEquals(gains[i], gains[bars - 1 - i], 1e-6f)
    }

    @Test
    fun gainNeverPushesBarsPastTheTop() {
        var previous = -1f
        for (step in 0..100) {
            val level = step / 100f
            val strong = BandGains.apply(level, BandGains.MAX)
            assertTrue(strong in 0f..1f)
            assertTrue("сильнее — не ниже", strong >= level - 1e-6f)
            assertTrue("монотонно", strong >= previous)
            previous = strong
            assertEquals(level * 0.5f, BandGains.apply(level, 0.5f), 1e-6f)
            assertEquals(0f, BandGains.apply(level, 0f), 1e-6f)
        }
        // Рядом с 1 — почти без скачка.
        assertEquals(BandGains.apply(0.6f, 1f), BandGains.apply(0.6f, 1.01f), 0.01f)
    }

    @Test
    fun particlesNeverPopOrJump() {
        val width = 540f
        val height = 960f
        for (kind in ParticleKind.entries.filter { it != ParticleKind.NONE }) {
            val field = ParticleField(kind, width, height, count = 120, size = 2.5f, speed = 4f)
            field.update(0f)
            var px = field.x.copyOf()
            var py = field.y.copyOf()
            var pa = field.alpha.copyOf()
            var pr = field.radius.copyOf()
            var extra = 0f
            for (frame in 1..60 * 30) {
                val t = frame / 60f
                val pulse = if (frame % 30 < 6) 1f else 0f
                extra += pulse / 60f
                field.update(t, extra, pulse)
                for (i in 0 until field.count) {
                    val moved = abs(field.x[i] - px[i]) + abs(field.y[i] - py[i])
                    if (moved > 40f) {
                        // Перескок по кругу — только невидимой: за краем или погасшей.
                        val hiddenBefore = pa[i] < 0.03f || py[i] < -pr[i] || py[i] > height + pr[i]
                        val hiddenAfter = field.alpha[i] < 0.03f || field.y[i] < -field.radius[i] || field.y[i] > height + field.radius[i]
                        assertTrue("$kind: частица $i выскочила на кадре $frame", hiddenBefore && hiddenAfter)
                    }
                    assertTrue("$kind: без вспышек", abs(field.alpha[i] - pa[i]) < 0.2f)
                    assertTrue(field.alpha[i] in 0f..1f)
                }
                px = field.x.copyOf()
                py = field.y.copyOf()
                pa = field.alpha.copyOf()
                pr = field.radius.copyOf()
            }
        }
    }

    @Test
    fun particlesAreSpreadOverTheFrame() {
        val field = ParticleField(ParticleKind.SNOW, 540f, 960f, count = 200)
        field.update(12.3f)
        val visible = (0 until field.count).count { field.y[it] in 0f..960f && field.x[it] in -30f..570f }
        assertTrue(visible > 150)
        val top = (0 until field.count).count { field.y[it] < 480f }
        assertTrue(top in 60..140)
        assertEquals(5, ParticleField.countFor(0f))
        assertTrue(ParticleField.countFor(0.5f) in 90..120)
        assertEquals(1f, ParticleField.scaleFor(0.5f, 4f), 1e-6f)
        assertEquals(4f, ParticleField.scaleFor(1f, 4f), 1e-5f)
    }

    @Test
    fun boxBlurSmoothsAndKeepsFlatAreas() {
        val w = 40
        val h = 20
        val gray = 0xFF808080.toInt()
        val flat = IntArray(w * h) { gray }
        ImageMath.boxBlur(flat, w, h, ImageMath.boxRadius(4f))
        assertTrue(flat.all { it == gray })

        // Чёрная половина и белая: после размытия переход плавный, края не темнеют.
        val edge = IntArray(w * h) { i -> if (i % w < w / 2) 0xFF000000.toInt() else -1 }
        ImageMath.boxBlur(edge, w, h, ImageMath.boxRadius(3f))
        val row = IntArray(w) { edge[5 * w + it] and 0xFF }
        for (x in 1 until w) assertTrue(row[x] >= row[x - 1])
        assertEquals(0, row[0])
        assertEquals(255, row[w - 1])
        assertTrue(row[w / 2] in 100..160)
        assertEquals(0, ImageMath.boxRadius(0f))
    }

    @Test
    fun drawingSurvivesSavingAndUndo() {
        val drawing = Drawing() +
            Stroke(0xFFFF2E4D.toInt(), 0.012f, neon = false, points = floatArrayOf(0.1f, 0.2f, 0.15f, 0.25f, 0.3f, 0.4f)) +
            Stroke(-1, 0.0001f, neon = true, points = floatArrayOf(0.5f, 0.5f))
        val restored = Drawing.parse(drawing.serialize())
        assertEquals(2, restored.strokes.size)
        val first = restored.strokes[0]
        assertEquals(0xFFFF2E4D.toInt(), first.color)
        assertEquals(0.012f, first.width, 1e-7f)
        assertEquals(false, first.neon)
        assertArrayEquals(floatArrayOf(0.1f, 0.2f, 0.15f, 0.25f, 0.3f, 0.4f), first.points, 1e-7f)
        assertEquals(3, first.pointCount)
        assertEquals(true, restored.strokes[1].neon)
        assertEquals(0.0001f, restored.strokes[1].width, 1e-9f)
        assertEquals(1, restored.undo().strokes.size)
        assertTrue(Drawing().isEmpty)
        assertTrue(Drawing.parse("").isEmpty)
        // Испорченные строки пропускаются, целые остаются.
        val broken = Drawing.parse("мусор\n-1;0.01;0;0.1,0.2\n5;x;0;1,2\n7;0.01;1;0.1")
        assertEquals(1, broken.strokes.size)
    }

    @Test
    fun blurredDrawingHasSoftEdgesWithoutDarkRim() {
        val w = 30
        val h = 30
        val red = 0xFFFF0000.toInt()
        // Красная полоса на прозрачном.
        val pixels = IntArray(w * h) { i -> if (i % w in 12..17) red else 0 }
        ImageMath.boxBlurWithAlpha(pixels, w, h, ImageMath.boxRadius(3f))
        val row = IntArray(w) { pixels[15 * w + it] }
        // Прозрачность плавно растёт к середине полосы…
        for (x in 1..14) assertTrue((row[x] ushr 24) >= (row[x - 1] ushr 24))
        assertTrue((row[2] ushr 24) < 40)
        assertTrue((row[15] ushr 24) > 150)
        // …а цвет остаётся красным, а не темнеет к краям.
        for (x in 0 until w) {
            val a = row[x] ushr 24
            if (a > 8) {
                assertTrue("красный в точке $x", (row[x] shr 16 and 0xFF) > 240)
                assertTrue((row[x] shr 8 and 0xFF) < 10)
            }
        }
    }

    @Test
    fun letterboxBarsAreTrimmed() {
        // 48×36 (4:3), видео 16:9 в середине: полосы по 4.5 строки сверху и снизу.
        val w = 48
        val h = 36
        val pixels = IntArray(w * h) { i -> if (i / w in 5 until 31) 0xFF3366AA.toInt() else 0xFF050505.toInt() }
        assertArrayEquals(intArrayOf(0, 5, 48, 31), ImageMath.contentBounds(pixels, w, h))
        // Обычная картинка — не трогаем.
        val plain = IntArray(w * h) { 0xFF884422.toInt() }
        assertArrayEquals(intArrayOf(0, 0, 48, 36), ImageMath.contentBounds(plain, w, h))
        // Почти чёрная обложка с маленькой надписью — тоже не режем в крошку.
        val dark = IntArray(w * h) { i -> if (i / w == 18 && i % w in 20..24) -1 else 0xFF000000.toInt() }
        assertArrayEquals(intArrayOf(0, 0, 48, 36), ImageMath.contentBounds(dark, w, h))
    }

    @Test
    fun previewMusicLoopsSmoothlyAndHasBeats() {
        val fps = 30
        val music = PreviewMusic.generate(fps, 48)
        assertEquals(PreviewMusic.LOOP_SECONDS * fps, music.bars.size)
        assertEquals(music.bars.size, music.bass.size)
        // Конец круга переходит в начало не резче, чем соседние кадры внутри круга.
        val first = music.bars.first()
        val last = music.bars.last()
        for (i in first.indices) {
            val biggestStep = (1 until music.bars.size).maxOf { abs(music.bars[it][i] - music.bars[it - 1][i]) }
            assertTrue(abs(first[i] - last[i]) <= biggestStep + 0.01f)
        }
        assertTrue(abs(music.bass.first() - music.bass.last()) <= (1 until music.bass.size).maxOf { abs(music.bass[it] - music.bass[it - 1]) } + 0.01f)
        // Бас: 2 удара в секунду.
        var peaks = 0
        for (f in 1 until music.bass.size - 1) {
            if (music.bass[f] > music.bass[f - 1] && music.bass[f] >= music.bass[f + 1] && music.bass[f] > 0.5f) peaks++
        }
        assertEquals(PreviewMusic.LOOP_SECONDS * 2, peaks)
        // Полоски живые и в пределах 0..1.
        assertTrue(music.bars.all { bar -> bar.all { it in 0f..1f } })
        val centre = music.bars.map { it[24] }
        assertTrue(centre.max() - centre.min() > 0.4f)
    }

    @Test
    fun biggestCoverFirst() {
        val yt = ArtworkUrlCandidates.of("https://i.ytimg.com/vi/abcDEF12345/hqdefault.jpg?sqp=xyz&rs=1")
        assertEquals("https://i.ytimg.com/vi/abcDEF12345/maxresdefault.jpg", yt.first())
        assertEquals("https://i.ytimg.com/vi/abcDEF12345/hqdefault.jpg", yt.last())
        assertTrue("https://i.ytimg.com/vi/abcDEF12345/hqdefault.jpg?sqp=xyz&rs=1" in yt)

        val google = ArtworkUrlCandidates.of("https://lh3.googleusercontent.com/abc=w60-h60-l90-rj")
        assertEquals("https://lh3.googleusercontent.com/abc=w2048-h2048-l90-rj", google.first())
        assertTrue("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj" in google)

        val sc = ArtworkUrlCandidates.of("https://i1.sndcdn.com/artworks-000-abc-large.jpg")
        assertEquals("https://i1.sndcdn.com/artworks-000-abc-original.jpg", sc[0])
        assertEquals("https://i1.sndcdn.com/artworks-000-abc-t500x500.jpg", sc[1])

        val spotify = ArtworkUrlCandidates.of("https://i.scdn.co/image/ab67616d00001e02ff00")
        assertEquals("https://i.scdn.co/image/ab67616d000082c1ff00", spotify[0])
        assertEquals("https://i.scdn.co/image/ab67616d0000b273ff00", spotify[1])

        assertEquals(listOf("https://example.com/a.png"), ArtworkUrlCandidates.of("https://example.com/a.png"))
        assertTrue(ArtworkUrlCandidates.of(null).isEmpty())
    }
}

/** Короткое имя для проверок. */
private object ArtworkUrlCandidates {
    fun of(url: String?) = dev.bogjot.music.sources.api.ArtworkUrl.candidates(url)
}
