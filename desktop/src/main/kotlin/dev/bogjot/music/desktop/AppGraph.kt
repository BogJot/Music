package dev.bogjot.music.desktop

import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.sources.newpipe.NewPipeSource
import dev.bogjot.music.sources.spotify.SpotifyLinkResolver
import dev.bogjot.music.sources.ytm.InnerTube
import dev.bogjot.music.sources.ytm.LyricsProvider
import dev.bogjot.music.sources.ytm.YtmCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Всё, из чего состоит программа, — создаётся один раз при запуске. */
class AppGraph {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val newPipe: NewPipeSource = NewPipeSource.create(client)
    val spotify = SpotifyLinkResolver(client)
    private val innerTube = InnerTube(client, session = { null })
    val catalog = YtmCatalog(innerTube)
    val lyrics = LyricsProvider(client, catalog)
    val matcher = TrackMatcher(newPipe)

    val library = LibraryStore(File(AppDirs.data, "library.json"), scope)
    val proxy = StreamProxy(client)
    val engine = AudioEngine(Ffmpeg.path)
    val player = Player(scope, engine, newPipe, newPipe, matcher, proxy, library)
    val downloads = Downloads(scope, client, newPipe, matcher, proxy, library, onDownloaded = player::refresh)

    fun close() {
        library.flush()
        engine.close()
    }
}
