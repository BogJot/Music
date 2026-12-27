package dev.bogjot.music.library

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.Track
import dev.bogjot.music.domain.RiffExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Плейлисты для плеера Riff: файл в «Загрузках», который потом выбирают в самом Riff. */
object RiffTransfer {
    data class Saved(val uri: Uri, val fileName: String, val playlists: Int, val songs: Int, val searched: Int)

    /** Вся библиотека ([playlistId] = null) или один плейлист. */
    suspend fun save(context: Context, library: LibraryRepository, playlistId: Long? = null): Saved = withContext(Dispatchers.IO) {
        val chosen = library.observePlaylists().first().filter { playlistId == null || it.id == playlistId }
        val lists = chosen.map { RiffExport.Playlist(it.name, songs(library.observePlaylistTracks(it.id).first())) }
        val result = if (playlistId != null) {
            RiffExport.build(lists)
        } else {
            val mine = RiffExport.Playlist(RiffExport.MINE, songs(library.observeLibrary("").first()))
            RiffExport.build(lists + mine, songs(library.likedTracks()))
        }
        check(result.songs > 0) { "Нечего переносить: здесь пока нет песен" }
        val name = RiffExport.fileName(chosen.singleOrNull()?.name.takeIf { playlistId != null })
        val (uri, savedName) = write(context, name, result.json.toByteArray())
        Saved(uri, savedName, result.playlists, result.songs, result.searched)
    }

    private fun write(context: Context, name: String, bytes: ByteArray): Pair<Uri, String> {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Не удалось создать файл в «Загрузках»")
        try {
            resolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        // Если такой файл уже был, система добавляет к имени « (1)» — показываем настоящее имя.
        val saved = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return uri to (saved ?: name)
    }

    fun share(context: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Отправить файл"))
    }

    private fun songs(tracks: List<Track>) = tracks.map {
        RiffExport.Song(it.title, it.artist, it.album, it.durationMs, it.artworkUrl, it.playbackUrl)
    }
}
