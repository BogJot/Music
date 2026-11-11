package dev.bogjot.music.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

/**
 * Высота полосок с учётом «Силы» и силы по частотам.
 *
 * Обычная высота — 1. Полоски, которые сейчас **громче остальных** (их частота «главная»
 * в этот момент), при силе больше обычной могут выпрыгнуть выше — до [reach] (например, до
 * названия песни над полосой). Остальные почти не меняются. При обычной силе (×1) и силе
 * частот 100 % полоски точно такие же, как раньше.
 */
object BarBoost {

    /**
     * [levels] — высоты полосок 0..1, [gains] — сила частоты каждой полоски (0..2, null — все 100 %),
     * [strength] — общая сила (×0,25..×4, 1 — как есть), [reach] — до какой высоты можно допрыгнуть
     * (1 — не выше обычного). Результат пишется в [out] и возвращается.
     */
    fun heights(
        levels: FloatArray,
        gains: FloatArray?,
        strength: Float,
        reach: Float,
        out: FloatArray = FloatArray(levels.size),
    ): FloatArray {
        val n = levels.size
        var sum = 0f
        var boosted = false
        for (i in 0 until n) {
            val gain = gains?.getOrNull(i) ?: 1f
            val base = if (gain == 1f) levels[i].coerceIn(0f, 1f) else BandGains.apply(levels[i], gain)
            out[i] = base
            sum += base
            if (strength * max(gain, 1f) > 1f) boosted = true
        }
        val down = min(strength, 1f)
        if (!boosted) {
            if (down < 1f) for (i in 0 until n) out[i] *= down
            return out
        }
        val mean = if (n > 0) sum / n else 0f
        for (i in 0 until n) {
            val base = out[i]
            val gain = gains?.getOrNull(i) ?: 1f
            val extra = max(strength * max(gain, 1f) - 1f, 0f)
            // Насколько полоска громче остальных: вдвое громче среднего — «главная».
            val dominance = ((base - mean) / max(mean, 0.1f)).coerceIn(0f, 1f)
            val weight = max(dominance, 0.5f * base * base)
            out[i] = limit(base * down * (1f + extra * weight), reach)
        }
        return out
    }

    /** До 1 — как есть; выше — плавно упирается в [reach]. */
    fun limit(value: Float, reach: Float): Float = when {
        value <= 1f -> max(value, 0f)
        reach <= 1f -> 1f
        else -> 1f + (reach - 1f) * tanh((value - 1f) / (reach - 1f) * KNEE)
    }

    /** Чем больше, тем быстрее полоска упирается в потолок (1,3 — уже на ×2 почти у потолка). */
    private const val KNEE = 1.3f
}
