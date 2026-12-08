package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Ревёрб — эхо зала, как в студийных плагинах (сеть из 8 линий задержки с обратной связью, FDN).
 *
 * Звук сначала «размывается» цепочкой фильтров-рассеивателей (allpass), потом попадает в 8 линий
 * разной длины; на каждом круге они перемешиваются матрицей Хаусхолдера (энергия не теряется и не
 * растёт) и затухают так, чтобы хвост стих на 60 дБ ровно за [decaySeconds]. В каждой линии —
 * фильтр: высокие гаснут быстрее низких, как в настоящем зале ([damping]). Длины линий чуть
 * «плавают» — без металлического звона. Левый и правый каналы снимаются с линий с разными
 * знаками — эхо объёмное.
 *
 * Громкость эха не зависит от размера зала: при долгом хвосте эхо не становится громче.
 * Параметры меняются плавно; при [mix] = 0 звук проходит без изменений.
 */
class Reverb {
    /** Сколько эха: 0 — нет, 1 — много. */
    @Volatile var mix: Float = 0f

    /** Размер зала 0..1: длина хвоста от ≈0,4 до ≈7 с. */
    @Volatile var size: Float = 0.5f

    /** Глухость 0..1: 0 — яркое эхо (плитка), 1 — мягкое (ковры, дерево). */
    @Volatile var damping: Float = 0.5f

    /** Задержка до эха, мс (в больших залах эхо приходит позже). */
    @Volatile var preDelayMs: Float = 20f

    private var rate = 0
    private var curMix = 0.0
    private var active = false

    private lateinit var lines: Array<FloatArray>
    private val linePos = IntArray(N)
    private val lowpass = DoubleArray(N)
    private val lfoPhase = DoubleArray(N)
    private var lfoStep = DoubleArray(N)
    private var lengths = DoubleArray(N)
    private var targetLengths = DoubleArray(N)
    private var gains = DoubleArray(N)
    private var dampCoef = 0.0
    private var wetNorm = 1.0
    private var builtSize = Float.NaN
    private var builtDamping = Float.NaN

    private lateinit var pre: Array<FloatArray>
    private var prePos = 0
    private lateinit var diffusers: Array<Array<FloatArray>>
    private lateinit var diffPos: Array<IntArray>

    private fun setup(sampleRate: Int) {
        rate = sampleRate
        val maxLen = (BASE_MS.max() * MAX_SCALE * sampleRate / 1000).toInt() + MOD_DEPTH_SAMPLES * 2 + 8
        lines = Array(N) { FloatArray(maxLen) }
        pre = Array(2) { FloatArray((MAX_PRE_MS * sampleRate / 1000).toInt() + 2) }
        diffusers = Array(2) { ch -> Array(DIFF_MS.size) { k -> FloatArray(max(1, (DIFF_MS[k] * (1 + 0.07 * ch) * sampleRate / 1000).roundToInt())) } }
        diffPos = Array(2) { IntArray(DIFF_MS.size) }
        lfoStep = DoubleArray(N) { 2 * PI * (0.31 + 0.137 * it) / sampleRate }
        lengths = DoubleArray(N)
        for (i in 0 until N) lfoPhase[i] = i * 0.9
        builtSize = Float.NaN
        clear()
    }

    /** Стереть хвост (перемотка, новая песня). */
    fun reset() {
        if (rate != 0) clear()
        curMix = mix.toDouble()
    }

    private fun clear() {
        lines.forEach { it.fill(0f) }
        pre.forEach { it.fill(0f) }
        diffusers.forEach { d -> d.forEach { it.fill(0f) } }
        lowpass.fill(0.0)
    }

    private fun build() {
        val s = size.coerceIn(0f, 1f)
        val d = damping.coerceIn(0f, 1f)
        builtSize = s; builtDamping = d
        val scale = MIN_SCALE + (MAX_SCALE - MIN_SCALE) * s
        val t60 = MIN_T60 * (MAX_T60 / MIN_T60).pow(s.toDouble())
        var g2 = 0.0
        for (i in 0 until N) {
            targetLengths[i] = BASE_MS[i] * scale * rate / 1000
            if (lengths[i] == 0.0) lengths[i] = targetLengths[i]
            // За t60 секунд сигнал проходит линию t60·rate/len раз и должен ослабнуть в 1000 раз.
            gains[i] = 10.0.pow(-3.0 * targetLengths[i] / (t60 * rate))
            g2 += gains[i] * gains[i]
        }
        // Затухание высоких: срез от ≈12 кГц (ярко) до ≈2,5 кГц (глухо).
        val cutoff = 12_000.0 * (2_500.0 / 12_000.0).pow(d.toDouble())
        dampCoef = exp(-2 * PI * cutoff / rate)
        // Громкость хвоста при долгом затухании растёт как 1/√(1−g²) — выравниваем.
        wetNorm = sqrt(1 - g2 / N) * WET_LEVEL
    }

