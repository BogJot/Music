package dev.bogjot.music.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ParticleVarietyTest {

    private val kinds = ParticleKind.entries.filter { it != ParticleKind.NONE }

    @Test
    fun usualSettingsKeepParticlesExactlyAsBefore() {
        for (kind in kinds) {
            val before = ParticleField(kind, 540f, 960f, count = 80, size = 1.7f, speed = 2f)
            val now = ParticleField(kind, 540f, 960f, count = 80, size = 1.7f, speed = 2f, variety = 1f, extent = 0f)
            before.update(3.7f, 0.2f, 0.5f)
            now.update(3.7f, 0.2f, 0.5f)
            assertArrayEquals("$kind x", before.x, now.x, 0f)
            assertArrayEquals("$kind y", before.y, now.y, 0f)
            assertArrayEquals("$kind радиус", before.radius, now.radius, 1e-4f)
            assertArrayEquals("$kind прозрачность", before.alpha, now.alpha, 0f)
        }
    }

    private fun spread(kind: ParticleKind, variety: Float): Float {
        val f = ParticleField(kind, 540f, 960f, count = 150, variety = variety)
        f.update(1f)
        return f.radius.max() / f.radius.min()
    }

    @Test
    fun varietyGoesFromSameSizeToVeryDifferent() {
        for (kind in kinds) {
            assertEquals("$kind: без разброса все одинаковые", 1f, spread(kind, 0f), 1e-4f)
            val usual = spread(kind, 1f)
            val wide = spread(kind, ParticleField.varietyFor(1f))
            assertTrue("$kind: обычный разброс $usual", usual > 1.3f)
            assertTrue("$kind: большой разброс $wide > $usual", wide > usual * 1.5f)
        }
        assertEquals(0f, ParticleField.varietyFor(0f), 0f)
        assertEquals(1f, ParticleField.varietyFor(0.5f), 0f)
        assertEquals(2.5f, ParticleField.varietyFor(1f), 1e-6f)
    }

    @Test
    fun bigGlowingParticlesNeverPop() {
        val width = 540f
        val height = 960f
        val extent = 8.5f
        for (kind in kinds) {
            val field = ParticleField(kind, width, height, count = 100, size = 5f, speed = 4f, variety = 2.5f, extent = extent)
            field.update(0f)
            var py = field.y.copyOf()
            var px = field.x.copyOf()
            var pa = field.alpha.copyOf()
            var pr = field.radius.copyOf()
            for (frame in 1..60 * 20) {
                val t = frame / 60f
                field.update(t)
                for (i in 0 until field.count) {
                    val moved = abs(field.x[i] - px[i]) + abs(field.y[i] - py[i])
                    if (moved > 60f) {
                        // Перескок — только когда частица вместе с ореолом за краем или погасла.
                        val haloBefore = pr[i] * extent
                        val haloAfter = field.radius[i] * extent
                        val hiddenBefore = pa[i] < 0.03f || py[i] < -haloBefore || py[i] > height + haloBefore
                        val hiddenAfter = field.alpha[i] < 0.03f || field.y[i] < -haloAfter || field.y[i] > height + haloAfter
                        assertTrue("$kind: частица $i выскочила на кадре $frame", hiddenBefore && hiddenAfter)
                    }
                }
                px = field.x.copyOf()
                py = field.y.copyOf()
                pa = field.alpha.copyOf()
                pr = field.radius.copyOf()
            }
        }
    }
}
