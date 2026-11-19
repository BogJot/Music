package dev.bogjot.music.playback

import android.net.Uri
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.CompositeMediaSource
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaPeriod
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.ResolvedStream
import dev.bogjot.music.sources.api.SourceException
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Создаёт для каждого элемента очереди «ленивый» источник: ссылка на звук запрашивается
 * только тогда, когда плеер действительно собирается этот трек загружать.
 */
@OptIn(UnstableApi::class)
internal class ResolvingMediaSourceFactory(
    private val resolver: StreamResolver,
    private val okHttpClient: OkHttpClient,
    private val scope: CoroutineScope,
    private val offlineFiles: OfflineFiles,
    private val localDataSourceFactory: DataSource.Factory,
) : MediaSource.Factory {

    private var loadErrorHandlingPolicy: LoadErrorHandlingPolicy = DefaultLoadErrorHandlingPolicy()

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory = this

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
        this.loadErrorHandlingPolicy = loadErrorHandlingPolicy
        return this
    }

    override fun getSupportedTypes(): IntArray =
        intArrayOf(C.CONTENT_TYPE_OTHER, C.CONTENT_TYPE_DASH, C.CONTENT_TYPE_HLS)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val source = createResolving(mediaItem)
        val clip = mediaItem.clippingConfiguration
        if (clip == MediaItem.ClippingConfiguration.UNSET) return source
        // Песня обрезана — играем только выбранный кусок.
        return ClippingMediaSource.Builder(source)
            .setClippingConfiguration(clip)
            .setAllowUnseekableMedia(true)
            .build()
    }

    private fun createResolving(mediaItem: MediaItem): MediaSource =
        ResolvingMediaSource(mediaItem, scope) { item ->
            val local = runCatching { offlineFiles.fileFor(item.mediaId) }.getOrNull()
            if (local != null && local.exists()) {
                // Трек скачан — играем файл с телефона, интернет не нужен.
                ProgressiveMediaSource.Factory(localDataSourceFactory)
                    .createMediaSource(item.buildUpon().setUri(Uri.fromFile(local)).build())
            } else {
                createChildSource(resolver.resolve(item.mediaId), item)
            }
        }

    /** Превращает найденный поток в настоящий источник ExoPlayer нужного типа. */
    private fun createChildSource(resolved: ResolvedStream, mediaItem: MediaItem): MediaSource {
        val source = resolved.source
        val dataSourceFactory: DataSource.Factory = ResolvingDataSource.Factory(
            OkHttpDataSource.Factory(okHttpClient),
            HttpProfileResolver(source.http),
        )
        return when (source) {
            is PlaybackSource.DashManifest -> {
                val manifest = DashManifestParser().parse(
                    Uri.parse(source.baseUrl),
                    source.manifestXml.byteInputStream(),
                )
                DashMediaSource.Factory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                    .createMediaSource(manifest, mediaItem.buildUpon().setUri(source.baseUrl).build())
            }
            is PlaybackSource.Progressive ->
                ProgressiveMediaSource.Factory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                    .createMediaSource(
                        mediaItem.buildUpon().setUri(source.url).setMimeType(source.mimeType).build(),
                    )
            is PlaybackSource.Hls ->
                HlsMediaSource.Factory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                    .createMediaSource(
                        mediaItem.buildUpon().setUri(source.url).setMimeType(MimeTypes.APPLICATION_M3U8).build(),
                    )
        }
    }
}

/** Ошибка получения ссылки, понятная плееру (это IOException). */
class ResolveException(cause: Throwable) :
    IOException(cause.message ?: cause.javaClass.simpleName, cause)

/**
 * Источник, который при подготовке в фоне спрашивает [StreamResolver], где взять звук,
 * а затем передаёт работу настоящему источнику (DASH, файл или HLS).
 */
@OptIn(UnstableApi::class)
internal class ResolvingMediaSource(
    private val mediaItem: MediaItem,
    private val scope: CoroutineScope,
    /** Создаёт настоящий источник (в фоне): из файла на телефоне или по ссылке из сети. */
    private val create: suspend (MediaItem) -> MediaSource,
) : CompositeMediaSource<Unit>() {

    private var handler: Handler? = null
    private var job: Job? = null
    private var child: MediaSource? = null
    private var error: IOException? = null

    override fun getMediaItem(): MediaItem = mediaItem

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) {
        super.prepareSourceInternal(mediaTransferListener)
        val playbackHandler = Util.createHandlerForCurrentLooper()
        handler = playbackHandler
        error = null
        job = scope.launch {
            val result = try {
                Result.success(create(mediaItem))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            playbackHandler.post { onResolved(playbackHandler, result) }
        }
    }

    private fun onResolved(fromHandler: Handler, result: Result<MediaSource>) {
        if (handler !== fromHandler) return // источник уже освобождён
        result.fold(
            onSuccess = { source ->
                try {
                    child = source
                    prepareChildSource(Unit, source)
                } catch (e: Exception) {
                    error = ResolveException(e)
                }
            },
            onFailure = { e ->
                error = if (e is SourceException) ResolveException(e) else ResolveException(SourceException.Network(e))
            },
        )
    }

    override fun maybeThrowSourceInfoRefreshError() {
        error?.let { throw it }
        super.maybeThrowSourceInfoRefreshError()
    }

    override fun onChildSourceInfoRefreshed(childSourceId: Unit, mediaSource: MediaSource, newTimeline: Timeline) {
        // Плеер должен видеть исходный элемент очереди, а не временную ссылку на звук.
        refreshSourceInfo(OriginalItemTimeline(newTimeline, mediaItem))
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): MediaPeriod =
        checkNotNull(child) { "Источник ещё не готов" }.createPeriod(id, allocator, startPositionUs)

    override fun releasePeriod(mediaPeriod: MediaPeriod) {
        child?.releasePeriod(mediaPeriod)
    }

    override fun releaseSourceInternal() {
        job?.cancel()
        job = null
        handler?.removeCallbacksAndMessages(null)
        handler = null
        child = null
        super.releaseSourceInternal()
    }

    private class OriginalItemTimeline(timeline: Timeline, private val item: MediaItem) : ForwardingTimeline(timeline) {
        override fun getWindow(
            windowIndex: Int,
            window: Timeline.Window,
            defaultPositionProjectionUs: Long,
        ): Timeline.Window {
            super.getWindow(windowIndex, window, defaultPositionProjectionUs)
            window.mediaItem = item
            return window
        }
    }
}
