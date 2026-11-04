package dev.bogjot.music.playback

import dev.bogjot.music.sources.api.StreamResolver
import okhttp3.OkHttpClient

/**
 * То, что сервису плеера нужно от приложения. Сервис создаёт система,
 * поэтому зависимости он берёт у Application через [Provider].
 */
interface PlaybackDependencies {
    val streamResolver: StreamResolver
    val okHttpClient: OkHttpClient

    interface Provider {
        val playbackDependencies: PlaybackDependencies
    }
}
