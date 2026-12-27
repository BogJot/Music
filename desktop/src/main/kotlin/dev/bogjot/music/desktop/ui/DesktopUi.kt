package dev.bogjot.music.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bogjot.music.domain.RiffExport
import dev.bogjot.music.desktop.AppGraph
import dev.bogjot.music.desktop.Song
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.SearchSource
import dev.bogjot.music.sources.api.SourceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File

/** Экраны программы. */
sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Liked : Screen
    data object Downloads : Screen
    data object History : Screen
    data object OpenLink : Screen
    data class Playlist(val id: String) : Screen

    /** Альбом или плейлист по ссылке (из поиска, со страницы исполнителя или вставленной). */
    data class Collection(val url: String, val title: String? = null, val artworkUrl: String? = null) : Screen
    data class Artist(val channelId: String, val name: String) : Screen
}

enum class Panel { NONE, QUEUE, LYRICS, SOUND }

enum class SearchTab(val title: String, val source: SearchSource?) {
    SONGS("Песни", SearchSource.YOUTUBE_MUSIC),
    YOUTUBE("YouTube", SearchSource.YOUTUBE),
    SOUNDCLOUD("SoundCloud", SearchSource.SOUNDCLOUD),
    ALBUMS("Альбомы", null),
    ARTISTS("Исполнители", null),
}

