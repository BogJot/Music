package dev.bogjot.music.domain

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Сила полосок видео по частотам: бас, низкие, голос, высокие.
 *
 * 1 — как есть, 0 — полоски этих частот почти не двигаются, 2 — прыгают заметно выше
 * (но не выше потолка). Между полосами — плавный переход, без ступенек.
 */
data class BandGains(
    val bass: Float = 1f,
    val low: Float = 1f,
    val voice: Float = 1f,
    val high: Float = 1f,
) {
    /** Множитель для частоты [hz]. */
    fun gainAt(hz: Float): Float {
        val x = ln(max(hz, 1f))
        val values = floatArrayOf(bass, low, voice, high)
        if (x <= CENTERS[0]) return values[0]
        for (i in 1 until CENTERS.size) {
            if (x <= CENTERS[i]) {
                val t = (x - CENTERS[i - 1]) / (CENTERS[i] - CENTERS[i - 1])
                val s = t * t * (3f - 2f * t)
                return values[i - 1] + (values[i] - values[i - 1]) * s
            }
        }
        return values.last()
    }

    /** Множитель для каждой полоски (раскладка как у [SpectrumAnalyzer] с теми же параметрами). */
    fun forBars(bars: Int, mirrored: Boolean): FloatArray {
        val hz = SpectrumAnalyzer.barFrequencies(bars, mirrored)
        return FloatArray(bars) { gainAt(hz[it]) }
    }

    companion object {
        /** Самая большая сила (на ползунке — 200 %). */
        const val MAX = 2f

        /** Середины полос (натуральный логарифм частоты): бас ~70 Гц, низкие ~250, голос ~1100, высокие ~5500. */
        private val CENTERS = floatArrayOf(70f, 250f, 1100f, 5500f).map { ln(it) }.toFloatArray()

        /**
         * Высота полоски [level] (0..1) с силой [gain]. Слабее 1 — просто ниже; сильнее 1 —
         * выше, но плавно упирается в 1 (полоски не превращаются в стену).
         */
        fun apply(level: Float, gain: Float): Float {
            val l = level.coerceIn(0f, 1f)
            return if (gain <= 1f) l * max(gain, 0f) else 1f - (1f - l).pow(gain)
        }
    }
}
