package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Отделение голоса от музыки — нейросеть Spleeter (Deezer, лицензия MIT), «2 части»: голос и всё
 * остальное. Голос без музыки нейросеть распознавания речи слышит намного лучше.
 *
 * Звук режется на окна по 4096 отсчётов с шагом 1024 (44,1 кГц), для каждого берётся «громкость»
 * по частотам (до 11 кГц), нейросети дают оценку голоса и оценку остального, а доля голоса в сумме —
 * маска, которой умножается исходный звук окна. Окна склеиваются обратно (наложением с тем же окном).
 *
 * Сами нейросети подставляются снаружи ([Network]) — здесь только обработка звука.
 */
class VocalSeparator(
    private val vocals: Network,
    private val accompaniment: Network,
) : VoiceSeparator {
    /**
     * Нейросеть Spleeter: [input] — громкость по частотам, размер 2 канала × [splits] кусков ×
     * [FRAMES] кадров × [BINS] частот (подряд, в таком порядке); результат — того же размера.
     */
    fun interface Network {
        fun run(input: FloatArray, splits: Int): FloatArray
    }

    /**
     * Голос из стерео-звука [left]/[right] (44,1 кГц, одинаковой длины): моно, среднее двух каналов,
     * та же длина и частота. [onProgress] — 0..1.
     */
    override fun separate(left: FloatArray, right: FloatArray, onProgress: (Float) -> Unit): FloatArray {
        require(left.size == right.size)
        val n = left.size
        val frames = n / HOP + 1
        val blocks = (frames + FRAMES - 1) / FRAMES
        val out = FloatArray(n)
        val norm = FloatArray(n)
        val fft = Fft(WINDOW)
        val re = FloatArray(WINDOW)
        val im = FloatArray(WINDOW)
        val channels = arrayOf(left, right)
        // На блок: громкость (вход нейросетей) и сам спектр первых [BINS] частот (его умножит маска).
        val input = FloatArray(2 * FRAMES * BINS)
        val spectrumRe = Array(2) { FloatArray(FRAMES * BINS) }
        val spectrumIm = Array(2) { FloatArray(FRAMES * BINS) }

        for (b in 0 until blocks) {
            onProgress(b.toFloat() / blocks)
            val first = b * FRAMES
            val count = min(FRAMES, frames - first)
            java.util.Arrays.fill(input, 0f)
            for (c in 0 until 2) {
                val x = channels[c]
                for (i in 0 until count) {
                    val start = (first + i) * HOP
                    for (j in 0 until WINDOW) {
                        val p = start + j
                        re[j] = if (p < n) x[p] * HANN[j] else 0f
                        im[j] = 0f
                    }
                    fft.transform(re, im)
                    val base = i * BINS
                    for (k in 0 until BINS) {
                        spectrumRe[c][base + k] = re[k]
                        spectrumIm[c][base + k] = im[k]
                        input[(c * FRAMES + i) * BINS + k] = sqrt(re[k] * re[k] + im[k] * im[k])
                    }
                }
            }
            val v = vocals.run(input, 1)
            val a = accompaniment.run(input, 1)
            for (i in 0 until count) {
                val start = (first + i) * HOP
                for (c in 0 until 2) {
                    val base = i * BINS
                    val offset = (c * FRAMES + i) * BINS
                    java.util.Arrays.fill(re, 0f)
                    java.util.Arrays.fill(im, 0f)
                    for (k in 0 until BINS) {
                        val vv = v[offset + k] * v[offset + k]
                        val aa = a[offset + k] * a[offset + k]
                        val mask = (vv + EPS / 2) / (vv + aa + EPS)
                        val xr = spectrumRe[c][base + k] * mask
                        val xi = spectrumIm[c][base + k] * mask
                        re[k] = xr
                        // Обратное преобразование: берём сопряжённый спектр (см. ниже) и симметричную часть.
                        im[k] = -xi
                        if (k > 0) {
                            re[WINDOW - k] = xr
                            im[WINDOW - k] = xi
                        }
                    }
                    fft.transform(re, im)
                    // Сопряжённый спектр → вещественный сигнал = re / N.
                    for (j in 0 until WINDOW) {
                        val p = start + j
                        if (p >= n) break
                        out[p] += re[j] / WINDOW * HANN[j] * 0.5f
                    }
                }
                for (j in 0 until WINDOW) {
                    val p = start + j
                    if (p >= n) break
                    norm[p] += HANN[j] * HANN[j]
                }
            }
        }
        onProgress(1f)
        for (i in 0 until n) out[i] = out[i] / maxOf(norm[i], 1e-6f)
        return out
    }

    /** Быстрое преобразование Фурье на [size] отсчётов (степень двойки), таблицы считаются один раз. */
    private class Fft(private val size: Int) {
        private val cosTable = FloatArray(size / 2) { cos(2.0 * PI * it / size).toFloat() }
        private val sinTable = FloatArray(size / 2) { -sin(2.0 * PI * it / size).toFloat() }
        private val reverse = IntArray(size).also { r ->
            val bits = Integer.numberOfTrailingZeros(size)
            for (i in 0 until size) r[i] = Integer.reverse(i) ushr (32 - bits)
        }

        fun transform(re: FloatArray, im: FloatArray) {
            for (i in 0 until size) {
                val j = reverse[i]
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= size) {
                val half = len / 2
                val step = size / len
                var i = 0
                while (i < size) {
                    var k = 0
                    for (j in i until i + half) {
                        val wr = cosTable[k]
                        val wi = sinTable[k]
                        val xr = re[j + half] * wr - im[j + half] * wi
                        val xi = re[j + half] * wi + im[j + half] * wr
                        re[j + half] = re[j] - xr
                        im[j + half] = im[j] - xi
                        re[j] += xr
                        im[j] += xi
                        k += step
                    }
                    i += len
                }
                len *= 2
            }
        }
    }

    companion object {
        /** Окно и шаг преобразования (отсчётов при 44,1 кГц). */
        const val WINDOW = 4096
        const val HOP = 1024

        /** Сколько частот берёт нейросеть (до ~11 кГц) и сколько кадров за раз. */
        const val BINS = 1024
        const val FRAMES = 512

        /** Частота звука, на которой работает нейросеть. */
        const val SAMPLE_RATE = 44_100

        private const val EPS = 1e-10f

        /** Периодическое окно Ханна. */
        private val HANN = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2.0 * PI * it / WINDOW)).toFloat() }
    }
}
