package dev.bogjot.music.ui.recap

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.bogjot.music.data.Track
import dev.bogjot.music.playback.PlaybackContract
import dev.bogjot.music.playback.PreviewPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Музыка на фоне историй: на слайде песни играет её отрывок (с припева — примерно с трети),
 * при смене песни звук плавно уходит и возвращается. Основной плеер на это время на паузе.
 */
@Stable
class RecapMusic(context: Context, private val scope: CoroutineScope) {
    private val preview = PreviewPlayer(context)
    private val player get() = preview.player
    private var currentId: Long? = null
    private var fade: Job? = null

    var muted by mutableStateOf(false)
        private set

    /** Включить отрывок [track] (если уже играет он же — ничего не делать). */
    fun play(track: Track?) {
        if (track == null || !track.isPlayable || track.id == currentId) return
        currentId = track.id
        val url = track.playbackUrl ?: return
        val duration = track.durationMs ?: 200_000L
        val from = (duration * 0.3).toLong().coerceAtMost((duration - 40_000).coerceAtLeast(0))
        fade?.cancel()
        fade = scope.launch {
            // Старый отрывок тихо уходит.
            if (player.isPlaying) rampVolume(player.volume, 0f, 350)
            player.setMediaItem(
                PlaybackContract.buildMediaItem(url, track.title, track.artist, track.artworkUrl, duration, clipStartMs = from, clipEndMs = from + 60_000),
            )
            player.volume = 0f
            player.prepare()
            player.play()
            rampVolume(0f, if (muted) 0f else 1f, 900)
        }
    }

    fun toggleMute() {
        muted = !muted
        fade?.cancel()
        player.volume = if (muted) 0f else 1f
    }

    fun pause() = player.pause()

    fun resume() {
        if (currentId != null) player.play()
    }

    private suspend fun rampVolume(from: Float, to: Float, ms: Int) {
        val steps = 12
        for (i in 1..steps) {
            player.volume = from + (to - from) * i / steps
            delay((ms / steps).toLong())
        }
    }

    fun release() = preview.release()
}

@Composable
fun rememberRecapMusic(): RecapMusic {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val music = remember { RecapMusic(context, scope) }
    DisposableEffect(music) { onDispose { music.release() } }
    return music
}
