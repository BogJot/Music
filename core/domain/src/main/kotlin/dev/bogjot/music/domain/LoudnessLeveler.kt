package dev.bogjot.music.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Выравнивание громкости «на лету»: тихие треки чуть громче, громкие чуть тише.
 *
 * Медленно следит за средней громкостью (RMS) и плавно подводит её к [targetDb].
 * Тишину и затухания не учитывает, чтобы не «вытягивать» шум. Пики мягко ограничиваются,
 * чтобы усиление не давало хрипа.
 */
class LoudnessLeveler(
    private val targetDb: Double = -18.0,
    private val maxBoostDb: Double = 8.0,
    private val maxCutDb: Double = 10.0,
) {
    @Volatile var enabled: Boolean = true

    private var levelDb = Double.NaN
    private var gain = 1.0

    /** Сколько сейчас добавляем (дБ) — для проверки. */
    val currentGainDb: Double get() = 20 * log10(gain)

    /**
     * Обработать [frames] кадров по [channels] каналов (значения −1..1, чередуются) на месте.
     */
    fun process(samples: FloatArray, frames: Int, channels: Int, sampleRate: Int) {
        if (frames <= 0 || channels <= 0) return
        val block = (sampleRate / 100).coerceAtLeast(1) // блоки по 10 мс
        var start = 0
        while (start < frames) {
            val end = minOf(frames, start + block)
            processBlock(samples, start, end, channels, sampleRate)
            start = end
        }
    }

    private fun processBlock(s: FloatArray, from: Int, to: Int, ch: Int, rate: Int) {
        val n = to - from
        var sum = 0.0
        for (i in from * ch until to * ch) sum += s[i] * s[i].toDouble()
        val rmsDb = 10 * log10(sum / (n * ch) + 1e-12)

        if (rmsDb > SILENCE_DB) {
            levelDb = if (levelDb.isNaN()) {
                rmsDb
            } else {
                // Громче — подстраиваемся быстрее (чтобы не оглушить), тише — медленнее.
                val tau = if (rmsDb > levelDb) RISE_S else FALL_S
                val a = exp(-n.toDouble() / (rate * tau))
                a * levelDb + (1 - a) * rmsDb
            }
        }
        val wantedDb = if (!enabled || levelDb.isNaN()) 0.0 else (targetDb - levelDb).coerceIn(-maxCutDb, maxBoostDb)
        val wanted = 10.0.pow(wantedDb / 20)

        // Плавно ведём усиление внутри блока.
        val step = (wanted - gain) * GAIN_SMOOTHING / n
        for (f in from until to) {
            gain += step
            for (c in 0 until ch) {
                val i = f * ch + c
                s[i] = limit(s[i] * gain).toFloat()
            }
        }
    }

    /** Мягкое ограничение выше 0.9, ничего не выходит за ±1. */
    private fun limit(x: Double): Double {
        val a = abs(x)
        if (a <= KNEE) return x
        return sign(x) * (KNEE + (1 - KNEE) * tanh((a - KNEE) / (1 - KNEE)))
    }

    private companion object {
        const val SILENCE_DB = -50.0
        const val RISE_S = 1.0
        const val FALL_S = 4.0
        const val GAIN_SMOOTHING = 0.2
        const val KNEE = 0.9
    }
}
