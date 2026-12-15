package dev.bogjot.music.playback

import android.app.PendingIntent
import android.content.Context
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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import dev.bogjot.music.domain.BassBoost
import dev.bogjot.music.domain.Reverb
import dev.bogjot.music.domain.ListenTimer
import dev.bogjot.music.domain.LoudnessLeveler
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.source.ShuffleOrder
import dev.bogjot.music.domain.SmartShuffle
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
import kotlinx.coroutines.delay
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
    private lateinit var alternatives: AlternativeSources
    private var extending = false
    private var startReportedForCurrent = false
    /** Какой трек последним засчитан как начатый (замена ссылки на тот же трек — не новое прослушивание). */
    private var startedMediaId: String? = null

    /** Сколько реально звучал каждый трек — для итогов года. */
    private val listenTimer = ListenTimer<MediaItem>(
        key = { it.mediaId },
        now = { android.os.SystemClock.elapsedRealtime() },
        report = { item, ms -> runCatching { events.onTrackListened(PlaybackContract.trackIdOf(item), item, ms) } },
    )

    /** Треки, для которых уже один раз обновляли протухшую ссылку (чтобы не зациклиться). */
    private val refreshedAfterExpiry = mutableSetOf<String>()

    /** Песни (название + исполнитель), для которых уже пробовали другую версию. */
    private val triedAlternative = mutableSetOf<String>()
    private var consecutiveFailures = 0
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var settings: PlaybackSettings
    private val leveler = LoudnessLeveler()
    private val bass = BassBoost()
    private val reverb = Reverb()

    /** Что играло недавно (mediaId → когда): при перемешивании такие треки уходят в конец. */
    private val recentlyPlayed = LinkedHashMap<String, Long>()

    /** Очередь, для которой последний раз считали умное перемешивание. */
    private var shuffledIds: List<String> = emptyList()
    private var errorCounter = 0L

    override fun onCreate() {
        super.onCreate()
        val deps = (application as PlaybackDependencies.Provider).playbackDependencies
        resolver = deps.streamResolver
        events = deps.playbackEvents
        extender = deps.queueExtender
        alternatives = deps.alternativeSources

        settings = PlaybackSettings(this)
        applySound(settings.values.value)
        // Свой «звуковой тракт»: выравнивание громкости, басс-буст, скорость и тон.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                // Скорость и тон считаем сами (качественнее, чем системный звук).
                .setEnableAudioOutputPlaybackParameters(false)
                .setAudioProcessorChain(SoundEffectsChain(LevelingAudioProcessor(leveler), reverb, bass))
                .build()
        }

        val player = ExoPlayer.Builder(this, renderers)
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
        exoPlayer = player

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

        // Настройки звука меняются на лету.
        mainScope.launch {
            settings.values.collect { v ->
                applySound(v)
                val params = PlaybackParameters(v.speed, v.pitch)
                if (player.playbackParameters != params) player.playbackParameters = params
            }
        }
        startFadeLoop(player)
    }

    private fun applySound(v: PlaybackSettings.Values) {
        leveler.enabled = v.normalize
        bass.gainDb = v.bassDb
        bass.frequencyHz = v.bassHz
        reverb.mix = v.reverbMix
        reverb.size = v.reverbSize
        reverb.damping = v.reverbDamping
        // В большом зале эхо приходит позже.
        reverb.preDelayMs = 5f + 40f * v.reverbSize
    }

    /**
     * Плавный переход: последние N секунд трека громкость плавно уходит в ноль, а новый трек
     * так же плавно набирает громкость. (Наложения двух песен нет — только затухание/нарастание.)
     */
    private fun startFadeLoop(player: ExoPlayer) {
        mainScope.launch {
            while (true) {
                delay(100)
                val fadeMs = settings.values.value.fadeSeconds * 1000L
                if (fadeMs <= 0 || !player.isPlaying) {
                    if (fadeMs <= 0 && player.volume != 1f) player.volume = 1f
                    continue
                }
                val position = player.currentPosition
                val duration = player.duration
                val fadeIn = (fadeMs / 2).coerceAtMost(3000)
                var volume = 1f
                if (position < fadeIn) volume = minOf(volume, position.toFloat() / fadeIn)
                if (duration != C.TIME_UNSET && duration > fadeMs * 2 && player.hasNextMediaItem()) {
                    val left = duration - position
                    if (left < fadeMs) volume = minOf(volume, left.toFloat() / fadeMs)
                }
                player.volume = volume.coerceIn(0.05f, 1f)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        listenTimer.finish()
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
            val repeat = reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            // Тот же трек со свежей ссылкой или другой версией — продолжение, а не новое прослушивание.
            val sameTrack = mediaItem != null && mediaItem.mediaId == startedMediaId && !repeat
            if (!sameTrack) startReportedForCurrent = false
            listenTimer.switchTo(mediaItem, newListen = repeat)
            // Очередь заменили целиком (включили плейлист) — перемешиваем её по-умному.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && player.shuffleModeEnabled) {
                applySmartShuffle(force = false)
            }
            maybeExtend()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) applySmartShuffle(force = true)
        }

        /**
         * Свой порядок перемешивания вместо случайного: без одного исполнителя подряд,
         * недавно игравшее — в конце. Текущий трек остаётся текущим.
         */
        private fun applySmartShuffle(force: Boolean) {
            val count = player.mediaItemCount
            if (count < 3) return
            val ids = (0 until count).map { player.getMediaItemAt(it).mediaId }
            // Замена одного трека (свежая ссылка, другая версия) — не повод перемешивать заново.
            if (!force && ids.size == shuffledIds.size && ids.zip(shuffledIds).count { (a, b) -> a != b } <= 1) return
            shuffledIds = ids
            val since = System.currentTimeMillis() - RECENT_MS
            val recent = ids.indices.filter { (recentlyPlayed[ids[it]] ?: 0L) > since }.toSet()
            val artists = (0 until count).map { player.getMediaItemAt(it).mediaMetadata.artist?.toString().orEmpty() }
            val order = SmartShuffle.order(artists, player.currentMediaItemIndex, recent)
            exoPlayer.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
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
            listenTimer.setPlaying(player.currentMediaItem, isPlaying)
            if (isPlaying) {
                consecutiveFailures = 0
                val item = player.currentMediaItem
                item?.let { rememberPlayed(it.mediaId) }
                item?.let { refreshedAfterExpiry.remove(it.mediaId) }
                if (!startReportedForCurrent) {
                    startReportedForCurrent = true
                    startedMediaId = item?.mediaId
                    item?.let { runCatching { events.onTrackStarted(PlaybackContract.trackIdOf(it), it) } }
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

            // Свежая ссылка не помогла: YouTube не отдаёт эту версию. Пробуем другую версию песни.
            if (item != null && httpError != null && httpError.responseCode in EXPIRED_LINK_CODES) {
                val meta = item.mediaMetadata
                val title = meta.title?.toString().orEmpty()
                val artist = meta.artist?.toString().orEmpty()
                val key = "$title|$artist"
                if (title.isNotBlank() && triedAlternative.add(key)) {
                    publishError("«$title»: YouTube не отдаёт звук этой версии, ищу другую…")
                    mainScope.launch {
                        val altUrl = runCatching {
                            alternatives.alternativeFor(item.mediaId, title, artist, meta.durationMs)
                        }.getOrNull()
                        // Пока искали, могли переключить трек — тогда ничего не трогаем.
                        if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
                        if (altUrl != null) {
                            val replacement = PlaybackContract.withPlaybackUri(item.buildUpon().setMediaId(altUrl).build())
                            val i = player.currentMediaItemIndex
                            player.replaceMediaItem(i, replacement)
                            player.seekTo(i, 0)
                            player.prepare()
                            player.play()
                        } else {
                            skipBroken(item, "YouTube не отдаёт звук (ошибка ${httpError.responseCode}), другой версии нет")
                        }
                    }
                    return
                }
            }

            skipBroken(item, null, error)
        }

        /** Пропускаем неиграющий трек, но не больше нескольких подряд. */
        private fun skipBroken(item: MediaItem?, reason: String?, error: PlaybackException? = null) {
            consecutiveFailures++
            val title = item?.mediaMetadata?.title ?: "Трек"
            val text = when {
                reason != null -> "«$title»: $reason"
                error != null -> describe(error, item)
                else -> "«$title»: не играет"
            }
            val skipping = consecutiveFailures < MAX_SKIPS_IN_A_ROW && player.hasNextMediaItem()
            publishError(if (skipping) "$text. Пропускаю." else text)
            if (skipping) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }

        private fun describe(error: PlaybackException, item: MediaItem?): String {
            val title = item?.mediaMetadata?.title ?: "Трек"
            val reason = error.findCause<SourceException>()?.message
                ?: error.findCause<HttpDataSource.InvalidResponseCodeException>()
                    ?.let {
                        if (it.responseCode in EXPIRED_LINK_CODES) "YouTube не отдаёт звук (ошибка ${it.responseCode})"
                        else "сервер ответил ошибкой ${it.responseCode}"
                    }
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

    private fun rememberPlayed(mediaId: String) {
        recentlyPlayed.remove(mediaId)
        recentlyPlayed[mediaId] = System.currentTimeMillis()
        while (recentlyPlayed.size > 500) recentlyPlayed.remove(recentlyPlayed.keys.first())
    }

    private companion object {
        const val RECENT_MS = 3L * 60 * 60 * 1000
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
