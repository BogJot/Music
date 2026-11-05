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
    )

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

    private fun read() = Values(
        normalize = prefs.getBoolean(KEY_NORMALIZE, true),
        fadeSeconds = prefs.getInt(KEY_FADE, 3),
    )

    private companion object {
        const val NAME = "playback"
        const val KEY_NORMALIZE = "normalize"
        const val KEY_FADE = "fade_seconds"
    }
}
