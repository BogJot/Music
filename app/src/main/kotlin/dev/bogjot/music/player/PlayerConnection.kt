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

/** Трек очереди; [index] — его место в плеере (при перемешивании список показан в порядке игры). */
data class QueueEntry(val index: Int, val mediaId: String, val title: String, val artist: String, val artworkUri: String?)

data class PlayerUiState(
    val connected: Boolean = false,
    val mediaId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val artworkUri: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val lastError: String? = null,
    /** Песня обрезана: откуда она начинается (позиция [positionMs] считается от этого места). */
    val clipStartMs: Long = 0,
    /** Длина всей песни, без обрезки (0 — неизвестна). */
    val songDurationMs: Long = 0,
    /** id трека в библиотеке, если он оттуда. */
    val trackId: Long? = null,
) {
    /** Позиция в песне целиком (для текста песни). */
    val songPositionMs: Long get() = positionMs + clipStartMs
    val hasMedia: Boolean get() = queue.isNotEmpty()
}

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

    private var queueCache: List<QueueEntry> = emptyList()

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_MEDIA_METADATA_CHANGED) ||
                events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
            ) {
                rebuildQueue()
            }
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
                rebuildQueue()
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

    private fun rebuildQueue() {
        val c = controller ?: return
        queueCache = playOrder(c).map { i ->
            val item = c.getMediaItemAt(i)
            val m = item.mediaMetadata
            QueueEntry(i, item.mediaId, m.title?.toString() ?: "…", m.artist?.toString().orEmpty(), m.artworkUri?.toString())
        }
    }

    /** Индексы в том порядке, в каком они будут играть (с учётом перемешивания). */
    private fun playOrder(c: MediaController): List<Int> {
        val count = c.mediaItemCount
        val timeline = c.currentTimeline
        if (!c.shuffleModeEnabled || timeline.windowCount != count) return (0 until count).toList()
        val order = ArrayList<Int>(count)
        var i = timeline.getFirstWindowIndex(true)
        while (i != C.INDEX_UNSET && order.size < count) {
            order += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        return if (order.size == count) order else (0 until count).toList()
    }

    private fun refresh() {
        val c = controller ?: return
        val meta = c.mediaMetadata
        _state.value = PlayerUiState(
            connected = true,
            mediaId = c.currentMediaItem?.mediaId,
            title = meta.title?.toString(),
            artist = meta.artist?.toString(),
            artworkUri = meta.artworkUri?.toString(),
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0,
            shuffle = c.shuffleModeEnabled,
            queue = queueCache,
            currentIndex = c.currentMediaItemIndex,
            lastError = c.sessionExtras.getString(PlaybackContract.EXTRA_LAST_ERROR),
            clipStartMs = c.currentMediaItem?.clippingConfiguration?.startPositionMs ?: 0L,
            songDurationMs = meta.durationMs?.takeIf { it > 0 }
                ?: (c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0),
            trackId = PlaybackContract.trackIdOf(c.currentMediaItem),
        )
    }

    private fun MediaController.start() {
        if (playbackState == Player.STATE_IDLE) prepare()
        play()
    }

    /** Заменить очередь списком и начать с [startIndex]. */
    fun playList(items: List<MediaItem>, startIndex: Int = 0, shuffle: Boolean = false) = withController { c ->
        if (items.isEmpty()) return@withController
        c.shuffleModeEnabled = shuffle
        val start = if (shuffle) items.indices.random() else startIndex.coerceIn(items.indices)
        c.setMediaItems(items, start, 0)
        c.prepare()
        c.play()
    }

    /** Сыграть сейчас, не теряя очередь: трек встаёт следующим, и плеер переходит на него. */
    fun playNow(item: MediaItem) = withController { c ->
        if (c.mediaItemCount == 0) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
            return@withController
        }
        val index = c.currentMediaItemIndex + 1
        c.addMediaItem(index, item)
        c.seekTo(index, 0)
        c.start()
    }

    /** Поставить следующим после текущего. */
    fun playNext(item: MediaItem) = withController { c ->
        if (c.mediaItemCount == 0) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
        } else {
            c.addMediaItem(c.currentMediaItemIndex + 1, item)
        }
    }

    /** Добавить в конец очереди; если ничего не играет — сразу начать. */
    fun enqueue(item: MediaItem) = withController { c ->
        val wasEmpty = c.mediaItemCount == 0
        val ended = c.playbackState == Player.STATE_ENDED
        c.addMediaItem(item)
        if (wasEmpty || ended) {
            if (!wasEmpty) c.seekTo(c.mediaItemCount - 1, 0)
            c.start()
        }
    }

    fun playPause() = withController { c ->
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.start()
        }
    }

    fun next() = withController { it.seekToNext() }

    fun previous() = withController { it.seekToPrevious() }

    fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs) }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun playAt(index: Int) = withController { c ->
        if (index !in 0 until c.mediaItemCount) return@withController
        c.seekTo(index, 0)
        c.start()
    }

    fun remove(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    /** Переставить трек очереди (перетаскиванием). */
    fun move(from: Int, to: Int) = withController { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
    }

    fun clear() = withController { it.clearMediaItems() }

    /** Новая обрезка трека [trackId] — у всех его копий в очереди. */
    fun updateClipping(trackId: Long, clipping: MediaItem.ClippingConfiguration) = withController { c ->
        for (i in 0 until c.mediaItemCount) {
            val item = c.getMediaItemAt(i)
            if (PlaybackContract.trackIdOf(item) == trackId && item.clippingConfiguration != clipping) {
                c.replaceMediaItem(i, item.buildUpon().setClippingConfiguration(clipping).build())
            }
        }
    }

    fun release() {
        controller?.removeListener(playerListener)
        MediaController.releaseFuture(controllerFuture)
        controller = null
    }
}
