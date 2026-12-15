package dev.bogjot.music

import android.app.Application
import android.content.Context
import dev.bogjot.music.account.AccountStore
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.db.MusicDatabase
import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.library.Downloads
import dev.bogjot.music.library.ImportManager
import dev.bogjot.music.library.MoodTagger
import dev.bogjot.music.library.Radio
import dev.bogjot.music.playback.QueueExtender
import dev.bogjot.music.playback.AlternativeSources
import dev.bogjot.music.playback.OfflineFiles
import dev.bogjot.music.playback.PlaybackDependencies
import dev.bogjot.music.playback.PlaybackEvents
import androidx.media3.common.MediaItem
import dev.bogjot.music.sources.api.CatalogSearch
import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.ServiceId
import dev.bogjot.music.sources.api.MetadataProvider
import dev.bogjot.music.sources.api.RelatedProvider
import dev.bogjot.music.sources.api.SearchProvider
import dev.bogjot.music.sources.api.StreamResolver
import dev.bogjot.music.sources.newpipe.NewPipeSource
import dev.bogjot.music.sources.spotify.SpotifyLinkResolver
import dev.bogjot.music.sources.ytm.InnerTube
import dev.bogjot.music.sources.ytm.LyricsProvider
import dev.bogjot.music.sources.ytm.ArtistMoods
import dev.bogjot.music.sources.ytm.YtmAccount
import dev.bogjot.music.sources.ytm.YtmCatalog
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
        // Почему приложение закрылось с ошибкой — покажем при следующем запуске.
        CrashLog.install(this)
        graph = AppGraph(this)
        // Если в прошлый раз поиск пар для Spotify-треков не закончился — продолжаем.
        graph.importManager.ensureMatching()
        // И недокачанное в прошлый раз (не скачавшееся тоже пробуем ещё раз).
        graph.downloads.resume()
        // Новые лайки из YouTube Music — не чаще раза в 6 часов.
        graph.syncLikedIfDue()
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

    val accountStore = AccountStore(context)
    /** Внутренний API сайта YouTube Music (с входом и без). */
    val innerTube = InnerTube(okHttpClient, session = { accountStore.session.value })
    val ytmAccount = YtmAccount(innerTube)
    val ytmCatalog = YtmCatalog(innerTube)
    val lyrics = LyricsProvider(okHttpClient, ytmCatalog)

    /** Открытая база текстов с точным временем слогов (AMLL TTML DB, CC0). */
    val amllDb = dev.bogjot.music.sources.ytm.AmllTtmlDb(okHttpClient, java.io.File(context.cacheDir, "amll"))

    override val streamResolver: StreamResolver get() = newPipe
    val metadataProvider: MetadataProvider get() = newPipe
    val searchProvider: SearchProvider get() = newPipe
    val relatedProvider: RelatedProvider get() = newPipe
    val catalogSearch: CatalogSearch get() = newPipe

    /** Чтение альбомов и плейлистов YouTube по ссылке (без сохранения). */
    val linkReader: dev.bogjot.music.sources.api.LinkResolver get() = newPipe

    val database: MusicDatabase = MusicDatabase.create(context)
    val library = LibraryRepository(database)
    val matcher = TrackMatcher(newPipe)

    val downloads = Downloads(
        context = context,
        scope = appScope,
        library = library,
        resolver = newPipe,
        client = okHttpClient,
        dir = File(context.filesDir, "music"),
        // Если YouTube не отдаёт эту версию — качаем другую версию той же песни.
        alternative = { url, title, artist, durationMs ->
            alternativeSources.alternativeFor(url, title, artist, durationMs)
        },
    )

    /** Настройки видео (запоминаются) и своя картинка для фона. */
    val videoStyles = dev.bogjot.music.video.VideoStyleStore(context)
    val lyricsEdits = dev.bogjot.music.video.LyricsEdits(context)

    /** Разметка текста песни по голосу (нейросеть распознавания речи). */
    val speechAligner = dev.bogjot.music.video.SpeechAligner(
        context = context,
        client = okHttpClient,
        library = library,
        downloads = downloads,
    )

    /** «Сохранить как видео». */
    val videoExporter = dev.bogjot.music.video.VideoExporter(
        context = context,
        scope = appScope,
        library = library,
        downloads = downloads,
        client = okHttpClient,
        styles = videoStyles,
    )

    val importManager = ImportManager(
        scope = appScope,
        library = library,
        resolvers = listOf(ytmAccount, spotify, newPipe),
        matcher = matcher,
        // Когда для Spotify-треков нашёлся звук — докачиваем те, что ждут скачивания.
        onMatched = { downloads.ensureRunning() },
    )

    val radio = Radio(library, newPipe)

    /** Настроения треков (фильтр «Тренировка», «Концентрация»… в плейлистах). */
    val moodTagger = MoodTagger(
        scope = appScope,
        library = library,
        artistMoods = ArtistMoods(ytmCatalog, newPipe),
        file = File(context.filesDir, "artist_moods.txt"),
    )
    override val queueExtender: QueueExtender get() = radio

    /** Другая версия той же песни на YouTube Music или SoundCloud (если текущую YouTube не отдаёт). */
    override val alternativeSources = AlternativeSources { url, title, artist, durationMs ->
        val currentId = YtmAccount.videoIdOf(url) ?: return@AlternativeSources null // SoundCloud и т.п.
        matcher.candidates(title, artist, durationMs)
            .filter { it.score >= TrackMatcher.MIN_SCORE }
            .map { it.track.ref.url }
            .firstOrNull { YtmAccount.videoIdOf(it) != currentId }
            // На YouTube другой версии нет — та же песня на SoundCloud.
            ?: runCatching { matcher.findOnSoundCloud(title, artist, durationMs).firstOrNull()?.track?.ref?.url }.getOrNull()
    }

    override val offlineFiles = OfflineFiles { mediaId ->
        library.localPathFor(mediaId)?.let(::File)?.takeIf { it.exists() }
    }

    /**
     * Тихо подтянуть новые лайки, если вы вошли в Google, «Понравившаяся музыка» уже
     * добавлена и с прошлого раза прошло больше [LIKED_SYNC_EVERY_MS] (или [force]).
     * Возвращает результат или null, если ничего не делали.
     */
    suspend fun syncLiked(force: Boolean): ImportManager.Result? {
        if (!ytmAccount.isSignedIn) return null
        if (!force) {
            if (library.findPlaylistBySource(YtmAccount.LIKED_URL) == null) return null
            if (System.currentTimeMillis() - accountStore.lastLikedSync < LIKED_SYNC_EVERY_MS) return null
        }
        val result = importManager.import(YtmAccount.LIKED_URL)
        accountStore.lastLikedSync = System.currentTimeMillis()
        return result
    }

    fun syncLikedIfDue() {
        appScope.launch { runCatching { syncLiked(force = false) } }
    }

    /**
     * События плеера обрабатываются строго по очереди: «сколько звучал» должно прийти к той же
     * записи журнала, что создало «начал играть».
     */
    private val playEventQueue = kotlinx.coroutines.channels.Channel<suspend () -> Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)
        .also { queue -> appScope.launch { for (event in queue) runCatching { event() } } }
    private val playIdByMedia = HashMap<String, Long>()

    override val playbackEvents = object : PlaybackEvents {
        override fun onTrackStarted(trackId: Long?, item: MediaItem) {
            playEventQueue.trySend {
                // Трек не из библиотеки (страница исполнителя, лента…) — запоминаем его тихо,
                // без добавления в «Мои треки», чтобы он попал в историю и статистику.
                val id = trackId ?: importManager.saveRemote(item.toRemoteTrack(), addToLibrary = false)
                playIdByMedia[item.mediaId] = library.markPlayed(id)
            }
        }

        override fun onTrackListened(trackId: Long?, item: MediaItem, listenedMs: Long) {
            playEventQueue.trySend {
                val playId = playIdByMedia[item.mediaId] ?: return@trySend
                library.addListened(playId, listenedMs)
            }
        }
    }

    private fun MediaItem.toRemoteTrack(): RemoteTrack {
        val url = mediaId
        val service = when {
            "soundcloud.com" in url -> ServiceId.SOUNDCLOUD
            "music.youtube.com" in url -> ServiceId.YOUTUBE_MUSIC
            else -> ServiceId.YOUTUBE
        }
        val id = YtmAccount.videoIdOf(url) ?: url
        val meta = mediaMetadata
        return RemoteTrack(
            ref = ExternalRef(service, id, url),
            title = meta.title?.toString().orEmpty(),
            artist = meta.artist?.toString().orEmpty(),
            durationMs = meta.durationMs,
            artworkUrl = meta.artworkUri?.toString(),
        )
    }
}

private const val LIKED_SYNC_EVERY_MS = 6L * 60 * 60 * 1000