/** Состояние интерфейса и действия, общие для всех экранов. */
class DesktopUi(val graph: AppGraph) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    private val backStack = mutableStateListOf<Screen>()
    val canGoBack: Boolean get() = backStack.isNotEmpty()

    var panel by mutableStateOf(Panel.NONE)
    var message by mutableStateOf<String?>(null)
        private set
    /** Окно «Подключение» (прокси / VPN). */
    var showNetwork by mutableStateOf(false)
    private var messageJob: Job? = null

    /** Песни, для которых открыт диалог «Новый плейлист» (null — диалог закрыт). */
    var newPlaylistFor by mutableStateOf<List<Song>?>(null)

    fun open(target: Screen) {
        if (target == screen) return
        backStack.add(screen)
        if (backStack.size > 50) backStack.removeAt(0)
        screen = target
    }

    /** Переход из бокового меню: история «назад» начинается заново. */
    fun openRoot(target: Screen) {
        backStack.clear()
        screen = target
    }

    fun goBack() {
        if (backStack.isNotEmpty()) screen = backStack.removeAt(backStack.size - 1)
    }

    fun toast(text: String) {
        message = text
        messageJob?.cancel()
        messageJob = scope.launch {
            delay(3500)
            message = null
        }
    }

    fun togglePanel(target: Panel) {
        panel = if (panel == target) Panel.NONE else target
    }

    // ---------- Действия с песнями ----------

    fun play(songs: List<Song>, index: Int = 0) = graph.player.playList(songs, index)

    fun shuffle(songs: List<Song>) = graph.player.playShuffled(songs)

    fun playNext(song: Song) {
        graph.player.playNext(song)
        toast("Сыграет следующей: ${song.title}")
    }

    fun addToQueue(songs: List<Song>) {
        graph.player.addToQueue(songs)
        toast(if (songs.size == 1) "В очереди: ${songs[0].title}" else "В очередь: ${songsCount(songs.size)}")
    }

    fun toggleLike(song: Song) {
        val liked = graph.library.isLiked(song)
        graph.library.toggleLike(song)
        toast(if (liked) "Убрано из «Понравившихся»" else "Добавлено в «Понравившиеся»")
    }

    fun addToPlaylist(playlistId: String, songs: List<Song>) {
        graph.library.addToPlaylist(playlistId, songs)
        val name = graph.library.data.value.playlists.firstOrNull { it.id == playlistId }?.name.orEmpty()
        toast("Добавлено в «$name»")
    }

    fun createPlaylist(name: String, songs: List<Song>) {
        val id = graph.library.createPlaylist(name, songs)
        newPlaylistFor = null
        toast("Плейлист «${name.ifBlank { "Новый плейлист" }}» создан")
        if (songs.isEmpty()) openRoot(Screen.Playlist(id))
    }

    fun download(songs: List<Song>) {
        graph.downloads.download(songs)
        toast(if (songs.size == 1) "Скачиваю: ${songs[0].title}" else "Скачиваю ${songsCount(songs.size)}")
    }

    /** Песня и похожие на неё (радио YouTube Music). */
    fun radio(song: Song) {
        toast("Подбираю похожие на «${song.title}»…")
        scope.launch {
            val more = withContext(Dispatchers.IO) {
                runCatching { graph.newPipe.radio(song.matchedUrl ?: song.url) }.getOrDefault(emptyList())
            }
            play(listOf(song) + more.map(Song::of).filterNot { it.url == song.url })
        }
    }

    /** Выбрать файл с телефона и добавить его содержимое в библиотеку. */
    fun importFromPhone() {
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Файл с телефона (music-library.json)", java.awt.FileDialog.LOAD)
        dialog.file = "*.json"
        dialog.isVisible = true
        val name = dialog.file ?: return
        val file = File(dialog.directory, name)
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { dev.bogjot.music.desktop.PhoneImport.read(file) } }
            result.onSuccess { export ->
                val r = graph.library.importFromPhone(export)
                toast("Перенесено: песен — ${r.songs}, плейлистов — ${r.playlists}")
            }.onFailure { toast(it.message ?: "Не получилось прочитать файл") }
        }
    }

    /** Сохранить всю библиотеку или один плейлист в файл для плеера Riff. */
    fun exportForRiff(playlist: dev.bogjot.music.desktop.Playlist? = null) {
        val data = graph.library.data.value
        fun songs(list: List<Song>) = list.map {
            RiffExport.Song(it.title, it.artist, null, it.durationMs, it.artworkUrl, it.matchedUrl ?: it.url)
        }
        val lists = (playlist?.let(::listOf) ?: data.playlists).map { RiffExport.Playlist(it.name, songs(it.songs)) }
        val result = RiffExport.build(lists, if (playlist == null) songs(data.liked) else emptyList())
        if (result.songs == 0) {
            toast("Нечего переносить: здесь пока нет песен")
            return
        }
        val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Файл для Riff", java.awt.FileDialog.SAVE)
        dialog.file = RiffExport.fileName(playlist?.name)
        dialog.isVisible = true
        val name = dialog.file ?: return
        val file = File(dialog.directory, if (name.endsWith(".json", ignoreCase = true)) name else "$name.json")
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { file.writeText(result.json) } }
                .onSuccess { toast("Песен: ${result.songs}. В Riff: настройки → Integrations → JSON Playlist → Import") }
                .onFailure { toast("Не удалось сохранить файл: ${it.message}") }
        }
    }

    fun openFolder(folder: File) {
        runCatching { Desktop.getDesktop().open(folder) }.onFailure { toast("Не удалось открыть папку: ${folder.path}") }
    }

    // ---------- Загрузка данных для экранов ----------

    suspend fun search(query: String, tab: SearchTab): Result<SearchResults> = withContext(Dispatchers.IO) {
        runCatching {
            when {
                tab.source != null -> SearchResults(songs = graph.newPipe.search(query, tab.source).map(Song::of))
                tab == SearchTab.ALBUMS -> SearchResults(items = graph.newPipe.searchAlbums(query))
                else -> SearchResults(items = graph.newPipe.searchArtists(query))
            }
        }
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching { graph.newPipe.suggestions(query) }.getOrDefault(emptyList())
    }

    /** Что лежит по ссылке (YouTube, YouTube Music, SoundCloud, Spotify). */
    suspend fun resolveLink(input: String): Result<LinkedCollection> = withContext(Dispatchers.IO) {
        runCatching {
            val text = input.trim()
            when {
                graph.spotify.supportsLink(text) -> graph.spotify.resolveLink(text)
                graph.newPipe.supportsLink(text) -> graph.newPipe.resolveLink(text)
                else -> throw SourceException.Unsupported(text)
            }
        }
    }

    fun looksLikeLink(text: String): Boolean {
        val t = text.trim()
        return t.startsWith("http://") || t.startsWith("https://") || t.contains("youtu.be/") ||
            t.contains("spotify.com/") || t.contains("soundcloud.com/") || t.contains("youtube.com/")
    }

    fun openItem(item: CatalogItem) {
        when (item.kind) {
            CatalogItem.Kind.ARTIST -> open(Screen.Artist(item.id, item.title))
            CatalogItem.Kind.PLAYLIST -> open(Screen.Collection(item.url, item.title, item.artworkUrl))
            CatalogItem.Kind.SONG -> play(
                listOf(Song(item.url, item.title, item.subtitle.orEmpty(), null, item.artworkUrl)),
            )
        }
    }

    fun errorText(e: Throwable): String = when (e) {
        is SourceException -> e.message ?: "Ошибка"
        is java.io.IOException -> "Нет связи с сервисом: ${e.message ?: "проверьте интернет"}"
        else -> e.message ?: e.javaClass.simpleName
    }
}

data class SearchResults(val songs: List<Song> = emptyList(), val items: List<CatalogItem> = emptyList())
