package dev.bogjot.music.domain

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class AudioOffsetTest {
    private val rate = 16_000

    /** «Голос»: слоги разной высоты и длины с паузами. */
    private fun voice(seconds: Double, seed: Int): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray((seconds * rate).toInt())
        var pos = rnd.nextInt(rate / 4)
        while (pos < out.size) {
            val len = rate / 10 + rnd.nextInt(rate / 2)
            val hz = 180.0 + rnd.nextDouble() * 250
            for (i in 0 until len) {
                if (pos + i >= out.size) break
                val env = sin(PI * i / len)
                var s = 0.0
                for (h in 1..6) s += sin(2 * PI * hz * h * (pos + i) / rate) / h
                out[pos + i] += (0.25 * env * s).toFloat()
            }
            pos += len + rnd.nextInt(rate / 3)
        }
        return out
    }

    /** «Музыка»: бочка каждые полсекунды, аккорд и шум — громче голоса. */
    private fun music(seconds: Double): FloatArray {
        val rnd = Random(7)
        return FloatArray((seconds * rate).toInt()) { i ->
            val t = i.toDouble() / rate
            val beat = t % 0.5
            val kick = if (beat < 0.12) sin(2 * PI * 60 * beat) * (1 - beat / 0.12) else 0.0
            val chord = (sin(2 * PI * 220 * t) + sin(2 * PI * 277 * t) + sin(2 * PI * 330 * t)) * 0.15
            (0.6 * kick + chord + (rnd.nextFloat() - 0.5) * 0.1).toFloat()
        }
    }

    @Test
    fun findsWhereAcapellaSitsInTheSong() {
        val v = voice(60.0, 1)
        val shift = (7.31 * rate).toInt()
        val song = music(70.0)
        for (i in v.indices) if (i + shift < song.size) song[i + shift] += v[i]
        val r = AudioOffset.find(song, v, rate)
        assertNotNull(r)
        assertTrue("offset ${r!!.offsetMs}", abs(r.offsetMs - 7_310) <= 2)
    }

    @Test
    fun acapellaWithLongerIntroGivesNegativeShift() {
        val v = voice(50.0, 2)
        val intro = (12.5 * rate).toInt()
        // В песне голос с 3-й секунды, у акапеллы перед ним 12,5 с тишины (другое вступление).
        val song = music(55.0)
        val start = 3 * rate
        for (i in v.indices) if (i + start < song.size) song[i + start] += v[i]
        val part = FloatArray(intro + v.size).also { v.copyInto(it, intro) }
        val r = AudioOffset.find(song, part, rate)
        assertNotNull(r)
        assertTrue("offset ${r!!.offsetMs}", abs(r.offsetMs - (3_000 - 12_500)) <= 2)
    }

    @Test
    fun acapellaFromAnotherSourceStillFoundRoughly() {
        // Волны не совпадают (другая обработка — здесь просто другой тембр), но слоги те же.
        val v = voice(60.0, 5)
        val song = music(70.0)
        val shift = (4.2 * rate).toInt()
        for (i in v.indices) if (i + shift < song.size) song[i + shift] += v[i]
        val other = FloatArray(v.size) { i -> if (i == 0) 0f else (v[i] - 0.9f * v[i - 1]) * 2f }
        val r = AudioOffset.find(song, other, rate)
        assertNotNull(r)
        assertTrue("offset ${r!!.offsetMs}", abs(r.offsetMs - 4_200) <= 60)
    }

    @Test
    fun otherSongDoesNotMatch() {
        val song = music(60.0).also { m -> voice(55.0, 3).forEachIndexed { i, x -> m[i] += x } }
        val other = voice(55.0, 4)
        assertNull(AudioOffset.find(song, other, rate))
    }
}
