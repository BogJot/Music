package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Отделение голоса от музыки: стерео 44,1 кГц → голос (моно, та же длина и частота). */
interface VoiceSeparator {
    fun separate(left: FloatArray, right: FloatArray, onProgress: (Float) -> Unit = {}): FloatArray
}

/**
 * Отделение голоса нейросетью MDX-Net (из Ultimate Vocal Remover; модель Kim Vocal 2) — чище, чем
 * Spleeter: она предсказывает сам спектр голоса (а не долю голоса в каждой частоте).
 *
 * Звук режется на куски по [CHUNK] отсчётов (≈ 5,9 с), у каждого края по [TRIM] отбрасываются (там
 * нейросеть видит мало); куски идут внахлёст так, что середины стыкуются. Для куска — спектр
 * ([NFFT] отсчётов, шаг [HOP], первые [DIM_F] частот до ≈ 8,8 кГц, [DIM_T] кадров) левого и правого
 * канала: 4 слоя (вещественная и мнимая часть каждого канала). Нейросеть отдаёт такой же спектр
 * голоса; обратное преобразование даёт звук.
 */
class MdxSeparator(private val network: Network) : VoiceSeparator {

    /** Нейросеть: вход и выход — [1, 4, DIM_F, DIM_T] подряд. */
    fun interface Network {
        fun run(input: FloatArray): FloatArray
    }

    override fun separate(left: FloatArray, right: FloatArray, onProgress: (Float) -> Unit): FloatArray {
        require(left.size == right.size)
        val n = left.size
        if (n == 0) return FloatArray(0)
        // Тишина по краям ([TRIM]) и до целого числа кусков.
        val pad = (GEN - n % GEN) % GEN
        val total = TRIM + n + pad + TRIM
        val channels = arrayOf(left, right)
        fun sample(c: Int, i: Int): Float {
            val j = i - TRIM
            return if (j in 0 until n) channels[c][j] else 0f
        }
        val out = FloatArray(n)
        val fft = Bluestein(NFFT)
        val re = FloatArray(NFFT)
        val im = FloatArray(NFFT)
        val input = FloatArray(4 * DIM_F * DIM_T)
        val chunk = FloatArray(CHUNK + NFFT)
        val acc = FloatArray(CHUNK + NFFT)
        val norm = FloatArray(CHUNK + NFFT)
        val chunks = (total - 2 * TRIM) / GEN
        for (index in 0 until chunks) {
            onProgress(index.toFloat() / chunks)
            val start = index * GEN
            // Спектр куска по каналам (с отражением на краях куска, как torch.stft(center = true)).
            for (c in 0 until 2) {
                for (i in 0 until CHUNK + NFFT) {
                    val p = reflect(i - NFFT / 2, CHUNK)
                    chunk[i] = sample(c, start + p)
                }
                for (t in 0 until DIM_T) {
                    val s = t * HOP
                    for (j in 0 until NFFT) {
                        re[j] = chunk[s + j] * WINDOW[j]
                        im[j] = 0f
                    }
                    fft.transform(re, im, inverse = false)
                    for (f in 0 until DIM_F) {
                        input[((2 * c) * DIM_F + f) * DIM_T + t] = re[f]
                        input[((2 * c + 1) * DIM_F + f) * DIM_T + t] = im[f]
                    }
                }
            }
            val y = network.run(input)
            // Голос: среднее двух каналов (спектр линеен — можно сложить до обратного преобразования).
            java.util.Arrays.fill(acc, 0f)
            java.util.Arrays.fill(norm, 0f)
            for (t in 0 until DIM_T) {
                java.util.Arrays.fill(re, 0f)
                java.util.Arrays.fill(im, 0f)
                for (f in 0 until DIM_F) {
                    val r = (y[(0 * DIM_F + f) * DIM_T + t] + y[(2 * DIM_F + f) * DIM_T + t]) * 0.5f
                    val i = (y[(1 * DIM_F + f) * DIM_T + t] + y[(3 * DIM_F + f) * DIM_T + t]) * 0.5f
                    re[f] = r
                    im[f] = i
                    if (f > 0) {
                        re[NFFT - f] = r
                        im[NFFT - f] = -i
                    }
                }
                fft.transform(re, im, inverse = true)
                val s = t * HOP
                for (j in 0 until NFFT) {
                    acc[s + j] += re[j] / NFFT * WINDOW[j]
                    norm[s + j] += WINDOW[j] * WINDOW[j]
                }
            }
            // Середина куска (без краёв [TRIM]) — на своё место.
            for (k in 0 until GEN) {
                val p = NFFT / 2 + TRIM + k
                val v = acc[p] / maxOf(norm[p], 1e-8f)
                val o = start + k
                if (o < n) out[o] = v
            }
        }
        onProgress(1f)
        return out
    }

