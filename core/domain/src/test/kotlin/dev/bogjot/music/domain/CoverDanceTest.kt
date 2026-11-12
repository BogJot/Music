package dev.bogjot.music.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class CoverDanceTest {

    private val rate = 44_100
    private val fps = 60

    /**
     * 6 секунд: бочка на каждые полсекунды, тарелки (шипящий шум) ровно между ними
     * и тихий ровный аккорд, чтобы музыка не обрывалась в тишину.
     */
    private fun song(seconds: Int = 6): FloatArray {
        val noise = java.util.Random(7)
        var previous = 0.0
        return FloatArray(rate * seconds) { i ->
            val t = i.toDouble() / rate
            val sinceKick = t % 0.5
            val kick = 0.8 * exp(-sinceKick * 14) * sin(2 * PI * 55 * sinceKick)
            val sinceHat = (t + 0.25) % 0.5
            val white = noise.nextGaussian()
            // Разность соседних отсчётов — грубый фильтр высоких частот: остаётся «тс».
            val hiss = white - previous
            previous = white
            val hat = 0.25 * exp(-sinceHat * 40) * hiss
            val pad = 0.05 * sin(2 * PI * 330 * t)
            (kick + hat + pad).toFloat()
        }
    }

    private fun analyze(samples: FloatArray): Spectrum {
        val a = SpectrumAnalyzer(rate, fps, bars = 48, mirrored = true)
        a.push(samples)
        return a.finish()
    }

    @Test
    fun spectrumKeepsRawBandsWithFrequencies() {
        val s = analyze(song(2))
        assertEquals(s.bars.size, s.bands.size)
        assertEquals(24, s.bandHz.size)
        assertTrue(s.bands.all { it.size == 24 })
        // Частоты растут от ~40 Гц до ~12 кГц.
        assertTrue(s.bandHz.toList().zipWithNext().all { (a, b) -> b > a })
        assertTrue(s.bandHz.first() in 30f..80f && s.bandHz.last() in 8_000f..14_000f)
    }

    @Test
    fun beatJumpsOnKicksAndCymbalsOnHats() {
        val s = analyze(song())
        val beat = CoverDance.track(s.bands, s.bandHz, 0f, 150f, fps)
        val hats = CoverDance.track(s.bands, s.bandHz, 5_000f, 16_000f, fps)
        assertEquals(s.bands.size, beat.size)

        fun peakAfter(curve: FloatArray, second: Double): Float {
            val start = (second * fps).toInt()
            return (start until start + (0.1 * fps).toInt()).maxOf { curve[it] }
        }
        for (k in 2..10) {
            val kick = k * 0.5
            val hat = kick + 0.25
            val onKick = peakAfter(beat, kick)
            val beatOnHat = peakAfter(beat, hat)
            val hatsOnHat = peakAfter(hats, hat)
            val hatsOnKick = peakAfter(hats, kick)
            assertTrue("бит на бочке $kick: $onKick", onKick > 0.75f)
            assertTrue("бит на тарелке $hat: $beatOnHat", beatOnHat < onKick * 0.5f)
            assertTrue("тарелки на тарелке $hat: $hatsOnHat", hatsOnHat > 0.75f)
            assertTrue("тарелки на бочке $kick: $hatsOnKick", hatsOnKick < hatsOnHat * 0.5f)
        }
    }

    @Test
    fun jumpIsFastAndSettlesQuickly() {
        val s = analyze(song())
        val beat = CoverDance.track(s.bands, s.bandHz, 0f, 150f, fps)
        for (k in 2..10) {
            val start = (k * 0.5 * fps).toInt()
            val window = start until start + (0.4 * fps).toInt()
            val peak = window.maxBy { beat[it] }
            // Быстро: самая высокая точка — не позже чем через 0,06 с после удара, и высоко.
            assertTrue("удар $k: пик через ${(peak - start) * 1000 / fps} мс", peak - start <= (0.06 * fps).toInt())
            assertTrue("удар $k: высота ${beat[peak]}", beat[peak] > 0.85f && beat[peak] < 1.3f)
            // И быстро назад: через 0,15 с — меньше половины, без провала вниз.
            val later = beat[start + (0.15 * fps).toInt()]
            assertTrue("удар $k: через 0,15 с $later", later < beat[peak] * 0.5f)
            assertTrue(window.all { beat[it] > -0.3f })
        }
    }

    @Test
    fun smoothIsSlowerAndWithoutBounce() {
        val s = analyze(song())
        val sharp = CoverDance.track(s.bands, s.bandHz, 0f, 150f, fps)
        val soft = CoverDance.track(s.bands, s.bandHz, 0f, 150f, fps, smooth = 1f)
        fun jerk(c: FloatArray) = (1 until c.size).sumOf { abs(c[it] - c[it - 1]).toDouble() }
        assertTrue("плавно ${jerk(soft)} < резко ${jerk(sharp)}", jerk(soft) < jerk(sharp) * 0.7)
        val tail = soft.copyOfRange(fps, soft.size)
        assertTrue("без отскока ${tail.min()}", tail.all { it > -0.05f })
        assertTrue("но прыгает ${tail.max()}", tail.max() > 0.3f)
    }

    @Test
    fun steadyHumDoesNotShake() {
        // Ровный бас без ударов: обложка стоит.
        val hum = FloatArray(rate * 4) { i -> (0.6 * sin(2 * PI * 60 * i / rate)).toFloat() }
        val s = analyze(hum)
        val beat = CoverDance.track(s.bands, s.bandHz, 0f, 150f, fps)
        // Без первой секунды (звук начался — это удар) и последних кадров (запись обрывается).
        val settled = beat.copyOfRange(fps, beat.size - 3)
        assertTrue("макс ${settled.max()}", settled.all { abs(it) < 0.15f })
    }

    @Test
    fun silenceStaysStill() {
        val s = analyze(FloatArray(rate * 2))
        val beat = CoverDance.track(s.bands, s.bandHz, 0f, 150f, fps)
        assertTrue(beat.all { abs(it) < 1e-3f })
    }

    @Test
    fun previewInstrumentsDanceDifferentlyAndLoopSmoothly() {
        val preview = PreviewMusic.generate(30, 48)
        assertEquals(preview.bars.size, preview.bands.size)
        val ranges = mapOf(
            "бит" to (0f to 150f),
            "барабаны" to (120f to 400f),
            "гитара" to (300f to 2_000f),
            "голос" to (700f to 3_500f),
            "тарелки" to (5_000f to 16_000f),
            "вся песня" to (0f to 20_000f),
        )
        val curves = ranges.mapValues { (_, r) ->
            CoverDance.track(preview.bands, preview.bandHz, r.first, r.second, 30, loop = true)
        }
        for ((name, c) in curves) {
            val jumps = (1 until c.size - 1).count { c[it] > 0.6f && c[it] >= c[it - 1] && c[it] > c[it + 1] }
            assertTrue("$name: прыжков $jumps", jumps >= 4)
            // По кругу без шва: ритм превью повторяется каждые 4 с, поэтому переход «конец → начало»
            // должен выглядеть так же, как переход на 4-й секунде.
            val n = c.size
            val half = n / 2
            val worst = (-10 until 10).maxOf { k -> abs(c[(k + n) % n] - c[half + k]) }
            assertTrue("$name: шов, расхождение $worst", worst < 0.15f)
        }
        // Бит и тарелки прыгают в разное время.
        val beat = curves.getValue("бит")
        val hats = curves.getValue("тарелки")
        val together = beat.indices.count { beat[it] > 0.6f && hats[it] > 0.6f }
        val beatHigh = beat.count { it > 0.6f }
        assertTrue("вместе $together из $beatHigh", together < beatHigh / 3)
    }

    @Test
    fun bandsInPicksNearestWhenRangeIsEmpty() {
        val hz = floatArrayOf(50f, 100f, 200f, 400f)
        assertEquals(listOf(1, 2), CoverDance.bandsIn(hz, 90f, 250f))
        assertEquals(listOf(3), CoverDance.bandsIn(hz, 5_000f, 16_000f))
    }
}
