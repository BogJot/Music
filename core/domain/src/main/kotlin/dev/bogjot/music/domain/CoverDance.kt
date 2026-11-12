package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * «Танец» обложки под выбранные частоты (бочка, барабаны, гитара, голос, тарелки…).
 *
 * Слушаем не громкость, а **удары** — резкое усиление звука в нужных частотах (как это делают
 * программы, которые ищут бит). На каждом ударе обложка за пару сотых секунды подпрыгивает почти
 * до 1, быстро возвращается и чуть-чуть «отскакивает» ниже 0 — как резиновая. Ровный гул не
 * качает её, а тихие места дают маленькие прыжки.
 */
object CoverDance {

    /**
     * Прыжки по кадрам для частот [fromHz]..[toHz]: обычно 0, на ударе — до ~1,
     * после удара — небольшой отскок (до ~−0,3).
     *
     * [levels] — громкость частотных полос в дБ по кадрам ([Spectrum.bands]), [bandHz] — частоты
     * полос, [fps] — кадров в секунду. [loop] — данные повторяются по кругу (превью): конец плавно
     * переходит в начало. [smooth] 0..1: 0 — резкие короткие прыжки с отскоком, 1 — мягкое
     * «дыхание»: медленный спад и пружинка без отскока.
     */
    fun track(
        levels: List<FloatArray>,
        bandHz: FloatArray,
        fromHz: Float,
        toHz: Float,
        fps: Int,
        loop: Boolean = false,
        smooth: Float = 0f,
    ): FloatArray {
        val n = levels.size
        if (n == 0 || bandHz.isEmpty() || fps <= 0) return FloatArray(n)
        val picked = bandsIn(bandHz, fromHz, toHz).filter { b -> levels.all { it.size > b } }
        if (picked.isEmpty()) return FloatArray(n)
        val k = smooth.coerceIn(0f, 1f)
        val decayMs = DECAY_MS + (SMOOTH_DECAY_MS - DECAY_MS) * k
        val springHz = SPRING_HZ + (SMOOTH_SPRING_HZ - SPRING_HZ) * k
        val damping = DAMPING + (SMOOTH_DAMPING - DAMPING) * k
        return spring(
            envelope(hits(onsets(levels, picked, fps, loop), fps, loop), fps, loop, decayMs),
            fps, loop, springHz, damping,
        )
    }

    /** Полосы, которые попадают в [fromHz]..[toHz]; если ни одна — ближайшая к середине. */
    fun bandsIn(bandHz: FloatArray, fromHz: Float, toHz: Float): List<Int> {
        val inside = bandHz.indices.filter { bandHz[it] in fromHz..toHz }
        if (inside.isNotEmpty()) return inside
        val mid = ln(sqrt(max(fromHz, 1f).toDouble() * max(toHz, 1f)))
        return listOf(bandHz.indices.minBy { abs(ln(max(bandHz[it], 1f).toDouble()) - mid) })
    }

    /**
     * Сила «ударов» по кадрам (0 и выше): насколько выросла громкость полос за ~35 мс (в дБ,
     * только рост), с поправкой на то, насколько громко сейчас звучат эти частоты.
     */
    private fun onsets(levels: List<FloatArray>, picked: List<Int>, fps: Int, loop: Boolean): FloatArray {
        val n = levels.size
        val lag = max(1, (fps * ONSET_LAG_MS / 1000f).roundToInt())
        // Тишина не должна давать «удар» в 150 дБ: всё ниже (самое громкое − 60 дБ) — как −60 дБ.
        var loudest = -Float.MAX_VALUE
        for (f in 0 until n) for (b in picked) loudest = max(loudest, levels[f][b])
        val floor = loudest - FLOOR_DB
        fun level(f: Int, b: Int): Float = max(levels[f][b], floor)

        val mean = FloatArray(n) { f -> picked.sumOf { level(f, it).toDouble() }.toFloat() / picked.size }
        val top = percentile(mean, 0.98f)
        val flux = FloatArray(n)
        for (f in 0 until n) {
            val p = when {
                f >= lag -> f - lag
                loop -> f - lag + n
                else -> -1
            }
            if (p < 0 || p >= n) continue
            var sum = 0f
            for (b in picked) sum += max(0f, level(f, b) - level(p, b))
            // Тихие места (на 24 дБ тише самых громких) почти не качают.
            val gate = ((mean[f] - (top - GATE_DB)) / GATE_DB).coerceIn(0f, 1f)
            flux[f] = sum / picked.size * gate
        }
        return flux
    }

