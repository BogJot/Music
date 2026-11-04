package dev.bogjot.music.player

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.bogjot.music.playback.PlaybackContract
import dev.bogjot.music.playback.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class QueueEntry(val title: String, val artist: String)

data class PlayerUiState(
    val connected: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val artworkUri: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val lastError: String? = null,
)

/** Подключение интерфейса к фоновому плееру (PlaybackService) через MediaController. */
class PlayerConnection(context: Context, scope: CoroutineScope) {

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private val controllerFuture: ListenableFuture<MediaController>

    /** Действия, запрошенные до подключения к плееру (например, «Поделиться» при запуске). */
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else pending += action
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            refresh()
        }
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            refresh()
        }
    }

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(context, token)
            .setListener(controllerListener)
            .buildAsync()
        controllerFuture.addListener(
            {
                controller = runCatching { controllerFuture.get() }.getOrNull()?.also { c ->
                    c.addListener(playerListener)
                    pending.forEach { it(c) }
                    pending.clear()
                }
                refresh()
            },
            ContextCompat.getMainExecutor(context),
        )
        // Ползунок времени обновляем дважды в секунду, пока играет музыка.
        scope.launch {
            while (isActive) {
                if (controller?.isPlaying == true) refresh()
                delay(500)
            }
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val meta = c.mediaMetadata
        val queue = (0 until c.mediaItemCount).map { i ->
            val m = c.getMediaItemAt(i).mediaMetadata
            QueueEntry(m.title?.toString() ?: "…", m.artist?.toString().orEmpty())
        }
        _state.value = PlayerUiState(
            connected = true,
            title = meta.title?.toString(),
            artist = meta.artist?.toString(),
            artworkUri = meta.artworkUri?.toString(),
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0,
            queue = queue,
            currentIndex = c.currentMediaItemIndex,
            lastError = c.sessionExtras.getString(PlaybackContract.EXTRA_LAST_ERROR),
        )
    }

    /** Добавить в конец очереди; если ничего не играет — сразу начать. */
    fun add(item: MediaItem) = withController { c ->
        val wasEmpty = c.mediaItemCount == 0
        val idleOrEnded = c.playbackState == Player.STATE_IDLE || c.playbackState == Player.STATE_ENDED
        c.addMediaItem(item)
        if (wasEmpty || idleOrEnded) {
            if (!wasEmpty) c.seekTo(c.mediaItemCount - 1, 0)
            c.prepare()
            c.play()
        }
    }

    fun playPause() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun next() {
        controller?.seekToNext()
    }

    fun previous() {
        controller?.seekToPrevious()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    fun playAt(index: Int) {
        val c = controller ?: return
        c.seekTo(index, 0)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun remove(index: Int) {
        controller?.removeMediaItem(index)
    }

    fun clear() {
        controller?.clearMediaItems()
    }

    fun release() {
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture)
        controller = null
    }
}
