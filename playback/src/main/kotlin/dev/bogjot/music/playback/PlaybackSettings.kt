package dev.bogjot.music.playback

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Настройки звука. Их видят и экран настроек, и фоновый плеер (один процесс, общие prefs). */
class PlaybackSettings(context: Context) {

    data class Values(
        /** Одинаковая громкость треков. */
        val normalize: Boolean,
        /** Плавный переход: затухание в конце и нарастание в начале, секунды (0 — выкл). */
        val fadeSeconds: Int,
        /** Подъём баса, дБ (0 — выкл). */
        val bassDb: Float,
        /** Граница баса, Гц. */
        val bassHz: Float,
        /** Скорость (1 — обычная). */
        val speed: Float,
        /** Тон меняется вместе со скоростью (как пластинка: slowed / nightcore). */
        val pitchWithSpeed: Boolean,
        /** Тон отдельно, полутоны (если не вместе со скоростью). */
        val pitchSemitones: Float,
        /** Ревёрб: сколько эха 0..1 (0 — выкл), размер зала 0..1, глухость 0..1. */
        val reverbMix: Float,
        val reverbSize: Float,
        val reverbDamping: Float,
    ) {
        /** Что-то из эффектов включено. */
        val effectsOn: Boolean get() = bassDb > 0f || speed != 1f || (!pitchWithSpeed && pitchSemitones != 0f) || reverbMix > 0f

        /** Во сколько раз выше тон (для плеера). */
        val pitch: Float get() = if (pitchWithSpeed) speed else Math.pow(2.0, pitchSemitones / 12.0).toFloat()
    }

    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
    private val _values = MutableStateFlow(read())
    val values: StateFlow<Values> = _values.asStateFlow()

    // Держим ссылку, иначе слушатель удалит сборщик мусора.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _values.value = read() }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun setNormalize(on: Boolean) = prefs.edit().putBoolean(KEY_NORMALIZE, on).apply()

    fun setFadeSeconds(seconds: Int) = prefs.edit().putInt(KEY_FADE, seconds.coerceIn(0, 12)).apply()

    fun setBass(db: Float, hz: Float) = prefs.edit()
        .putFloat(KEY_BASS_DB, db.coerceIn(0f, MAX_BASS_DB))
        .putFloat(KEY_BASS_HZ, hz.coerceIn(MIN_BASS_HZ, MAX_BASS_HZ))
        .apply()

    fun setSpeed(speed: Float, pitchWithSpeed: Boolean, pitchSemitones: Float) = prefs.edit()
        .putFloat(KEY_SPEED, speed.coerceIn(MIN_SPEED, MAX_SPEED))
        .putBoolean(KEY_PITCH_LINK, pitchWithSpeed)
        .putFloat(KEY_PITCH_ST, pitchSemitones.coerceIn(-MAX_SEMITONES, MAX_SEMITONES))
        .apply()

    fun setReverb(mix: Float, size: Float, damping: Float) = prefs.edit()
        .putFloat(KEY_REVERB_MIX, mix.coerceIn(0f, 1f))
        .putFloat(KEY_REVERB_SIZE, size.coerceIn(0f, 1f))
        .putFloat(KEY_REVERB_DAMP, damping.coerceIn(0f, 1f))
        .apply()

    private fun read() = Values(
        normalize = prefs.getBoolean(KEY_NORMALIZE, true),
        fadeSeconds = prefs.getInt(KEY_FADE, 3),
        bassDb = prefs.getFloat(KEY_BASS_DB, 0f),
        bassHz = prefs.getFloat(KEY_BASS_HZ, 80f),
        speed = prefs.getFloat(KEY_SPEED, 1f),
        pitchWithSpeed = prefs.getBoolean(KEY_PITCH_LINK, false),
        pitchSemitones = prefs.getFloat(KEY_PITCH_ST, 0f),
        reverbMix = prefs.getFloat(KEY_REVERB_MIX, 0f),
        reverbSize = prefs.getFloat(KEY_REVERB_SIZE, 0.5f),
        reverbDamping = prefs.getFloat(KEY_REVERB_DAMP, 0.5f),
    )

    companion object {
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val MAX_BASS_DB = 15f
        const val MIN_BASS_HZ = 30f
        const val MAX_BASS_HZ = 200f
        const val MAX_SEMITONES = 12f

        private const val NAME = "playback"
        private const val KEY_NORMALIZE = "normalize"
        private const val KEY_FADE = "fade_seconds"
        private const val KEY_BASS_DB = "bass_db"
        private const val KEY_BASS_HZ = "bass_hz"
        private const val KEY_SPEED = "speed"
        private const val KEY_PITCH_LINK = "pitch_with_speed"
        private const val KEY_PITCH_ST = "pitch_semitones"
        private const val KEY_REVERB_MIX = "reverb_mix"
        private const val KEY_REVERB_SIZE = "reverb_size"
        private const val KEY_REVERB_DAMP = "reverb_damping"
    }
}
