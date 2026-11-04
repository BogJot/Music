package dev.bogjot.music

import android.app.Application
import android.content.Context
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.db.MusicDatabase
import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.library.Downloads
import dev.bogjot.music.library.ImportManager
import dev.bogjot.music.library.Radio
import dev.bogjot.music.playback.QueueExtender
import dev.bogjot.music.playback.OfflineFiles
import dev.bogjot.music.playback.PlaybackDependencies
import dev.bogjot.music.playback.PlaybackEvents
import dev.bogjot.music.sources.api.MetadataProvider
import dev.bogjot.music.sources.api.RelatedProvider
import dev.bogjot.music.sources.api.SearchProvider
import dev.bogjot.music.sources.api.StreamResolver
import dev.bogjot.music.sources.newpipe.NewPipeSource
import dev.bogjot.music.sources.spotify.SpotifyLinkResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class MusicApp : Application(), PlaybackDependencies.Provider {

    lateinit var graph: AppGraph
        private set

    override val playbackDependencies: PlaybackDependencies
        get() = graph

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        // Если в прошлый раз поиск пар для Spotify-треков не закончился — продолжаем.
        graph.importManager.ensureMatching()
        // И недокачанное в прошлый раз.
        graph.downloads.ensureRunning()
    }
}

/** Все общие объекты приложения в одном месте (простая ручная «инъекция зависимостей»). */
class AppGraph(context: Context) : PlaybackDependencies {

    /** Задачи, которые живут столько же, сколько приложение (импорт, история). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val newPipe: NewPipeSource = NewPipeSource.create(okHttpClient)
    private val spotify = SpotifyLinkResolver(okHttpClient)

    override val streamResolver: StreamResolver get() = newPipe
    val metadataProvider: MetadataProvider get() = newPipe
    val searchProvider: SearchProvider get() = newPipe
    val relatedProvider: RelatedProvider get() = newPipe

    val database: MusicDatabase = MusicDatabase.create(context)
    val library = LibraryRepository(database)
    val matcher = TrackMatcher(newPipe)

    val downloads = Downloads(
        scope = appScope,
        library = library,
        resolver = newPipe,
        client = okHttpClient,
        dir = File(context.filesDir, "music"),
    )

    val importManager = ImportManager(
        scope = appScope,
        library = library,
        resolvers = listOf(spotify, newPipe),
        matcher = matcher,
        // Когда для Spotify-треков нашёлся звук — докачиваем те, что ждут скачивания.
        onMatched = { downloads.ensureRunning() },
    )

    val radio = Radio(library, newPipe)
    override val queueExtender: QueueExtender get() = radio

    override val offlineFiles = OfflineFiles { mediaId ->
        library.localPathFor(mediaId)?.let(::File)?.takeIf { it.exists() }
    }

    override val playbackEvents = PlaybackEvents { trackId ->
        appScope.launch { runCatching { library.markPlayed(trackId) } }
    }
}
