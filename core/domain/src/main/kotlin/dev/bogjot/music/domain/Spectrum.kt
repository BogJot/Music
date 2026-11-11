package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Результат разбора песни для видео: для каждого кадра — высота каждой полоски (0..1)
 * и сила баса (0..1; плавный «удар» на каждую бочку).
 *
 * [bands] — «сырая» громкость каждой частотной полосы по кадрам (дБ, без сглаживания), [bandHz] —
 * середина каждой полосы в герцах. По ним обложка «танцует» под нужный инструмент ([CoverDance]).
 */
class Spectrum(
    val bars: List<FloatArray>,
    val bass: FloatArray,
    val bands: List<FloatArray> = emptyList(),
    val bandHz: FloatArray = FloatArray(0),
)

/**
 * Полоски и бас для видео.
 *
 * Звук режется на окна по кадрам видео; для окна считается спектр (FFT). Полоски — частотные
 * полосы; чем громче звук в полосе, тем выше полоска. Каждая полоса приводится к своей шкале
 * по всей песне, поэтому двигаются все полоски, а не только басовые.
 *
 * Бас (40–150 Гц) считается отдельно: резкий рост громкости даёт «удар», который быстро
 * нарастает и плавно спадает. Удар подбрасывает полоски (сильнее всего — басовые) и
 * отдаётся в [Spectrum.bass] — по нему видео «качает» картинку.
 *
 * [mirrored] — басы в середине, высокие по краям (зеркально); иначе слева направо.
 *
 * Использование: [push] — моно-сэмплы по мере декодирования, в конце [finish].
 */
