package dev.bogjot.music.domain

/**
 * Из потока стерео-звука (по мере чтения файла) делает два звука для распознавания речи — «голос»
 * (без музыки, [VoiceSeparator]) и «исходный» (моно) — оба 16 кГц.
 *
 * Звук обрабатывается блоками по [blockMs] с запасом [overlapMs] на стыках (на стыке берётся по
 * половине запаса с каждой стороны), чтобы не держать в памяти всю песню.
 *
 * Без [separator] получается только «исходный» звук (голос — пустой): так читается, например, акапелла.
 */
class StreamingVoice(
    private val separator: VoiceSeparator?,
    private val sampleRate: Int,
    private val blockMs: Long = 40_000,
    private val overlapMs: Long = 1_000,
    private val onBlock: (Int) -> Unit = {},
) {
    private val blockSamples = (sampleRate * (blockMs + overlapMs) / 1000).toInt()
    private val overlap = (sampleRate * overlapMs / 1000).toInt()
    private var left = FloatArray(blockSamples)
    private var right = FloatArray(blockSamples)
    private var count = 0
    private var blocks = 0
    private val voice = Growing()
    private val mix = Growing()

    /** Результат: [voice] и [mix] — 16 кГц, моно, одной длины ([voice] пуст, если голос не отделялся). */
    class Result(val voice: FloatArray, val mix: FloatArray)

    /** Добавить [frames] отсчётов (стерео, частота [sampleRate]). */
    fun add(l: FloatArray, r: FloatArray, frames: Int) {
        var done = 0
        while (done < frames) {
            val take = minOf(frames - done, blockSamples - count)
            l.copyInto(left, count, done, done + take)
            r.copyInto(right, count, done, done + take)
            count += take
            done += take
            if (count >= blockSamples) flush(last = false)
        }
    }

    fun finish(): Result {
        flush(last = true)
        val n = if (separator == null) mix.size else minOf(voice.size, mix.size)
        return Result(if (separator == null) FloatArray(0) else voice.toArray(n), mix.toArray(n))
    }

    /** Звук накопленного блока → голос и исходный; запас на стыках отбрасывается. */
    private fun flush(last: Boolean) {
        if (count == 0) return
        val l = left.copyOf(count)
        val r = right.copyOf(count)
        val mix16 = Resampler.resample(FloatArray(count) { (l[it] + r[it]) / 2f }, sampleRate, RATE)
        val voice16 = if (separator == null) mix16 else {
            val l44 = if (sampleRate == VocalSeparator.SAMPLE_RATE) l else Resampler.resample(l, sampleRate, VocalSeparator.SAMPLE_RATE)
            val r44 = if (sampleRate == VocalSeparator.SAMPLE_RATE) r else Resampler.resample(r, sampleRate, VocalSeparator.SAMPLE_RATE)
            Resampler.resample(separator.separate(l44, r44), VocalSeparator.SAMPLE_RATE, RATE)
        }
        // Стык: из запаса берём половину с каждой стороны.
        val half = (overlap / 2L * RATE / sampleRate).toInt()
        val n = minOf(voice16.size, mix16.size)
        val from = if (blocks == 0) 0 else half.coerceAtMost(n)
        val to = (if (last) n else n - half).coerceAtLeast(from)
        if (separator != null) voice.add(voice16, from, to)
        mix.add(mix16, from, to)
        blocks++
        onBlock(blocks)
        if (last) {
            count = 0
        } else {
            val keep = minOf(overlap, count)
            left.copyInto(left, 0, count - keep, count)
            right.copyInto(right, 0, count - keep, count)
            count = keep
        }
    }

    private class Growing {
        private var data = FloatArray(1 shl 20)
        var size = 0
            private set

        fun add(src: FloatArray, from: Int, to: Int) {
            val n = to - from
            if (n <= 0) return
            if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
            src.copyInto(data, size, from, to)
            size += n
        }

        fun toArray(n: Int): FloatArray = data.copyOf(n)
    }

    companion object {
        /** Частота звука для нейросети распознавания речи. */
        const val RATE = 16_000
    }
}