    /** Обработать [frames] кадров (каналы чередуются) на месте. */
    fun process(buf: FloatArray, frames: Int, channels: Int, sampleRate: Int) {
        val target = mix.coerceIn(0f, 1f).toDouble()
        if (!active && target <= 0.0) return
        if (sampleRate != rate) setup(sampleRate)
        if (!active) { clear(); active = true; curMix = 0.0 }
        if (size != builtSize || damping != builtDamping) build()
        val k = 1.0 - exp(-1.0 / (0.05 * sampleRate))
        val preLen = pre[0].size
        val preDelay = (preDelayMs.coerceIn(0f, MAX_PRE_MS.toFloat()) * sampleRate / 1000).toInt().coerceIn(0, preLen - 1)
        val v = DoubleArray(N)
        for (f in 0 until frames) {
            curMix += (target - curMix) * k
            val inL = buf[f * channels]
            val inR = if (channels > 1) buf[f * channels + 1] else inL
            // Задержка до эха.
            pre[0][prePos] = inL; pre[1][prePos] = inR
            val rp = (prePos - preDelay + preLen) % preLen
            prePos = (prePos + 1) % preLen
            val dl = diffuse(0, pre[0][rp].toDouble())
            val dr = diffuse(1, pre[1][rp].toDouble())
            // Чтение линий (длина чуть плавает) и затухание высоких.
            for (i in 0 until N) {
                // Размер зала меняется плавно (без щелчков).
                lengths[i] += (targetLengths[i] - lengths[i]) * k
                lfoPhase[i] += lfoStep[i]
                if (lfoPhase[i] > 2 * PI) lfoPhase[i] -= 2 * PI
                val delay = lengths[i] + MOD_DEPTH_SAMPLES * sin(lfoPhase[i])
                val line = lines[i]
                var r = linePos[i] - delay
                if (r < 0) r += line.size
                val ri = floor(r).toInt()
                val fr = r - ri
                val a = line[ri % line.size]
                val b = line[(ri + 1) % line.size]
                val x = a + (b - a) * fr
                lowpass[i] = x * (1 - dampCoef) + lowpass[i] * dampCoef
                v[i] = lowpass[i] * gains[i]
            }
            // Выход: левый и правый — с разными знаками линий.
            var outL = 0.0; var outR = 0.0
            for (i in 0 until N) { outL += v[i] * SIGN_L[i]; outR += v[i] * SIGN_R[i] }
            // Перемешивание (Хаусхолдер: v − 2/N·Σv) и вход.
            var sum = 0.0
            for (i in 0 until N) sum += v[i]
            sum *= 2.0 / N
            for (i in 0 until N) {
                val input = if (i % 2 == 0) dl else dr
                val line = lines[i]
                line[linePos[i]] = (v[i] - sum + input * IN_GAIN).toFloat()
                linePos[i] = (linePos[i] + 1) % line.size
            }
            val wet = curMix * wetNorm
            val dry = 1.0 - DRY_DUCK * curMix
            buf[f * channels] = (inL * dry + outL * wet).toFloat()
            if (channels > 1) buf[f * channels + 1] = (inR * dry + outR * wet).toFloat()
            for (c in 2 until channels) buf[f * channels + c] = (buf[f * channels + c] * dry).toFloat()
        }
        // Эхо выключили и оно стихло — дальше не считаем.
        if (target <= 0.0 && curMix < 1e-4) { active = false; curMix = 0.0 }
    }

    private fun diffuse(ch: Int, x: Double): Double {
        var s = x
        val d = diffusers[ch]
        val p = diffPos[ch]
        for (k in d.indices) {
            val buf = d[k]
            val delayed = buf[p[k]].toDouble()
            val w = s + DIFF_GAIN * delayed
            buf[p[k]] = w.toFloat()
            s = delayed - DIFF_GAIN * w
            p[k] = (p[k] + 1) % buf.size
        }
        return s
    }

    companion object {
        private const val N = 8
        /** Длины линий, мс (взаимно простые в отсчётах — эхо без «гула» одной частоты). */
        private val BASE_MS = doubleArrayOf(29.7, 37.1, 41.1, 43.7, 53.3, 59.9, 67.7, 73.1)
        private val DIFF_MS = doubleArrayOf(4.77, 3.59, 12.73, 9.31)
        private const val DIFF_GAIN = 0.62
        private const val MIN_SCALE = 0.55
        private const val MAX_SCALE = 1.6
        private const val MIN_T60 = 0.4
        private const val MAX_T60 = 7.0
        private const val MAX_PRE_MS = 200.0
        private const val MOD_DEPTH_SAMPLES = 6
        private const val IN_GAIN = 0.5
        private const val WET_LEVEL = 1.4
        /** Чем больше эха, тем чуть тише исходный звук — общая громкость почти не растёт. */
        private const val DRY_DUCK = 0.3
        private val SIGN_L = doubleArrayOf(1.0, -1.0, 1.0, 1.0, -1.0, 1.0, -1.0, -1.0)
        private val SIGN_R = doubleArrayOf(1.0, 1.0, -1.0, 1.0, 1.0, -1.0, -1.0, 1.0)
    }
}
