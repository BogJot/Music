package dev.bogjot.music

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import dev.bogjot.music.data.Playlist
import dev.bogjot.music.data.PlaylistSummary
import dev.bogjot.music.data.Track
import dev.bogjot.music.diagnostics.Diagnostics
import dev.bogjot.music.library.ImportManager
import dev.bogjot.music.playback.PlaybackContract
import dev.bogjot.music.player.PlayerConnection
import dev.bogjot.music.domain.TextNormalizer
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.ytm.ArtistPage
import dev.bogjot.music.sources.ytm.Lyrics
import dev.bogjot.music.sources.ytm.YtmAccount
import dev.bogjot.music.sources.ytm.YtmSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Как сортировать «Мои треки». */
enum class LibrarySort(val title: String) {
    ADDED("По дате добавления"),
    RECENT("Недавно слушал"),
    TITLE("По названию"),
    ARTIST("По исполнителю"),
}

/** Подборка «Похожее на …» для главной. */
data class Recommendations(val seedTitle: String, val tracks: List<RemoteTrack>)

/** Общее состояние приложения: плеер, библиотека, плейлисты, добавление по ссылкам. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as MusicApp).graph
    private val library = graph.library
    private val importManager = graph.importManager
    private val diagnostics = Diagnostics(graph.streamResolver, graph.okHttpClient)

    val player = PlayerConnection(app, viewModelScope)

    /** Настройки звука (одинаковая громкость, плавный переход). */
    val playbackSettings = dev.bogjot.music.playback.PlaybackSettings(app)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Короткие сообщения для всплывающей подсказки внизу экрана. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val libraryQuery = MutableStateFlow("")

    val librarySort = MutableStateFlow(LibrarySort.ADDED)

    val libraryTracks: StateFlow<List<Track>> = libraryQuery
        .flatMapLatest { library.observeLibrary(it) }
        .combine(librarySort) { tracks, sort ->
            when (sort) {
                LibrarySort.ADDED -> tracks
                LibrarySort.RECENT -> tracks.sortedByDescending { it.lastPlayedAt ?: 0L }
                LibrarySort.TITLE -> tracks.sortedBy { it.title.lowercase() }
                LibrarySort.ARTIST -> tracks.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Все треки библиотеки без фильтра — для главной и страницы «Мои треки». */
    val allTracks: StateFlow<List<Track>> = library.observeLibrary("")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentTracks: StateFlow<List<Track>> = library.observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val frequentTracks: StateFlow<List<Track>> = library.observeFrequent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val forgottenTracks: StateFlow<List<Track>> = library.observeForgotten()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _recommendations = MutableStateFlow<Recommendations?>(null)
    val recommendations: StateFlow<Recommendations?> = _recommendations.asStateFlow()
    private var recommendationsSeed: String? = null

    /** Подгрузить «Похожее» для трека (один раз на трек). */
    fun loadRecommendations(seed: Track) {
        val url = seed.playbackUrl ?: return
        if (url == recommendationsSeed) return
        recommendationsSeed = url
        viewModelScope.launch {
            try {
                val related = graph.relatedProvider.related(url)
                if (related.isNotEmpty()) _recommendations.value = Recommendations(seed.title, related)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                recommendationsSeed = null // попробуем в другой раз
            }
        }
    }

    val playlists: StateFlow<List<PlaylistSummary>> = library.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val importProgress: StateFlow<ImportManager.Progress?> = importManager.progress

    private val downloads = graph.downloads
    val downloadProgress = downloads.progress

    val downloadedTracks: StateFlow<List<Track>> = library.observeDownloaded()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Не скачавшиеся (с причиной) и ждущие пары на YouTube. */
    val downloadIssues: StateFlow<List<Track>> = library.observeDownloadIssues()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Ещё раз попробовать скачать всё, что не скачалось. */
    fun retryDownloads() = launchSafely {
        val count = downloads.retryFailed()
        say(if (count > 0) "Пробую скачать заново: $count" else "Нечего перекачивать")
    }

    // ---------- Скачивание ----------

    fun download(tracks: List<Track>) {
        val todo = tracks.filter { !it.isDownloaded }
        if (todo.isEmpty()) {
            say("Уже скачано")
            return
        }
        downloads.download(todo)
        val waiting = todo.count { !it.isPlayable }
        say(
            "Скачиваю: ${todo.size}" +
                if (waiting > 0) ". $waiting скачаются, когда найдутся на YouTube" else "",
        )
    }

    fun download(track: Track) = download(listOf(track))

    fun downloadRemote(track: RemoteTrack) = launchSafely {
        val id = importManager.saveRemote(track)
        library.getTrack(id)?.let { download(listOf(it)) }
    }

    // ---------- Видео ----------

    val videoExport = graph.videoExporter.state

    /** Песня, для которой открыт экран настроек видео (null — экран закрыт). */
    val videoEditor = MutableStateFlow<dev.bogjot.music.video.VideoSource?>(null)

    /** Открыть настройки видео для песни. */
    fun exportVideo(source: dev.bogjot.music.video.VideoSource) {
        videoEditor.value = source
    }

    fun exportVideo(track: Track) {
        val url = track.playbackUrl ?: return say("Эта песня ещё не найдена на YouTube")
        exportVideo(
            dev.bogjot.music.video.VideoSource(
                track.title, track.artist, track.artworkUrl, url, track.durationMs,
                trimStartMs = track.trimStartMs, trimEndMs = track.trimEndMs,
            ),
        )
    }

    /** Видео из того, что играет сейчас. */
    fun exportCurrentVideo() {
        val s = player.state.value
        val url = s.mediaId ?: return say("Сейчас ничего не играет")
        val id = s.trackId
        if (id != null) {
            viewModelScope.launch {
                val track = library.getTrack(id)?.takeIf { it.playbackUrl == url }
                if (track != null) exportVideo(track) else exportVideo(currentSource(s, url))
            }
            return
        }
        exportVideo(currentSource(s, url))
    }

    private fun currentSource(s: dev.bogjot.music.player.PlayerUiState, url: String) =
        dev.bogjot.music.video.VideoSource(
            title = s.title.orEmpty(),
            artist = s.artist.orEmpty(),
            artworkUrl = s.artworkUri,
            playbackUrl = url,
            durationMs = s.songDurationMs.takeIf { it > 0 },
        )

    /** Последние выбранные настройки видео. */
    fun videoStyle(): dev.bogjot.music.video.VideoStyle = graph.videoStyles.load()

    val videoStyles: dev.bogjot.music.video.VideoStyleStore get() = graph.videoStyles

    /** Разметка текста по голосу для закраски слов. */
    val speechAligner: dev.bogjot.music.video.SpeechAligner get() = graph.speechAligner

    /** Свой текст песни для видео (исправления, цвета слов). */
    val lyricsEdits: dev.bogjot.music.video.LyricsEdits get() = graph.lyricsEdits

    suspend fun videoArtwork(url: String?): android.graphics.Bitmap? = graph.videoExporter.artwork(url)

    /** Начать делать видео с выбранными настройками (и запомнить их). */
    /** [cover] — своя обложка из Галереи вместо обложки песни (только для этого видео). */
    fun startVideo(
        source: dev.bogjot.music.video.VideoSource,
        style: dev.bogjot.music.video.VideoStyle,
        cover: android.graphics.Bitmap? = null,
        trim: dev.bogjot.music.video.VideoTrim = dev.bogjot.music.video.VideoTrim(),
        lyrics: List<dev.bogjot.music.domain.KaraokeLine> = emptyList(),
    ) {
        graph.videoStyles.save(style)
        if (graph.videoExporter.start(source, style, cover, trim, lyrics)) {
            videoEditor.value = null
        } else {
            say("Подождите: уже делаю другое видео")
        }
    }

    fun cancelVideo() = graph.videoExporter.cancel()
    fun dismissVideo() = graph.videoExporter.dismiss()

    fun deleteDownload(track: Track) {
        downloads.delete(track)
        say("Удалено с телефона")
    }

    private val _linkBusy = MutableStateFlow(false)
    val linkBusy: StateFlow<Boolean> = _linkBusy.asStateFlow()

    private val _diagnostics = MutableStateFlow<String?>(null)
    val diagnosticsResult: StateFlow<String?> = _diagnostics.asStateFlow()
    private val _diagnosticsRunning = MutableStateFlow(false)
    val diagnosticsRunning: StateFlow<Boolean> = _diagnosticsRunning.asStateFlow()

    fun playlist(id: Long): Flow<Playlist?> = library.observePlaylist(id)
    fun playlistTracks(id: Long): Flow<List<Track>> = library.observePlaylistTracks(id)

    /** Сохранить библиотеку в файл для ПК-версии. */
    fun exportForPc(uri: android.net.Uri) = launchSafely {
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val summary = dev.bogjot.music.library.PcExport.build(library)
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use {
                it.write(summary.json.toByteArray())
            }
            summary
        }
        say("Сохранено: ${result.songs} песен, плейлистов — ${result.playlists}. Перекиньте файл на компьютер")
    }

    /** Готовый файл для Riff: пока не null, показываем окно с подсказкой. */
    val riffFile = MutableStateFlow<dev.bogjot.music.library.RiffTransfer.Saved?>(null)

    /** Сохранить всю библиотеку или один плейлист в файл для плеера Riff. */
    fun exportForRiff(playlistId: Long? = null) = launchSafely {
        riffFile.value = dev.bogjot.music.library.RiffTransfer.save(getApplication(), library, playlistId)
    }

    private fun say(text: String) {
        _messages.tryEmit(text)
    }

    private fun launchSafely(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    // ---------- Ссылки ----------

    fun isLink(text: String) = importManager.supports(text)

    /** Добавить по ссылке (трек или плейлист; YouTube, YouTube Music, SoundCloud, Spotify). */
    fun importLink(input: String, playIfSingle: Boolean = false) {
        if (input.isBlank()) return
        viewModelScope.launch {
            _linkBusy.value = true
            say("Открываю ссылку…")
            try {
                report(importManager.import(input), playIfSingle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: e.javaClass.simpleName)
            } finally {
                _linkBusy.value = false
            }
        }
    }

    private suspend fun report(result: ImportManager.Result, playIfSingle: Boolean) {
        when (result) {
            is ImportManager.Result.TrackAdded -> {
                if (result.playable) {
                    say("Добавлено: ${result.artist} — ${result.title}")
                    if (playIfSingle || !player.state.value.hasMedia) {
                        library.getTrack(result.trackId)?.toMediaItem()?.let { player.playNow(it) }
                    }
                } else {
                    say("Добавлено, но на YouTube пока не нашлось: ${result.artist} — ${result.title}")
                }
            }
            is ImportManager.Result.PlaylistImported -> {
                val tail = buildString {
                    if (result.needsMatching) append(" Ищу песни на YouTube в фоне.")
                    if (result.truncated) append(" Spotify отдал только первые 100 треков.")
                }
                if (result.updated) {
                    say(
                        if (result.added == 0) "«${result.name}»: новых треков нет"
                        else "«${result.name}»: добавлено новых — ${result.added}.$tail",
                    )
                } else {
                    say("Плейлист «${result.name}»: ${result.count} треков.$tail")
                }
            }
        }
    }

    // ---------- Аккаунт Google (YouTube Music) ----------

    val signedIn: StateFlow<Boolean> = graph.accountStore.session
        .map { it?.sapisid != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, graph.ytmAccount.isSignedIn)

    fun onSignedIn(session: YtmSession) {
        graph.accountStore.save(session)
        say("Вы вошли в Google. Загружаю «Понравившуюся музыку»…")
        syncLiked()
    }

    /** Загрузить «Понравившуюся музыку» (в первый раз) или добавить новые лайки. */
    fun syncLiked() {
        viewModelScope.launch {
            _linkBusy.value = true
            try {
                graph.syncLiked(force = true)?.let { report(it, playIfSingle = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: e.javaClass.simpleName)
            } finally {
                _linkBusy.value = false
            }
        }
    }

    fun signOut() {
        graph.accountStore.clear()
        say("Вы вышли из Google. Скопированные лайки остались в библиотеке.")
    }

    // ---------- Воспроизведение ----------

    // ---------- Бесконечная лента ----------

    val radioState = graph.radio.state

    /** Включить ленту: от трека [seed] или от вашего вкуса (null). */
    fun startRadio(seed: Track? = null) {
        viewModelScope.launch {
            _linkBusy.value = true
            try {
                val items = graph.radio.start(seed)
                player.playList(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: "Не удалось включить ленту")
            } finally {
                _linkBusy.value = false
            }
        }
    }

    fun stopRadio() = graph.radio.stop()

    private fun currentAsRemote(): RemoteTrack? {
        val s = player.state.value
        val url = s.mediaId ?: return null
        val videoId = url.substringAfter("v=", "").substringBefore("&").ifEmpty { url }
        val service = if (url.contains("soundcloud")) dev.bogjot.music.sources.api.ServiceId.SOUNDCLOUD
        else dev.bogjot.music.sources.api.ServiceId.YOUTUBE_MUSIC
        return RemoteTrack(
            ref = dev.bogjot.music.sources.api.ExternalRef(service, videoId, url),
            title = s.title.orEmpty(),
            artist = s.artist.orEmpty(),
            durationMs = s.durationMs.takeIf { it > 0 },
            artworkUrl = s.artworkUri,
        )
    }

    /** Оценка текущего трека: 1 — нравится (кнопка 👍 подсвечена). */
    val currentRating: StateFlow<Int?> = player.state
        .map { it.mediaId }
        .distinctUntilChanged()
        .flatMapLatest { url -> if (url == null) flowOf(null) else library.observeRating(url) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * 👍: поставить или снять лайк. Лайк сохраняется в приложении (библиотека, лента)
     * и, если вы вошли в Google, ставится и в YouTube Music.
     */
    fun likeCurrent() = launchSafely {
        val track = currentAsRemote() ?: return@launchSafely
        val liked = currentRating.value != 1
        val id = importManager.saveRemote(track, addToLibrary = liked)
        library.setRating(id, if (liked) 1 else null)
        if (liked) graph.radio.like(track.ref.url)

        // «Понравившаяся музыка» в приложении — та же, что в YouTube Music.
        library.findPlaylistBySource(YtmAccount.LIKED_URL)?.let { playlistId ->
            if (liked) library.addToPlaylistStart(playlistId, listOf(id)) else library.removeFromPlaylist(playlistId, id)
        }

        val videoId = YtmAccount.videoIdOf(track.ref.url)
        val local = if (liked) "Нравится — добавлено в библиотеку" else "Лайк снят"
        when {
            videoId == null -> say("$local (только в приложении: это не YouTube)")
            !graph.ytmAccount.isSignedIn -> say("$local. Войдите в Google, чтобы лайки ставились и в YouTube Music")
            else -> try {
                graph.ytmAccount.setLike(videoId, liked)
                say(if (liked) "Нравится — и в YouTube Music тоже" else "Лайк снят и в YouTube Music")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("$local, но YouTube Music не принял лайк: ${e.message}")
            }
        }
    }

    /** «Не нравится»: пропустить и больше не предлагать этого исполнителя в ленте. */
    fun dislikeCurrent() = launchSafely {
        val track = currentAsRemote() ?: return@launchSafely
        val id = importManager.saveRemote(track, addToLibrary = false)
        library.setRating(id, -1)
        graph.radio.dislike(track.artist)
        library.findPlaylistBySource(YtmAccount.LIKED_URL)?.let { library.removeFromPlaylist(it, id) }
        player.next()
        // 👎 и в YouTube Music: его рекомендации тоже учатся.
        val videoId = YtmAccount.videoIdOf(track.ref.url)
        if (videoId != null && graph.ytmAccount.isSignedIn) {
            try {
                graph.ytmAccount.setRating(videoId, -1)
                say("Не нравится — и в YouTube Music тоже. Такое больше не предложу")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Не буду предлагать такое (YouTube Music не принял дизлайк: ${e.message})")
            }
        } else {
            say("Не буду предлагать такое")
        }
    }

    // ---------- Обрезка песни ----------

    /** Трек, для которого открыто окно «Обрезать песню» (окно рисует AppRoot). */
    val trimTarget = MutableStateFlow<Track?>(null)

    /** Сохранить обрезку; null с обеих сторон — играть целиком. */
    fun setTrim(track: Track, startMs: Long?, endMs: Long?) = launchSafely {
        library.setTrim(track.id, startMs, endMs)
        player.updateClipping(track.id, PlaybackContract.clipping(startMs, endMs))
        say(if (startMs == null && endMs == null) "Песня снова играет целиком" else "Песня обрезана")
    }

    // ---------- Замена версии ----------

    /** Трек, для которого открыт выбор версии (окно рисует AppRoot). */
    val versionTarget = MutableStateFlow<Track?>(null)

    /** Варианты этой песни на YouTube Music (лучшие первыми). */
    suspend fun versionsOf(track: Track): List<RemoteTrack> =
        graph.matcher.candidates(track.title, track.artist, track.durationMs).map { it.track }

    fun chooseVersion(track: Track, version: RemoteTrack) = launchSafely {
        library.replaceSource(track.id, version.ref.url, version.artworkUrl)
        if (track.downloadState != dev.bogjot.music.data.DownloadState.NONE) {
            library.getTrack(track.id)?.let { downloads.redownload(it) }
        }
        say("Версия заменена: ${version.artist} — ${version.title}")
    }

    fun previewVersion(version: RemoteTrack) {
        graph.radio.stop()
        player.playNow(version.toMediaItem())
    }

    fun playTracks(tracks: List<Track>, start: Track? = null, shuffle: Boolean = false) {
        graph.radio.stop()
        val playable = tracks.filter { it.isPlayable }
        if (playable.isEmpty()) {
            say("Нечего играть: у этих треков ещё нет звука")
            return
        }
        val items = playable.mapNotNull { it.toMediaItem() }
        val startIndex = start?.let { s -> playable.indexOfFirst { it.id == s.id } }?.coerceAtLeast(0) ?: 0
        player.playList(items, startIndex, shuffle)
    }

    fun playNext(track: Track) {
        track.toMediaItem()?.let {
            player.playNext(it)
            say("Сыграет следующим")
        } ?: say("У этого трека ещё нет звука")
    }

    fun enqueue(track: Track) {
        track.toMediaItem()?.let {
            player.enqueue(it)
            say("Добавлено в очередь")
        } ?: say("У этого трека ещё нет звука")
    }

    /** Сыграть трек из поиска; он запоминается для истории (но не попадает в библиотеку). */
    fun playRemote(track: RemoteTrack) {
        graph.radio.stop()
        viewModelScope.launch {
            val id = runCatching { importManager.saveRemote(track, addToLibrary = false) }.getOrNull()
            player.playNow(track.toMediaItem(id))
        }
    }

    /** Сыграть подборку «Похожее» начиная с трека. */
    fun playRemoteList(tracks: List<RemoteTrack>, start: RemoteTrack? = null, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        graph.radio.stop()
        val items = tracks.map { it.toMediaItem() }
        player.playList(items, start?.let { tracks.indexOf(it) }?.coerceAtLeast(0) ?: 0, shuffle)
    }

    // ---------- Настроения треков ----------

    val moodProgress = graph.moodTagger.progress

    /** Определить настроение треков, у которых его ещё нет. */
    fun ensureMoods() = graph.moodTagger.ensureRunning()

    /** Выбрать настроение вручную; null — снова определять автоматически. */
    fun setTrackMoods(track: Track, moods: Set<dev.bogjot.music.domain.MoodCategory>?) = launchSafely {
        library.setMoodManual(track.id, moods)
        if (moods == null) graph.moodTagger.ensureRunning()
    }

    // ---------- Статистика ----------

    suspend fun stats(period: dev.bogjot.music.data.StatsPeriod): dev.bogjot.music.data.Stats = library.stats(period)

    private val recapCache = HashMap<Int, Pair<Long, dev.bogjot.music.data.YearRecapData>>()

    /** Итоги года (пересчитываются не чаще раза в минуту: вкладка и истории берут одно и то же). */
    suspend fun yearRecap(year: Int): dev.bogjot.music.data.YearRecapData {
        val now = System.currentTimeMillis()
        recapCache[year]?.let { (at, data) -> if (now - at < 60_000) return data }
        return library.yearRecap(year).also { recapCache[year] = now to it }
    }

    /** Годы, за которые есть итоги (новые первыми). */
    suspend fun recapYears(): List<Int> = library.recapYears()

    private val artistPhotos = HashMap<String, String?>()

    /** Фото исполнителя из YouTube Music (для итогов года); null — не нашлось точного совпадения. */
    suspend fun artistPhoto(name: String): String? {
        val primary = TextNormalizer.primaryArtist(name).ifBlank { name }
        val key = TextNormalizer.normalize(primary)
        if (artistPhotos.containsKey(key)) return artistPhotos[key]
        val found = runCatching {
            graph.catalogSearch.searchArtists(primary)
                .firstOrNull { TextNormalizer.normalize(it.title) == key }
                ?.artworkUrl
        }.getOrNull()
        artistPhotos[key] = found
        return found
    }

    // ---------- Настроения и жанры ----------

    /** Кнопки настроений и жанров YouTube Music (грузятся один раз). */
    val moods: StateFlow<List<dev.bogjot.music.sources.ytm.MoodGroup>> = kotlinx.coroutines.flow.flow {
        emit(runCatching { graph.ytmCatalog.moods() }.getOrDefault(emptyList()))
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    suspend fun moodPlaylists(mood: dev.bogjot.music.sources.ytm.Mood) = graph.ytmCatalog.moodPlaylists(mood)

    // ---------- Текст песни ----------

    private val lyricsCache = HashMap<String, Lyrics?>()

    /** Текст текущей песни (LRCLIB с привязкой ко времени или YouTube Music). null — не нашли. */
    suspend fun lyricsFor(state: dev.bogjot.music.player.PlayerUiState): Lyrics? {
        val key = state.mediaId ?: return null
        if (lyricsCache.containsKey(key)) return lyricsCache[key]
        val result = graph.lyrics.find(
            title = state.title.orEmpty(),
            artist = state.artist.orEmpty(),
            durationMs = state.durationMs.takeIf { it > 0 },
            videoId = YtmAccount.videoIdOf(key),
        )
        lyricsCache[key] = result
        return result
    }

    /** Текст песни для видео (по названию, исполнителю и длительности). null — не нашли. */
    suspend fun videoLyrics(source: dev.bogjot.music.video.VideoSource): Lyrics? {
        val key = "video:" + source.playbackUrl
        if (lyricsCache.containsKey(key)) return lyricsCache[key]
        val result = runCatching {
            graph.lyrics.find(
                title = source.title,
                artist = source.artist,
                durationMs = source.durationMs,
                videoId = YtmAccount.videoIdOf(source.playbackUrl),
            )
        }.getOrNull()
        lyricsCache[key] = result
        return result
    }

    private val openTimedCache = HashMap<String, dev.bogjot.music.sources.ytm.AmllTtmlDb.Found?>()

    /**
     * Текст песни с точным временем слогов из открытой базы (AMLL TTML DB). null — песни там нет
     * (в базе несколько тысяч песен) или нет сети.
     */
    suspend fun openTimedLyrics(source: dev.bogjot.music.video.VideoSource): dev.bogjot.music.sources.ytm.AmllTtmlDb.Found? {
        val key = source.playbackUrl
        if (openTimedCache.containsKey(key)) return openTimedCache[key]
        val result = runCatching { graph.amllDb.find(source.title, source.artist, source.durationMs) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrNull()
        // Не запоминаем «не нашли» из-за сети надолго: следующий раз попробуем снова.
        if (result != null) openTimedCache[key] = result
        return result
    }

    // ---------- Каталог: исполнители, альбомы, подборки ----------

    /** Страница исполнителя. Без id — сначала ищем исполнителя по имени. */
    suspend fun loadArtist(id: String?, name: String): ArtistPage {
        val channelId = id ?: graph.catalogSearch.searchArtists(TextNormalizer.primaryArtist(name)).firstOrNull()?.id
            ?: throw IllegalStateException("Исполнитель «$name» не нашёлся в YouTube Music")
        return graph.ytmCatalog.artist(channelId)
    }

    /** Треки альбома или плейлиста из каталога. */
    suspend fun loadCollection(item: CatalogItem): LinkedCollection =
        graph.linkReader.resolveLink(item.url)

    /** Сохранить альбом/плейлист себе (копией, как при добавлении по ссылке). */
    fun saveCollection(item: CatalogItem) = importLink(item.url)

    fun playNextRemote(track: RemoteTrack) {
        player.playNext(track.toMediaItem())
        say("Сыграет следующим")
    }

    fun enqueueRemote(track: RemoteTrack) {
        player.enqueue(track.toMediaItem())
        say("Добавлено в очередь")
    }

    // ---------- Библиотека и плейлисты ----------

    fun saveRemote(track: RemoteTrack) = launchSafely {
        importManager.saveRemote(track)
        say("В библиотеке: ${track.artist} — ${track.title}")
    }

    fun addRemoteToPlaylist(track: RemoteTrack, playlistId: Long) = launchSafely {
        val id = importManager.saveRemote(track)
        library.addToPlaylist(playlistId, listOf(id))
        say("Добавлено в плейлист")
    }

    fun addToPlaylist(track: Track, playlistId: Long) = launchSafely {
        library.addToPlaylist(playlistId, listOf(track.id))
        say("Добавлено в плейлист")
    }

    /** Создать плейлист и, если нужно, сразу что-то в него добавить. */
    fun createPlaylist(name: String, then: (suspend (Long) -> Unit)? = null) = launchSafely {
        if (name.isBlank()) return@launchSafely
        val id = library.createPlaylist(name)
        then?.invoke(id)
        say("Плейлист «${name.trim()}» создан")
    }

    fun createPlaylistWith(name: String, track: Track) =
        createPlaylist(name) { library.addToPlaylist(it, listOf(track.id)) }

    fun createPlaylistWithRemote(name: String, track: RemoteTrack) =
        createPlaylist(name) { library.addToPlaylist(it, listOf(importManager.saveRemote(track))) }

    fun renamePlaylist(id: Long, name: String) = launchSafely {
        if (name.isNotBlank()) library.renamePlaylist(id, name)
    }

    fun deletePlaylist(id: Long) = launchSafely {
        library.deletePlaylist(id)
        say("Плейлист удалён")
    }

    fun reorderPlaylist(playlistId: Long, trackIds: List<Long>) = launchSafely {
        library.reorderPlaylist(playlistId, trackIds)
    }

    fun removeFromPlaylist(playlistId: Long, track: Track) = launchSafely {
        library.removeFromPlaylist(playlistId, track.id)
    }

    fun removeFromLibrary(track: Track) = launchSafely {
        library.removeFromLibrary(track.id)
        say("Убрано из библиотеки")
    }

    // ---------- Диагностика ----------

    fun runDiagnostics() {
        viewModelScope.launch {
            _diagnosticsRunning.value = true
            _diagnostics.value = null
            _diagnostics.value = diagnostics.checkYoutube()
            _diagnosticsRunning.value = false
        }
    }

    override fun onCleared() {
        player.release()
    }
}

fun Track.toMediaItem(): MediaItem? = playbackUrl?.let { url ->
    PlaybackContract.buildMediaItem(
        source = url,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        durationMs = durationMs,
        trackId = id,
        clipStartMs = trimStartMs,
        clipEndMs = trimEndMs,
    )
}

fun RemoteTrack.toMediaItem(trackId: Long? = null): MediaItem = PlaybackContract.buildMediaItem(
    source = ref.url,
    title = title,
    artist = artist,
    artworkUrl = artworkUrl,
    durationMs = durationMs,
    trackId = trackId,
)

/** Песня из YouTube Music (страница исполнителя и т.п.) → трек для плеера. */
fun dev.bogjot.music.sources.ytm.YtmSong.toRemote(): RemoteTrack = RemoteTrack(
    ref = dev.bogjot.music.sources.api.ExternalRef(
        dev.bogjot.music.sources.api.ServiceId.YOUTUBE_MUSIC,
        videoId,
        "https://music.youtube.com/watch?v=$videoId",
    ),
    title = title,
    artist = artist,
    durationMs = durationMs,
    artworkUrl = artworkUrl,
)

/** Трек альбома/плейлиста из каталога → трек для плеера. */
fun dev.bogjot.music.sources.api.LinkedTrack.toRemote(): RemoteTrack =
    RemoteTrack(ref = origin, title = title, artist = artist, durationMs = durationMs, artworkUrl = artworkUrl)