class SpectrumAnalyzer(
    private val sampleRate: Int,
    private val fps: Int,
    private val bars: Int,
    private val fftSize: Int = 2048,
    private val mirrored: Boolean = false,
) {
    init {
        require(fftSize > 0 && fftSize and (fftSize - 1) == 0) { "fftSize должен быть степенью двойки" }
        require(sampleRate > 0 && fps > 0 && bars > 0)
    }

    /** Сколько разных частотных полос (в зеркальном режиме каждая рисуется дважды). */
    private val bands = if (mirrored) (bars + 1) / 2 else bars

    /** Последние [fftSize] сэмплов (кольцевой буфер). */
    private val ring = FloatArray(fftSize)
    private var written = 0L

    /** Номер следующего кадра и сэмпл, на котором его окно заканчивается. */
    private var nextFrame = 0L
    private var nextEnd = windowEnd(0)

    private val window = FloatArray(fftSize) { i -> (0.5 - 0.5 * cos(2 * PI * i / (fftSize - 1))).toFloat() }
    private val windowSum = window.sum()
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)

    /** Границы полос в номерах FFT-корзин: полоса b — корзины [edges[b], edges[b+1]). */
    private val edges = IntArray(bands + 1).also { e ->
        val binHz = sampleRate.toDouble() / fftSize
        val top = min(MAX_HZ, sampleRate / 2.0 * 0.95)
        for (b in 0..bands) {
            val hz = MIN_HZ * (top / MIN_HZ).pow(b.toDouble() / bands)
            e[b] = (hz / binHz).roundToInt().coerceIn(1, fftSize / 2 - 1)
        }
        for (b in 1..bands) if (e[b] <= e[b - 1]) e[b] = min(e[b - 1] + 1, fftSize / 2)
    }

    /** Поправка на то, что в музыке высокие частоты тише: +3 дБ на октаву от 200 Гц. */
    private val tiltDb = FloatArray(bands) { b ->
        val centerHz = (edges[b] + edges[b + 1]) / 2.0 * sampleRate / fftSize
        (3.0 * ln(max(centerHz, 200.0) / 200.0) / ln(2.0)).toFloat()
    }

    /** Корзины баса: [bassFrom, bassTo). */
    private val bassFrom = (BASS_MIN_HZ * fftSize / sampleRate).roundToInt().coerceAtLeast(1)
    private val bassTo = max((BASS_MAX_HZ * fftSize / sampleRate).roundToInt(), bassFrom + 1)

    /** Сырые уровни в дБ: кадр за кадром по [bands] значений, и бас. */
    private val levels = ArrayList<FloatArray>()
    private val bassLevels = ArrayList<Float>()

    fun push(mono: FloatArray, count: Int = mono.size) {
        for (i in 0 until count) {
            ring[(written % fftSize).toInt()] = mono[i]
            written++
            if (written == nextEnd) analyzeFrame()
        }
    }

    /** Все кадры: их столько, сколько длится звук × fps. */
    fun finish(): Spectrum {
        val frames = ((written * fps + sampleRate - 1) / sampleRate).toInt()
        while (nextFrame < frames) {
            // Хвост: дополняем тишиной до конца окна последних кадров.
            ring[(written % fftSize).toInt()] = 0f
            written++
            if (written == nextEnd) analyzeFrame()
        }
        val count = min(frames, levels.size)
        val bass = bassEnvelope(count)
        return Spectrum(shapeBars(count, bass), bass, levels.subList(0, count).toList(), bandCenters())
    }

    /** Середина каждой полосы в герцах (среднее геометрическое её краёв). */
    private fun bandCenters(): FloatArray {
        val binHz = sampleRate.toDouble() / fftSize
        return FloatArray(bands) { b -> (sqrt(edges[b].toDouble() * max(edges[b + 1], edges[b] + 1)) * binHz).toFloat() }
    }

    private fun windowEnd(frame: Long): Long = frame * sampleRate / fps + fftSize / 2

    private fun analyzeFrame() {
        // Окно — последние fftSize сэмплов; до начала песни там нули.
        val start = written - fftSize
        for (i in 0 until fftSize) {
            val pos = start + i
            val sample = if (pos < 0) 0f else ring[(pos % fftSize).toInt()]
            re[i] = sample * window[i]
            im[i] = 0f
        }
        Fft.transform(re, im)
        val out = FloatArray(bands)
        for (b in 0 until bands) {
            var peak = 0f
            for (k in edges[b] until max(edges[b + 1], edges[b] + 1)) {
                val m = re[k] * re[k] + im[k] * im[k]
                if (m > peak) peak = m
            }
            // Синус с полной громкостью даёт 0 дБ.
            out[b] = db(2f * sqrt(peak) / windowSum) + tiltDb[b]
        }
        levels += out

        var power = 0f
        for (k in bassFrom until bassTo) power += re[k] * re[k] + im[k] * im[k]
        bassLevels += db(2f * sqrt(power) / windowSum)

        nextFrame++
        nextEnd = windowEnd(nextFrame)
    }

    private fun db(amplitude: Float): Float = (20 * log10(max(amplitude, 1e-9f).toDouble())).toFloat()

    /** Коэффициент сглаживания за один кадр для постоянной времени [tauMs]. */
    private fun smoothing(tauMs: Float): Float = 1f - exp(-1000f / fps / tauMs)

    /**
     * Сила баса по кадрам (0..1). «Удар» — насколько бас громче, чем был последние ~0,35 с;
     * ровный гул даёт лишь небольшую постоянную добавку. Нарастает быстро, спадает плавно.
     */
    private fun bassEnvelope(count: Int): FloatArray {
        val result = FloatArray(count)
        if (count == 0) return result
        val top = percentile(FloatArray(count) { bassLevels[it] }, 0.98f)
        if (top < BASS_SILENCE_DB) return result
        val raw = FloatArray(count) { ((bassLevels[it] - (top - BASS_RANGE_DB)) / BASS_RANGE_DB).coerceIn(0f, 1f) }

        val history = max(1, (fps * BASS_HISTORY_MS / 1000f).roundToInt())
        val attack = smoothing(BASS_ATTACK_MS)
        val release = smoothing(BASS_RELEASE_MS)
        var sum = 0f
        var value = 0f
        for (f in 0 until count) {
            val mean = if (f == 0) 0f else sum / min(f, history)
            val punch = ((raw[f] - mean) * BASS_PUNCH).coerceIn(0f, 1f) * raw[f]
            val target = max(punch, raw[f] * BASS_SUSTAIN)
            value += (target - value) * if (target > value) attack else release
            result[f] = value
            sum += raw[f]
            if (f >= history) sum -= raw[f - history]
        }
        return result
    }

    /** Высоты полосок по кадрам (0..1), уже в том порядке, в котором их рисовать. */
    private fun shapeBars(count: Int, bass: FloatArray): List<FloatArray> {
        if (count == 0) return emptyList()
        // Шкала каждой полосы — по её собственным громким моментам, но не больше чем на
        // BAND_BOOST_DB выше общей (иначе шум в пустых полосах раздуется на всю высоту).
        val all = FloatArray(count * bands)
        for (f in 0 until count) levels[f].copyInto(all, f * bands)
        val globalTop = max(percentile(all, 0.995f), SILENCE_DB + RANGE_DB)
        val column = FloatArray(count)
        val tops = FloatArray(bands)
        // Низ шкалы — тихие моменты этой же полосы: у плотной, «пережатой» музыки громкость
        // гуляет всего на 10–15 дБ, и без этого полоски стояли бы высокой стеной.
        val floors = FloatArray(bands)
        for (b in 0 until bands) {
            for (f in 0 until count) column[f] = levels[f][b]
            tops[b] = max(percentile(column, 0.99f), globalTop - BAND_BOOST_DB)
            floors[b] = percentile(column, 0.2f).coerceIn(tops[b] - RANGE_DB, tops[b] - MIN_RANGE_DB)
        }
        /** Насколько удар баса подбрасывает полосу: басовые — сильно, высокие — чуть-чуть. */
        val bassWeight = FloatArray(bands) { b ->
            (1f - b.toFloat() / max(1, bands - 1)).pow(1.5f)
        }

        val attack = smoothing(BAR_ATTACK_MS)
        val release = smoothing(BAR_RELEASE_MS)
        val smooth = FloatArray(bands)
        val shaped = FloatArray(bands)
        val result = ArrayList<FloatArray>(count)
        for (f in 0 until count) {
            val kick = bass[f]
            for (b in 0 until bands) {
                val level = ((levels[f][b] - floors[b]) / (tops[b] - floors[b])).coerceIn(0f, 1f).pow(CONTRAST)
                // Быстро вверх, плавно вниз.
                smooth[b] += (level - smooth[b]) * if (level > smooth[b]) attack else release
                shaped[b] = (smooth[b] * (1f - KICK_SHARE + KICK_SHARE * kick) + KICK_LIFT * kick * bassWeight[b])
                    .coerceIn(0f, 1f)
            }
            result += FloatArray(bars) { i ->
                val b = bandOf(i)
                // Соседние полоски слегка тянут друг друга — силуэт получается плавной волной.
                val left = shaped[max(b - 1, 0)]
                val right = shaped[min(b + 1, bands - 1)]
                0.6f * shaped[b] + 0.2f * left + 0.2f * right
            }
        }
        return result
    }

    /** Какая частотная полоса рисуется в полоске [bar]. */
    private fun bandOf(bar: Int): Int = bandOf(bar, bars, mirrored)

    private fun percentile(values: FloatArray, share: Float): Float {
        val sorted = values.copyOf()
        sorted.sort()
        return sorted[((sorted.size - 1) * share).toInt()]
    }

    companion object {
        /**
         * Средняя частота (Гц) каждой из [bars] полосок — в том порядке, в котором их рисовать
         * (как у анализатора с теми же [bars] и [mirrored] для обычной записи 44,1–48 кГц).
         */
        fun barFrequencies(bars: Int, mirrored: Boolean): FloatArray {
            val bands = if (mirrored) (bars + 1) / 2 else bars
            return FloatArray(bars) { i ->
                val b = bandOf(i, bars, mirrored)
                (MIN_HZ * (MAX_HZ / MIN_HZ).pow((b + 0.5) / bands)).toFloat()
            }
        }

        /** Частотная полоса полоски [bar]: в зеркальном режиме басы в середине, высокие по краям. */
        fun bandOf(bar: Int, bars: Int, mirrored: Boolean): Int {
            if (!mirrored) return bar
            val bands = (bars + 1) / 2
            val half = bars / 2
            return if (bar < half) half - 1 - bar else (bar - half).coerceAtMost(bands - 1)
        }

        private const val MIN_HZ = 40.0
        private const val MAX_HZ = 12_000.0
        private const val RANGE_DB = 30f
        private const val MIN_RANGE_DB = 9f
        /** Ниже этого — тишина: тихая запись не растягивается на всю высоту. */
        private const val SILENCE_DB = -90f
        private const val BAND_BOOST_DB = 14f
        /** Больше 1 — тихое ниже, громкое выше: полоски «прыгают», а не стоят стеной. */
        private const val CONTRAST = 1.4f
        private const val BAR_ATTACK_MS = 18f
        private const val BAR_RELEASE_MS = 110f
        /** Какая часть высоты полоски зависит от баса и на сколько удар её подбрасывает. */
        private const val KICK_SHARE = 0.45f
        private const val KICK_LIFT = 0.45f

        private const val BASS_MIN_HZ = 40f
        private const val BASS_MAX_HZ = 150f
        private const val BASS_RANGE_DB = 24f
        private const val BASS_SILENCE_DB = -60f
        private const val BASS_HISTORY_MS = 350f
        private const val BASS_PUNCH = 2.5f
        private const val BASS_SUSTAIN = 0.3f
        private const val BASS_ATTACK_MS = 35f
        private const val BASS_RELEASE_MS = 240f
    }
}

/** Быстрое преобразование Фурье (радикс-2, на месте). Длина — степень двойки. */
object Fft {
    fun transform(re: FloatArray, im: FloatArray) {
        val n = re.size
        require(n == im.size && n and (n - 1) == 0)
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * PI / len
            val wRe = cos(angle).toFloat()
            val wIm = sin(angle).toFloat()
            var i = 0
            while (i < n) {
                var curRe = 1f
                var curIm = 0f
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = a + len / 2
                    val tRe = re[b] * curRe - im[b] * curIm
                    val tIm = re[b] * curIm + im[b] * curRe
                    re[b] = re[a] - tRe
                    im[b] = im[a] - tIm
                    re[a] += tRe
                    im[a] += tIm
                    val nRe = curRe * wRe - curIm * wIm
                    curIm = curRe * wIm + curIm * wRe
                    curRe = nRe
                }
                i += len
            }
            len = len shl 1
        }
    }
}
