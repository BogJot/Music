package dev.bogjot.music.domain

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Ненастоящая музыка для живого превью видео (пока песня не разобрана): ровный ритм
 * 120 ударов в минуту — бочка на каждую долю, малый барабан на 2 и 4, тарелки между долями,
 * и «голос», который плавно гуляет. Полоски и бас — в той же раскладке, что у [SpectrumAnalyzer]
 * (зеркально: басы в середине).
 *
 * Всё повторяется ровно каждые [LOOP_SECONDS] секунд, так что превью можно крутить по кругу
 * без скачков.
 */
object PreviewMusic {
    const val LOOP_SECONDS = 8

    fun generate(fps: Int, bars: Int): Spectrum {
        val bands = (bars + 1) / 2
        val frames = LOOP_SECONDS * fps
        val attack = 1f - exp(-1000f / fps / 18f)
        val release = 1f - exp(-1000f / fps / 110f)
        val bassUp = 1f - exp(-1000f / fps / 35f)
        val bassDown = 1f - exp(-1000f / fps / 240f)
        val smooth = FloatArray(bands)
        var bassValue = 0f
        val raw = FloatArray(bands)
        val result = ArrayList<FloatArray>(frames)
        val bass = FloatArray(frames)
        // Первый круг — разгон сглаживания; берём второй, чтобы конец сходился с началом.
        for (f in 0 until 2 * frames) {
            val t = f.toFloat() / fps
            val kick = exp(-(t % 0.5f) / 0.09f)
            val snare = exp(-((t + 0.5f) % 1f) / 0.12f)
            val hat = exp(-((t + 0.25f) % 0.5f) / 0.05f)
            val voice = (0.55f + 0.25f * wave(t, 5) + 0.2f * wave(t, 14, 1.3f)).coerceIn(0f, 1f)
            for (b in 0 until bands) {
                val pos = b.toFloat() / max(1, bands - 1)
                val wBass = (1f - pos / 0.25f).coerceIn(0f, 1f)
                val wLow = bump(pos, 0.33f, 0.15f)
                val wVoice = bump(pos, 0.6f, 0.2f)
                val wHigh = ((pos - 0.7f) / 0.3f).coerceIn(0f, 1f)
                val sum = wBass + wLow + wVoice + wHigh + 1e-3f
                var level = (
                    wBass * (0.2f + 0.8f * kick) +
                        wLow * (0.25f + 0.45f * kick + 0.3f * snare) +
                        wVoice * (0.2f + 0.6f * voice + 0.2f * snare) +
                        wHigh * (0.15f + 0.55f * hat + 0.3f * snare)
                    ) / sum
                level += 0.12f * wave(t, 2 + b % 7, b * 1.7f)
                raw[b] = level.coerceIn(0f, 1f)
                smooth[b] += (raw[b] - smooth[b]) * if (raw[b] > smooth[b]) attack else release
            }
            bassValue += (kick - bassValue) * if (kick > bassValue) bassUp else bassDown
            if (f >= frames) {
                bass[f - frames] = bassValue * 0.9f
                result += FloatArray(bars) { i ->
                    val b = SpectrumAnalyzer.bandOf(i, bars, mirrored = true)
                    0.6f * smooth[b] + 0.2f * smooth[max(b - 1, 0)] + 0.2f * smooth[min(b + 1, bands - 1)]
                }
            }
        }
        return Spectrum(result, bass)
    }

    /** Синус, который за [LOOP_SECONDS] делает ровно [cycles] колебаний. */
    private fun wave(t: Float, cycles: Int, phase: Float = 0f): Float =
        sin(2f * PI.toFloat() * cycles * t / LOOP_SECONDS + phase)

    private fun bump(x: Float, center: Float, width: Float): Float =
        (1f - kotlin.math.abs(x - center) / width).coerceIn(0f, 1f)
}
