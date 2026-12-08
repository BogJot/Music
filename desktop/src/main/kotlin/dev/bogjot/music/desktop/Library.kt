package dev.bogjot.music.desktop

import dev.bogjot.music.sources.api.LinkedTrack
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.ServiceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Песня в библиотеке ПК-версии. [url] — адрес трека (YouTube, SoundCloud или Spotify).
 * Spotify-треки нельзя играть напрямую: для них ищется пара на YouTube Music ([matchedUrl]).
 */
@Serializable
data class Song(
    val url: String,
    val title: String,
    val artist: String,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
    val service: String = ServiceId.YOUTUBE_MUSIC.name,
    val playable: Boolean = true,
    val matchedUrl: String? = null,
    /** Скачанный MP3 (если есть). */
    val file: String? = null,
) {
    val label: String get() = "$artist — $title"

    companion object {
        fun of(track: RemoteTrack) = Song(
            url = track.ref.url,
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl,
            service = track.ref.service.name,
        )

        fun of(track: LinkedTrack) = Song(
            url = track.origin.url,
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl,
            service = track.origin.service.name,
            playable = track.playable,
        )
    }
}

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val songs: List<Song> = emptyList(),
)

/** Басс-буст, скорость и тон (как в приложении на телефоне). */
@Serializable
data class SoundSettings(
    val bassDb: Float = 0f,
    val bassHz: Float = 80f,
    val speed: Float = 1f,
    /** Тон вместе со скоростью (slowed / nightcore). */
    val pitchWithSpeed: Boolean = false,
    val pitchSemitones: Float = 0f,
    /** Ревёрб: сколько эха (0 — выкл), размер зала, глухость — всё 0..1. */
    val reverbMix: Float = 0f,
    val reverbSize: Float = 0.5f,
    val reverbDamping: Float = 0.5f,
) {
    val pitch: Float get() = if (pitchWithSpeed) speed else Math.pow(2.0, pitchSemitones / 12.0).toFloat()
    val changed: Boolean get() = bassDb > 0f || speed != 1f || (!pitchWithSpeed && pitchSemitones != 0f) || reverbMix > 0f
}

@Serializable
data class LibraryData(
    val liked: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val history: List<Song> = emptyList(),
    val downloads: List<Song> = emptyList(),
    val searches: List<String> = emptyList(),
    val volume: Float = 0.8f,
    /** Когда очередь кончилась — продолжать похожими песнями. */
    val autoplay: Boolean = true,
    val sound: SoundSettings = SoundSettings(),
)

/** Библиотека в одном файле JSON. Изменения сохраняются на диск через полсекунды. */
class LibraryStore(private val file: File, private val scope: CoroutineScope) {
    private val _data = MutableStateFlow(load())
    val data: StateFlow<LibraryData> = _data.asStateFlow()
    private var saveJob: Job? = null

    fun update(change: (LibraryData) -> LibraryData) {
        _data.update(change)
        saveJob?.cancel()
        saveJob = scope.launch(Dispatchers.IO) {
            delay(SAVE_DELAY_MS)
            save(_data.value)
        }
    }

    /** Сохранить сразу (при закрытии программы). */
    fun flush() {
        saveJob?.cancel()
        save(_data.value)
    }

    // ---------- Лайки ----------

    fun isLiked(song: Song): Boolean = _data.value.liked.any { it.url == song.url }

    fun toggleLike(song: Song) = update { d ->
        if (d.liked.any { it.url == song.url }) {
            d.copy(liked = d.liked.filterNot { it.url == song.url })
        } else {
            d.copy(liked = listOf(song.withFile(d)) + d.liked)
        }
    }

    // ---------- Плейлисты ----------

    fun createPlaylist(name: String, songs: List<Song> = emptyList()): String {
        val id = UUID.randomUUID().toString()
        update { it.copy(playlists = it.playlists + Playlist(id, name.ifBlank { "Новый плейлист" }, songs.distinctBy(Song::url))) }
        return id
    }

    fun renamePlaylist(id: String, name: String) = updatePlaylist(id) { it.copy(name = name.ifBlank { it.name }) }

    fun deletePlaylist(id: String) = update { d -> d.copy(playlists = d.playlists.filterNot { it.id == id }) }