    /** Отражение индекса внутрь [0, size) (без повтора крайнего отсчёта). */
    private fun reflect(i: Int, size: Int): Int {
        var p = i
        if (p < 0) p = -p
        if (p >= size) p = 2 * size - 2 - p
        return p.coerceIn(0, size - 1)
    }

    /**
     * Преобразование Фурье любой длины (здесь 7680) через свёртку с «чирпом» длины степени двойки
     * (алгоритм Блюстейна). Таблицы считаются один раз.
     */
    private class Bluestein(private val n: Int) {
        private val m: Int = run {
            var s = 1
            while (s < 2 * n - 1) s = s shl 1
            s
        }
        private val fft = PowerOfTwoFft(m)
        private val chirpRe = FloatArray(n)
        private val chirpIm = FloatArray(n)
        private val kernelRe = FloatArray(m)
        private val kernelIm = FloatArray(m)
        private val aRe = FloatArray(m)
        private val aIm = FloatArray(m)

        init {
            for (k in 0 until n) {
                // exp(−iπk²/n); k² по модулю 2n — чтобы не терять точность.
                val q = ((k.toLong() * k) % (2L * n)).toDouble()
                val angle = PI * q / n
                chirpRe[k] = cos(angle).toFloat()
                chirpIm[k] = -sin(angle).toFloat()
            }
            for (k in 0 until n) {
                kernelRe[k] = chirpRe[k]
                kernelIm[k] = -chirpIm[k]
                if (k > 0) {
                    kernelRe[m - k] = chirpRe[k]
                    kernelIm[m - k] = -chirpIm[k]
                }
            }
            fft.transform(kernelRe, kernelIm)
        }

        /** На месте; [inverse] — обратное (без деления на n). */
        fun transform(re: FloatArray, im: FloatArray, inverse: Boolean) {
            val sign = if (inverse) -1f else 1f
            java.util.Arrays.fill(aRe, 0f)
            java.util.Arrays.fill(aIm, 0f)
            for (k in 0 until n) {
                val xr = re[k]
                val xi = im[k] * sign
                aRe[k] = xr * chirpRe[k] - xi * chirpIm[k]
                aIm[k] = xr * chirpIm[k] + xi * chirpRe[k]
            }
            fft.transform(aRe, aIm)
            for (k in 0 until m) {
                val r = aRe[k] * kernelRe[k] - aIm[k] * kernelIm[k]
                val i = aRe[k] * kernelIm[k] + aIm[k] * kernelRe[k]
                aRe[k] = r
                aIm[k] = -i
            }
            fft.transform(aRe, aIm)
            for (k in 0 until n) {
                val cr = aRe[k] / m
                val ci = -aIm[k] / m
                re[k] = cr * chirpRe[k] - ci * chirpIm[k]
                im[k] = (cr * chirpIm[k] + ci * chirpRe[k]) * sign
            }
        }
    }

    /** Радикс-2 с таблицами синусов (длина — степень двойки). */
    private class PowerOfTwoFft(private val size: Int) {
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
        const val NFFT = 7680
        const val HOP = 1024
        const val DIM_F = 3072
        const val DIM_T = 256
        const val CHUNK = HOP * (DIM_T - 1)
        const val TRIM = NFFT / 2
        const val GEN = CHUNK - 2 * TRIM
        const val SAMPLE_RATE = 44_100

        /** Периодическое окно Ханна. */
        private val WINDOW = FloatArray(NFFT) { (0.5 - 0.5 * cos(2.0 * PI * it / NFFT)).toFloat() }
    }
}
