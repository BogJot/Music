package dev.bogjot.music

import android.app.Application
import dev.bogjot.music.playback.PlaybackDependencies
import dev.bogjot.music.sources.api.MetadataProvider
import dev.bogjot.music.sources.api.StreamResolver
import dev.bogjot.music.sources.newpipe.NewPipeSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MusicApp : Application(), PlaybackDependencies.Provider {

    lateinit var graph: AppGraph
        private set

    override val playbackDependencies: PlaybackDependencies
        get() = graph

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph()
    }
}

/** Все общие объекты приложения в одном месте (простая ручная «инъекция зависимостей»). */
class AppGraph : PlaybackDependencies {

    override val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val newPipe: NewPipeSource = NewPipeSource.create(okHttpClient)

    override val streamResolver: StreamResolver get() = newPipe
    val metadataProvider: MetadataProvider get() = newPipe
}
