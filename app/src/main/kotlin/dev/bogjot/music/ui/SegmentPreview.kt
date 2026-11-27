package dev.bogjot.music.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import dev.bogjot.music.playback.PlaybackContract
import dev.bogjot.music.playback.PreviewPlayer

/**
 * Прослушивание отрывка песни «от и до» по кругу — при обрезке песни и отрезка для видео.
 * Основной плеер на это время встаёт на паузу.
 */
@Stable
class SegmentPreview(private val preview: PreviewPlayer) {
    var playing by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var loaded: Triple<String, Long, Long>? = null
    private val player get() = preview.player

    init {
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
            }

            override fun onPlaybackStateChanged(state: Int) {
                loading = state == Player.STATE_BUFFERING
                playing = player.isPlaying || (player.playWhenReady && state == Player.STATE_BUFFERING)
            }

            override fun onPlayerError(e: PlaybackException) {
                error = "Не получилось включить песню: ${e.cause?.message ?: e.errorCodeName}"
                playing = false
                loading = false
                loaded = null
            }
        })
    }

    /** Играть [url] с [fromMs] до [toMs] по кругу, начиная с [offsetMs] от начала отрывка. */
    fun play(url: String, fromMs: Long, toMs: Long, offsetMs: Long = 0) {
        error = null
        val key = Triple(url, fromMs, toMs)
        if (loaded != key || player.playbackState == Player.STATE_IDLE) {
            player.setMediaItem(
                PlaybackContract.buildMediaItem(url, null, null, null, null, clipStartMs = fromMs, clipEndMs = toMs),
            )
            player.prepare()
            loaded = key
        }
        player.seekTo(offsetMs.coerceIn(0, (toMs - fromMs).coerceAtLeast(0)))
        player.play()
        playing = true
    }

    fun pause() {
        player.pause()
        playing = false
    }

    /** Скорость: 1 — обычная, 0,5 — вдвое медленнее (высота голоса не меняется). */
    fun setSpeed(speed: Float) {
        if (player.playbackParameters.speed != speed) player.setPlaybackSpeed(speed)
    }

    /** Перейти к [songMs] (время в песне), если играет отрывок с начала песни. */
    fun seekToSong(songMs: Long) {
        val from = loaded?.second ?: return
        player.seekTo((songMs - from).coerceAtLeast(0))
    }

    /** Где сейчас звук — время внутри отрывка (мс), или null, если не играет. */
    fun positionInClipMs(): Long? = if (playing) player.currentPosition else null

    /** Где сейчас звук — время в песне целиком (мс), или null, если не играет. */
    fun songPositionMs(): Long? = if (playing) (loaded?.second ?: 0L) + player.currentPosition else null

    internal fun release() = preview.release()
}

@Composable
fun rememberSegmentPreview(): SegmentPreview {
    val context = LocalContext.current
    val preview = remember { SegmentPreview(PreviewPlayer(context)) }
    DisposableEffect(preview) { onDispose { preview.release() } }
    return preview
}
