package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Какие частицы летают в видео. */
enum class ParticleKind(val title: String) {
    NONE("Нет"),
    STARS("Звёзды"),
    SNOW("Снег"),
    BUBBLES("Пузыри"),
    SPARKS("Искры"),
    HEARTS("Сердечки"),
    FIREFLIES("Светлячки"),
}

/**
 * Где находится каждая частица в данный момент.
 *
 * Положение считается прямо из времени (без накопления), поэтому кадры видео можно рисовать
 * в любом порядке. Частицы появляются и исчезают за краем или плавно гаснут — ничего не
 * «выскакивает» и не мигает.
 *
 * [width], [height] — размер слоя в точках; [size] и [speed] — множители (1 — обычные).
 * В [update] кроме времени передаётся «лишнее время» от баса (частицы ускоряются на ударах)
 * и сила баса сейчас (0..1) — частицы чуть подрастают.
 */
class ParticleField(
    val kind: ParticleKind,
    val width: Float,
    val height: Float,
    val count: Int,
    private val size: Float = 1f,
    private val speed: Float = 1f,
    seed: Int = 7,
) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    val radius = FloatArray(count)
    val alpha = FloatArray(count)

    /** Наклон в градусах (для сердечек). */
    val angle = FloatArray(count)

    /** Постоянное случайное число частицы (0..1) — по нему выбирается её цвет. */
    val tone: FloatArray

    /** Масштаб: на кадре 1920 точек по длинной стороне это половина (слой в полразмера). */
    private val unit = max(width, height) / 960f
    private val margin = 40f * unit * max(1f, size)

    private val x0: FloatArray
    private val y0: FloatArray
    private val a: FloatArray
    private val b: FloatArray
    private val c: FloatArray
    private val phase: FloatArray

    init {
        val rnd = Random(seed)
        x0 = FloatArray(count) { rnd.nextFloat() * width }
        y0 = FloatArray(count) { rnd.nextFloat() * (height + 2 * margin) - margin }
        a = FloatArray(count) { rnd.nextFloat() }
        b = FloatArray(count) { rnd.nextFloat() }
        c = FloatArray(count) { rnd.nextFloat() }
        phase = FloatArray(count) { rnd.nextFloat() * TWO_PI }
        tone = FloatArray(count) { rnd.nextFloat() }
    }

    /**
     * Пересчитать частицы на момент [timeSec]. [extraSec] — сколько «лишнего» времени набежало
     * от баса (двигает частицы вперёд), [pulse] — сила баса сейчас (0..1).
     */
    fun update(timeSec: Float, extraSec: Float = 0f, pulse: Float = 0f) {
        val t = timeSec
        val m = (timeSec + extraSec) * speed
        val u = unit
        val p = pulse.coerceIn(0f, 1f)
        for (i in 0 until count) {
            val a = a[i]
            val b = b[i]
            val c = c[i]
            val ph = phase[i]
            angle[i] = 0f
            when (kind) {
                ParticleKind.NONE -> alpha[i] = 0f
                ParticleKind.STARS -> {
                    radius[i] = (0.6f + a * a * 1.8f) * size * u * (1f + 0.15f * p)
                    y[i] = wrap(y0[i] - (3f + b * 10f) * u * m)
                    x[i] = x0[i] + sin(m * 0.25f + ph) * 6f * u
                    val twinkle = 0.5f + 0.5f * sin(t * (0.4f + c * 1.2f) + ph)
                    alpha[i] = (0.2f + 0.55f * twinkle) * (0.85f + 0.15f * p)
                }
                ParticleKind.SNOW -> {
                    radius[i] = (1.2f + a * 2.6f) * size * u
                    // Крупные снежинки ближе — падают быстрее.
                    y[i] = wrap(y0[i] + (12f + a * 20f + b * 10f) * u * m)
                    x[i] = x0[i] + sin(m * (0.5f + c * 0.6f) + ph) * (8f + c * 14f) * u
                    alpha[i] = 0.45f + a * 0.45f
                }
                ParticleKind.BUBBLES -> {
                    radius[i] = (3f + a * 7f) * size * u * (1f + 0.1f * p)
                    y[i] = wrap(y0[i] - (10f + b * 20f) * u * m)
                    x[i] = x0[i] + sin(m * (0.6f + c * 0.5f) + ph) * 10f * u
                    alpha[i] = (0.35f + b * 0.3f) * edgeFade(y[i])
                }
                ParticleKind.SPARKS -> {
                    radius[i] = (0.8f + a * 1.4f) * size * u * (1f + 0.2f * p)
                    val span = height + 2 * margin
                    val life = fraction((y0[i] + margin) / span + (40f + b * 70f) * u * m / span)
                    y[i] = height + margin - life * span
                    x[i] = x0[i] + sin(m * (0.8f + c) + ph) * 14f * u + (c - 0.5f) * life * 60f * u
                    alpha[i] = sin(PI.toFloat() * life).pow(1.2f) * (0.6f + 0.4f * a)
                }
                ParticleKind.HEARTS -> {
                    radius[i] = (4f + a * 5f) * size * u * (1f + 0.12f * p)
                    y[i] = wrap(y0[i] - (12f + b * 18f) * u * m)
                    x[i] = x0[i] + sin(m * (0.5f + c * 0.4f) + ph) * 14f * u
                    angle[i] = sin(m * 0.7f + ph) * 18f
                    alpha[i] = 0.8f * edgeFade(y[i])
                }
                ParticleKind.FIREFLIES -> {
                    radius[i] = (1.4f + a * 1.6f) * size * u
                    x[i] = x0[i] + (sin(m * (0.13f + c * 0.1f) + ph) * 40f + sin(m * (0.31f + a * 0.2f) + 2f * ph) * 18f) * u
                    y[i] = wrap(y0[i] - (2f + b * 4f) * u * m + sin(m * (0.11f + b * 0.1f) + ph + 1f) * 40f * u)
                    val glow = 0.5f + 0.5f * sin(t * (0.6f + c * 1.2f) + ph)
                    alpha[i] = (0.15f + 0.8f * glow * glow) * (0.8f + 0.2f * p) * edgeFade(y[i])
                }
            }
            alpha[i] = alpha[i].coerceIn(0f, 1f)
        }
    }

    /** Вертикаль по кругу: ушла за верхний край — появилась за нижним (и наоборот). */
    private fun wrap(value: Float): Float {
        val span = height + 2 * margin
        return fraction((value + margin) / span) * span - margin
    }

    /** У краёв кадра частица плавно гаснет. */
    private fun edgeFade(y: Float): Float {
        val zone = height * 0.15f
        val distance = min(y + margin, height + margin - y)
        return (distance / zone).coerceIn(0f, 1f)
    }

    private fun fraction(v: Float): Float = v - floor(v)

    companion object {
        private const val TWO_PI = (2 * PI).toFloat()

        /** Сколько частиц для ползунка «Количество» (0..1): 0,5 — около сотни. */
        fun countFor(amount: Float): Int = (5 + 295 * amount.coerceIn(0f, 1f).pow(1.6f)).toInt()

        /** Множитель для ползунков «Размер» и «Скорость» (0..1): 0,5 — обычный, края — в [range] раз меньше/больше. */
        fun scaleFor(value: Float, range: Float): Float = range.pow(2f * value.coerceIn(0f, 1f) - 1f)
    }
}