    /**
     * Удары 0..1: сила удара относительно самых сильных ударов песни и относительно того, что
     * было последние ~0,4 с (в плотной музыке мелкая дробь не должна сливаться в сплошную тряску).
     */
    private fun hits(flux: FloatArray, fps: Int, loop: Boolean): FloatArray {
        val n = flux.size
        // Сильный удар — как самые сильные 3 % ударов песни, но не меньше 2 дБ (иначе в ровном
        // гуле дрожь на десятые доли дБ раскачивала бы обложку).
        val scale = max(percentile(flux, 0.97f), MIN_STRONG_DB)
        val x = FloatArray(n) { flux[it] / scale }
        val window = max(1, (fps * HISTORY_MS / 1000f).roundToInt())
        val result = FloatArray(n)
        var sum = 0f
        var count = 0
        // В превью (по кругу) история в начале берётся из конца.
        if (loop) {
            for (k in 1..min(window, n)) sum += x[n - k]
            count = min(window, n)
        }
        for (f in 0 until n) {
            val local = if (count > 0) sum / count else 0f
            val v = ((x[f] - LOCAL_SHARE * local - THRESHOLD) / (1f - THRESHOLD)).coerceIn(0f, 1f)
            result[f] = v
            sum += x[f]
            count++
            if (count > window) {
                val out = f - window
                sum -= if (out >= 0) x[out] else x[out + n]
                count = window
            }
        }
        return result
    }

    /** Мгновенный подъём на ударе и быстрое затухание (~0,11 с). */
    private fun envelope(hits: FloatArray, fps: Int, loop: Boolean, decayMs: Float): FloatArray {
        val n = hits.size
        val decay = exp(-1000f / fps / decayMs)
        val result = FloatArray(n)
        var e = 0f
        repeat(if (loop) 2 else 1) {
            for (f in 0 until n) {
                e = max(hits[f], e * decay)
                result[f] = e
            }
        }
        return result
    }

    /**
     * Пружинка: обложка догоняет удар почти сразу, немного перелетает и отскакивает обратно —
     * так движение выглядит живым, а не дёрганым.
     */
    private fun spring(target: FloatArray, fps: Int, loop: Boolean, springHz: Float, damping: Float): FloatArray {
        val n = target.size
        val steps = max(1, ceil(SUBSTEP_HZ / fps).toInt())
        val dt = 1f / fps / steps
        val omega = 2f * PI.toFloat() * springHz
        val result = FloatArray(n)
        var y = 0f
        var v = 0f
        repeat(if (loop) 2 else 1) {
            for (f in 0 until n) {
                val goal = target[f]
                repeat(steps) {
                    val a = omega * omega * (goal - y) - 2f * damping * omega * v
                    v += a * dt
                    y += v * dt
                }
                result[f] = y
            }
        }
        return result
    }

    private fun percentile(values: FloatArray, share: Float): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.copyOf()
        sorted.sort()
        return sorted[((sorted.size - 1) * share).toInt()]
    }

    /** С каким кадром сравниваем громкость: ~35 мс назад (удар растягивается на пару кадров). */
    private const val ONSET_LAG_MS = 35f
    private const val FLOOR_DB = 60f
    private const val MIN_STRONG_DB = 2f
    private const val GATE_DB = 24f
    private const val HISTORY_MS = 400f
    /** Какая доля «фона» последних 0,4 с вычитается из удара. */
    private const val LOCAL_SHARE = 0.5f
    /** Совсем слабые удары (меньше 15 % от сильных) не качают. */
    private const val THRESHOLD = 0.15f
    private const val DECAY_MS = 90f
    private const val SPRING_HZ = 8f
    /** Меньше 1 — с отскоком: на ударе обложка чуть «перелетает» (на ~5 %) и сразу возвращается. */
    private const val DAMPING = 0.32f
    /** При самой большой плавности: спад ~0,45 с, медленная пружинка без отскока. */
    private const val SMOOTH_DECAY_MS = 450f
    private const val SMOOTH_SPRING_HZ = 2.5f
    private const val SMOOTH_DAMPING = 1f
    private const val SUBSTEP_HZ = 240f
}
