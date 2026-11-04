package dev.bogjot.music.playback

import android.app.PendingIntent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.bogjot.music.sources.api.SourceException
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Фоновый плеер. Media3 сам показывает уведомление в шторке и на экране блокировки
 * (обложка, название, ползунок, кнопки) и обрабатывает кнопки Bluetooth-наушников.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var resolver: StreamResolver
    private lateinit var events: PlaybackEvents
    private lateinit var extender: QueueExtender
    private var extending = false
    private var startReportedForCurrent = false

    /** Треки, для которых уже один раз обновляли протухшую ссылку (чтобы не зациклиться). */
    private val refreshedAfterExpiry = mutableSetOf<String>()
    private var consecutiveFailures = 0
    private var errorCounter = 0L

    override fun onCreate() {
        super.onCreate()
        val deps = (application as PlaybackDependencies.Provider).playbackDependencies
        resolver = deps.streamResolver
        events = deps.playbackEvents
        extender = deps.queueExtender

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                ResolvingMediaSourceFactory(
                    resolver = deps.streamResolver,
                    okHttpClient = deps.okHttpClient,
                    scope = scope,
                    offlineFiles = deps.offlineFiles,
                    localDataSourceFactory = DefaultDataSource.Factory(this),
                ),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            // Пауза, когда отключили наушники или Bluetooth.
            .setHandleAudioBecomingNoisy(true)
            // Не даём телефону усыпить процессор и Wi-Fi при выключенном экране.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(PlayerListener(player))

        val builder = MediaSession.Builder(this, player).setCallback(SessionCallback())
        packageManager.getLaunchIntentForPackage(packageName)?.let { launchIntent ->
            builder.setSessionActivity(
                PendingIntent.getActivity(
                    this,
                    0,
                    launchIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        mediaSession = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        scope.cancel()
        mainScope.cancel()
        super.onDestroy()
    }

    private fun publishError(text: String) {
        val extras = Bundle().apply {
            putString(PlaybackContract.EXTRA_LAST_ERROR, text)
            putLong(PlaybackContract.EXTRA_LAST_ERROR + ".id", ++errorCounter)
        }
        mediaSession?.setSessionExtras(extras)
    }

    private inner class PlayerListener(private val player: Player) : Player.Listener {

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            startReportedForCurrent = false
            maybeExtend()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            maybeExtend()
        }

        /** Лента: если впереди осталось мало треков — подгружаем ещё. */
        private fun maybeExtend() {
            if (extending || !extender.isActive) return
            val left = player.mediaItemCount - player.currentMediaItemIndex - 1
            if (left > 3) return
            extending = true
            val current = player.currentMediaItem
            mainScope.launch {
                try {
                    val batch = runCatching { extender.nextBatch(current) }.getOrDefault(emptyList())
                    if (batch.isNotEmpty() && extender.isActive) {
                        player.addMediaItems(batch.map(PlaybackContract::withPlaybackUri))
                        if (player.playbackState == Player.STATE_ENDED) {
                            player.seekTo(player.currentMediaItemIndex + 1, 0)
                            player.prepare()
                            player.play()
                        }
                    }
                } finally {
                    extending = false
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                consecutiveFailures = 0
                val item = player.currentMediaItem
                item?.let { refreshedAfterExpiry.remove(it.mediaId) }
                if (!startReportedForCurrent) {
                    startReportedForCurrent = true
                    PlaybackContract.trackIdOf(item)?.let { id -> runCatching { events.onTrackStarted(id) } }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem
            val index = player.currentMediaItemIndex
            val httpError = error.findCause<HttpDataSource.InvalidResponseCodeException>()

            // Ссылка на звук протухла (например, после долгой паузы) — берём свежую и продолжаем.
            if (item != null && httpError != null && httpError.responseCode in EXPIRED_LINK_CODES &&
                refreshedAfterExpiry.add(item.mediaId)
            ) {
                val position = player.currentPosition
                resolver.invalidate(item.mediaId)
                player.replaceMediaItem(index, item)
                player.seekTo(index, position)
                player.prepare()
                return
            }

            consecutiveFailures++
            publishError(describe(error, item))
            // Пропускаем неиграющий трек, но не больше нескольких подряд.
            if (consecutiveFailures < MAX_SKIPS_IN_A_ROW && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }

        private fun describe(error: PlaybackException, item: MediaItem?): String {
            val title = item?.mediaMetadata?.title ?: "Трек"
            val reason = error.findCause<SourceException>()?.message
                ?: error.findCause<HttpDataSource.InvalidResponseCodeException>()
                    ?.let { "сервер ответил ошибкой ${it.responseCode}" }
                ?: when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                    -> "нет связи с сервером"
                    else -> error.errorCodeName
                }
            return "«$title»: $reason"
        }
    }

    private inner class SessionCallback : MediaSession.Callback {

        // Пускаем все пульты управления (шторка, часы, Bluetooth) с полным доступом.
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session).build()

        // Элементам очереди, пришедшим от интерфейса, проставляем условный адрес (см. PlaybackContract).
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map(PlaybackContract::withPlaybackUri).toMutableList())
    }

    private companion object {
        val EXPIRED_LINK_CODES = setOf(403, 410)
        const val MAX_SKIPS_IN_A_ROW = 3
    }
}

private inline fun <reified T : Throwable> Throwable.findCause(): T? {
    var current: Throwable? = this
    while (current != null) {
        if (current is T) return current
        current = current.cause
    }
    return null
}
