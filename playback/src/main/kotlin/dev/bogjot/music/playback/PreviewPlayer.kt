package dev.bogjot.music.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Маленький отдельный плеер для прослушивания отрывка (обрезка песни, отрезок видео).
 * Понимает те же адреса, что и основной плеер, и играет скачанный файл, если он есть.
 * Обрезка задаётся через [androidx.media3.common.MediaItem.ClippingConfiguration].
 */
class PreviewPlayer(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @OptIn(UnstableApi::class)
    val player: ExoPlayer = run {
        val deps = (context.applicationContext as PlaybackDependencies.Provider).playbackDependencies
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                ResolvingMediaSourceFactory(
                    resolver = deps.streamResolver,
                    okHttpClient = deps.okHttpClient,
                    scope = scope,
                    offlineFiles = deps.offlineFiles,
                    localDataSourceFactory = DefaultDataSource.Factory(context),
                ),
            )
            // Фокус звука: основной плеер встаёт на паузу, пока слушаем отрывок.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .build()
    }

    fun release() {
        player.release()
        scope.cancel()
    }
}
