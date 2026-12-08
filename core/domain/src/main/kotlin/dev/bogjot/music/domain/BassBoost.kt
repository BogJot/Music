package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Басс-буст без хрипа.
 *
 * 1. «Полка» низких частот (low-shelf, как в студийных эквалайзерах): всё ниже [frequencyHz]
 *    поднимается на [gainDb], выше — не трогается; переход плавный. Считается в double — на низких
 *    частотах float теряет точность и фильтр шумит.
 * 2. Запас громкости: общий уровень опускается на половину подъёма — бас станет громче, а
 *    остальное почти не тише, и пиков меньше.
 * 3. Лимитер с заглядыванием вперёд на 5 мс: если пик всё же вылезает за потолок, громкость
 *    заранее плавно уменьшается ровно настолько, насколько нужно, — без щелчков и треска
 *    (вместо обрезания волны, которое и даёт хрип).
 *
 * Параметры меняются на ходу и плавно (без щелчков при движении ползунка).
 */
class BassBoost {
    /** Подъём баса, дБ (0 — выкл). */
    @Volatile var gainDb: Float = 0f

    /** Граница баса, Гц. */
    @Volatile var frequencyHz: Float = 80f

    private var rate = 0
    private var channels = 0
    private var curGain = 0.0
    private var curFreq = 80.0
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var coefGain = Double.NaN; private var coefFreq = Double.NaN
    private var z1 = DoubleArray(0); private var z2 = DoubleArray(0)

    // Лимитер.
    private var look = 0
    private var delay = FloatArray(0)
    private var peaks = FloatArray(0)
    private var dequeIdx = LongArray(0)
    private var dequeVal = FloatArray(0)
    private var dqHead = 0; private var dqSize = 0
    private var gains = DoubleArray(0)
    private var gainSum = 0.0
    private var lastGain = 1.0
    private var frame = 0L
    private var release = 0.0

    /** Задержка звука (кадров) — время на «заглядывание вперёд». */
    val latencyFrames: Int get() = max(0, look - 1)

    /** Сбросить состояние (перемотка, новая песня). */
    fun reset() {
        z1.fill(0.0); z2.fill(0.0)
        delay.fill(0f); gains.fill(1.0); gainSum = look.toDouble(); lastGain = 1.0
        dqHead = 0; dqSize = 0; frame = 0
        curGain = gainDb.toDouble(); curFreq = frequencyHz.toDouble(); coefGain = Double.NaN
    }

    private fun setup(sampleRate: Int, ch: Int) {
        rate = sampleRate; channels = ch
        z1 = DoubleArray(ch); z2 = DoubleArray(ch)
        look = max(1, (sampleRate * LOOKAHEAD_S).roundToInt())
        delay = FloatArray(look * ch)
        peaks = FloatArray(look)
        dequeIdx = LongArray(look + 1); dequeVal = FloatArray(look + 1)
        gains = DoubleArray(look)
        release = 1.0 - exp(-1.0 / (RELEASE_S * sampleRate))
        reset()
    }

    /** Обработать [frames] кадров (каналы чередуются) на месте. */
    fun process(buf: FloatArray, frames: Int, channelCount: Int, sampleRate: Int) {
        if (sampleRate != rate || channelCount != channels) setup(sampleRate, channelCount)
        val ch = channelCount
        // Сглаживание параметров: за ~60 мс доходят до нового значения.
        val k = 1.0 - exp(-BLOCK / (0.06 * sampleRate))
        var f = 0
        while (f < frames) {
            val n = min(BLOCK, frames - f)
            curGain += (gainDb.toDouble().coerceIn(0.0, MAX_GAIN_DB) - curGain) * k
            curFreq += (frequencyHz.toDouble().coerceIn(MIN_FREQ, MAX_FREQ) - curFreq) * k
            if (abs(curGain) < 1e-4 && gainDb == 0f) curGain = 0.0
            if (curGain != coefGain || curFreq != coefFreq) computeShelf()
            val pre = 10.0.pow(-curGain * HEADROOM_SHARE / 20.0)
            for (i in f until f + n) {
                var peak = 0f
                for (c in 0 until ch) {
                    val idx = i * ch + c
                    var y = buf[idx].toDouble()
                    if (curGain != 0.0) {
                        val x = y
                        y = b0 * x + z1[c]
                        z1[c] = b1 * x - a1 * y + z2[c]
                        z2[c] = b2 * x - a2 * y
                        y *= pre
                    }
                    buf[idx] = y.toFloat()
                    val a = abs(buf[idx])
                    if (a > peak) peak = a
                }
                limit(buf, i, peak)
            }
            f += n
        }
    }

    /** Лимитер для кадра [i]: кладёт его в задержку и отдаёт на его место кадр, пришедший [look]−1 назад. */
    private fun limit(buf: FloatArray, i: Int, peak: Float) {
        val ch = channels
        val n = frame
        // Максимум пиков за последние look кадров (очередь убывающих значений).
        while (dqSize > 0 && dequeVal[(dqHead + dqSize - 1) % dequeVal.size] <= peak) dqSize--
        val tail = (dqHead + dqSize) % dequeVal.size
        dequeIdx[tail] = n; dequeVal[tail] = peak; dqSize++
        while (dequeIdx[dqHead] <= n - look) { dqHead = (dqHead + 1) % dequeVal.size; dqSize-- }
        val maxPeak = dequeVal[dqHead]
        // Нужное ослабление для самого старого кадра окна; отпускание — медленно.
        val target = if (maxPeak > CEILING) CEILING / maxPeak else 1.0
        var g = lastGain + (1.0 - lastGain) * release
        if (target < g) g = target
        lastGain = g
        // Плавное нарастание ослабления: среднее за look кадров (никогда не выше нужного).
        val slot = (n % look).toInt()
        gainSum += g - gains[slot]
        gains[slot] = g
        val smooth = min(1.0, gainSum / look)
        // Обмен с задержкой: выходит кадр n − (look − 1).
        val base = slot * ch
        val outSlot = ((n + 1) % look).toInt() * ch
        for (c in 0 until ch) {
            val idx = i * ch + c
            val x = buf[idx]
            buf[idx] = if (look == 1) (x * smooth).toFloat() else (delay[outSlot + c] * smooth).toFloat()
            delay[base + c] = x
        }
        frame = n + 1
    }

    private fun computeShelf() {
        coefGain = curGain; coefFreq = curFreq
        if (curGain == 0.0) { b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0; return }
        val a = 10.0.pow(curGain / 40.0)
        val w0 = 2 * PI * curFreq / rate
        val cs = cos(w0)
        val alpha = sin(w0) / 2 * sqrt(2.0) // наклон полки S = 1
        val sa = 2 * sqrt(a) * alpha
        val a0 = (a + 1) + (a - 1) * cs + sa
        b0 = a * ((a + 1) - (a - 1) * cs + sa) / a0
        b1 = 2 * a * ((a - 1) - (a + 1) * cs) / a0
        b2 = a * ((a + 1) - (a - 1) * cs - sa) / a0
        a1 = -2 * ((a - 1) + (a + 1) * cs) / a0
        a2 = ((a + 1) + (a - 1) * cs - sa) / a0
    }

    companion object {
        const val MAX_GAIN_DB = 15.0
        const val MIN_FREQ = 30.0
        const val MAX_FREQ = 200.0
        /** Потолок лимитера (−0,3 дБ). */
        const val CEILING = 0.966
        private const val HEADROOM_SHARE = 0.5
        private const val LOOKAHEAD_S = 0.005
        private const val RELEASE_S = 0.12
        private const val BLOCK = 32
    }
}
