package dev.bogjot.music.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Файл, который сохраняет телефон (Настройки → «Сохранить для ПК»). Формат — app/.../PcExport.kt. */
@Serializable
data class PhoneExport(
    val format: String = "",
    val version: Int = 1,
    val liked: List<Song> = emptyList(),
    val library: List<Song> = emptyList(),
    val history: List<Song> = emptyList(),
    val playlists: List<PhonePlaylist> = emptyList(),
)

@Serializable
data class PhonePlaylist(val name: String, val songs: List<Song> = emptyList())

data class ImportResult(val playlists: Int, val songs: Int)

object PhoneImport {
    const val FORMAT = "bogjot-music-library"
    /** «Мои треки» с телефона — отдельным плейлистом. */
    const val LIBRARY_NAME = "Мои треки (телефон)"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun read(file: File): PhoneExport {
        val data = runCatching { json.decodeFromString(PhoneExport.serializer(), file.readText()) }
            .getOrElse { throw IllegalArgumentException("Это не файл с телефона") }
        require(data.format == FORMAT) { "Это не файл с телефона" }
        return data
    }

    /** Добавить к библиотеке: ничего не удаляет, повторный импорт не плодит копии. */
    fun merge(d: LibraryData, e: PhoneExport): Pair<LibraryData, ImportResult> {
        fun List<Song>.addNew(new: List<Song>): List<Song> {
            val known = map { it.url }.toSet()
            return this + new.distinctBy { it.url }.filterNot { it.url in known }
        }
        val incoming = buildList {
            if (e.library.isNotEmpty()) add(PhonePlaylist(LIBRARY_NAME, e.library))
            addAll(e.playlists)
        }.filter { it.songs.isNotEmpty() }
        var playlists = d.playlists
        incoming.forEach { p ->
            val same = playlists.firstOrNull { it.name == p.name }
            playlists = if (same != null) {
                playlists.map { if (it.id == same.id) it.copy(songs = it.songs.addNew(p.songs)) else it }
            } else {
                playlists + Playlist(java.util.UUID.randomUUID().toString(), p.name, p.songs.distinctBy { it.url })
            }
        }
        val all = (e.liked + e.library + e.playlists.flatMap { it.songs }).map { it.url }.toSet()
        val result = d.copy(
            liked = d.liked.addNew(e.liked),
            history = d.history.addNew(e.history).take(300),
            playlists = playlists,
        )
        return result to ImportResult(incoming.size, all.size)
    }
}
