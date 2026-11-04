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
import dev.bogjot.music.sources.api.RemoteTrack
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Общее состояние приложения: плеер, библиотека, плейлисты, добавление по ссылкам. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as MusicApp).graph
    private val library = graph.library
    private val importManager = graph.importManager
    private val diagnostics = Diagnostics(graph.streamResolver, graph.okHttpClient)

    val player = PlayerConnection(app, viewModelScope)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Короткие сообщения для всплывающей подсказки внизу экрана. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val libraryQuery = MutableStateFlow("")

    val libraryTracks: StateFlow<List<Track>> = libraryQuery
        .flatMapLatest { library.observeLibrary(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<PlaylistSummary>> = library.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val importProgress: StateFlow<ImportManager.Progress?> = importManager.progress

    private val _linkBusy = MutableStateFlow(false)
    val linkBusy: StateFlow<Boolean> = _linkBusy.asStateFlow()

    private val _diagnostics = MutableStateFlow<String?>(null)
    val diagnosticsResult: StateFlow<String?> = _diagnostics.asStateFlow()
    private val _diagnosticsRunning = MutableStateFlow(false)
    val diagnosticsRunning: StateFlow<Boolean> = _diagnosticsRunning.asStateFlow()

    fun playlist(id: Long): Flow<Playlist?> = library.observePlaylist(id)
    fun playlistTracks(id: Long): Flow<List<Track>> = library.observePlaylistTracks(id)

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
                when (val result = importManager.import(input)) {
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
                        say("Плейлист «${result.name}»: ${result.count} треков.$tail")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(e.message ?: e.javaClass.simpleName)
            } finally {
                _linkBusy.value = false
            }
        }
    }

    // ---------- Воспроизведение ----------

    fun playTracks(tracks: List<Track>, start: Track? = null, shuffle: Boolean = false) {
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

    fun playRemote(track: RemoteTrack) = player.playNow(track.toMediaItem())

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
    )
}

fun RemoteTrack.toMediaItem(): MediaItem = PlaybackContract.buildMediaItem(
    source = ref.url,
    title = title,
    artist = artist,
    artworkUrl = artworkUrl,
    durationMs = durationMs,
)