    fun addToPlaylist(id: String, songs: List<Song>) = updatePlaylist(id) { p ->
        val known = p.songs.map { it.url }.toSet()
        p.copy(songs = p.songs + songs.filterNot { it.url in known }.distinctBy(Song::url))
    }

    fun removeFromPlaylist(id: String, song: Song) = updatePlaylist(id) { p -> p.copy(songs = p.songs.filterNot { it.url == song.url }) }

    fun moveInPlaylist(id: String, from: Int, to: Int) = updatePlaylist(id) { p ->
        if (from !in p.songs.indices || to !in p.songs.indices) return@updatePlaylist p
        val list = p.songs.toMutableList()
        list.add(to, list.removeAt(from))
        p.copy(songs = list)
    }

    private fun updatePlaylist(id: String, change: (Playlist) -> Playlist) = update { d ->
        d.copy(playlists = d.playlists.map { if (it.id == id) change(it) else it })
    }

    /** Перенос с телефона (файл из «Сохранить для ПК»). */
    fun importFromPhone(export: PhoneExport): ImportResult {
        var result = ImportResult(0, 0)
        update { d -> PhoneImport.merge(d, export).also { result = it.second }.first }
        return result
    }

    // ---------- История, поиск, настройки ----------

    fun addHistory(song: Song) = update { d ->
        d.copy(history = (listOf(song) + d.history.filterNot { it.url == song.url }).take(MAX_HISTORY))
    }

    fun clearHistory() = update { it.copy(history = emptyList()) }

    fun addSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        update { d -> d.copy(searches = (listOf(q) + d.searches.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_SEARCHES)) }
    }

    fun setVolume(volume: Float) = update { it.copy(volume = volume.coerceIn(0f, 1f)) }

    fun setSound(sound: SoundSettings) = update { it.copy(sound = sound) }

    fun setAutoplay(on: Boolean) = update { it.copy(autoplay = on) }

    // ---------- Пары для Spotify и скачанное ----------

    /** Запомнить найденную на YouTube пару для трека (везде, где он лежит). */
    fun rememberMatch(song: Song, matchedUrl: String) = replaceEverywhere(song.url) { it.copy(matchedUrl = matchedUrl) }

    fun markDownloaded(song: Song, file: File) {
        update { d ->
            val saved = song.copy(file = file.path)
            d.copy(downloads = listOf(saved) + d.downloads.filterNot { it.url == song.url })
        }
        replaceEverywhere(song.url) { it.copy(file = file.path) }
    }

    fun removeDownload(song: Song) {
        song.file?.let { runCatching { File(it).delete() } }
        update { d -> d.copy(downloads = d.downloads.filterNot { it.url == song.url }) }
        replaceEverywhere(song.url) { it.copy(file = null) }
    }

    /** Скачанный файл этой песни, если он ещё на месте. */
    fun fileFor(song: Song): File? {
        val path = song.file ?: _data.value.downloads.firstOrNull { it.url == song.url }?.file ?: return null
        return File(path).takeIf { it.isFile }
    }

    private fun Song.withFile(d: LibraryData): Song =
        if (file != null) this else copy(file = d.downloads.firstOrNull { it.url == url }?.file)

    private fun replaceEverywhere(url: String, change: (Song) -> Song) = update { d ->
        fun List<Song>.fix() = map { if (it.url == url) change(it) else it }
        d.copy(
            liked = d.liked.fix(),
            history = d.history.fix(),
            downloads = d.downloads.fix(),
            playlists = d.playlists.map { p -> p.copy(songs = p.songs.fix()) },
        )
    }

    // ---------- Файл ----------

    private fun load(): LibraryData = runCatching {
        if (file.isFile) json.decodeFromString(LibraryData.serializer(), file.readText()) else LibraryData()
    }.getOrElse {
        // Испорченный файл не стираем — откладываем в сторону, чтобы можно было достать.
        runCatching { file.copyTo(File(file.path + ".broken"), overwrite = true) }
        LibraryData()
    }

    @Synchronized
    private fun save(data: LibraryData) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.path + ".tmp")
            temp.writeText(json.encodeToString(LibraryData.serializer(), data))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    private companion object {
        const val SAVE_DELAY_MS = 500L
        const val MAX_HISTORY = 300
        const val MAX_SEARCHES = 20
        val json = Json {
            ignoreUnknownKeys = true
            prettyPrint = true
            encodeDefaults = true
        }
    }
}
