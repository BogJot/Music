package dev.bogjot.music.library

import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.Track
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/**
 * Файл для переноса библиотеки на ПК: понравившиеся, «Мои треки», плейлисты и история.
 * Формат читает ПК-версия (desktop/PhoneImport.kt) — менять поля только вместе с ней.
 */
object PcExport {
    const val FORMAT = "bogjot-music-library"

    data class Summary(val json: String, val playlists: Int, val songs: Int)

    suspend fun build(library: LibraryRepository): Summary {
        val liked = library.likedTracks()
        val mine = library.observeLibrary("").first()
        val history = library.observeRecent(300).first()
        val playlists = library.observePlaylists().first().map { p ->
            p.name to library.observePlaylistTracks(p.id).first()
        }
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("liked", songs(liked))
            .put("library", songs(mine))
            .put("history", songs(history))
            .put(
                "playlists",
                JSONArray().apply {
                    playlists.forEach { (name, tracks) -> put(JSONObject().put("name", name).put("songs", songs(tracks))) }
                },
            )
        val total = (liked + mine + playlists.flatMap { it.second }).map { it.id }.toSet().size
        return Summary(root.toString(1), playlists.size, total)
    }

    private fun songs(tracks: List<Track>) = JSONArray().apply { tracks.mapNotNull(::song).forEach { put(it) } }

    private fun song(t: Track): JSONObject? {
        val spotify = t.originService == "SPOTIFY"
        val url = when {
            spotify && t.originId.isNotBlank() -> "https://open.spotify.com/track/${t.originId}"
            else -> t.playbackUrl ?: return null
        }
        return JSONObject()
            .put("url", url)
            .put("title", t.title)
            .put("artist", t.artist)
            .put("durationMs", t.durationMs ?: JSONObject.NULL)
            .put("artworkUrl", t.artworkUrl ?: JSONObject.NULL)
            .put("service", t.originService)
            .put("playable", !spotify)
            .put("matchedUrl", if (spotify) t.playbackUrl ?: JSONObject.NULL else JSONObject.NULL)
    }
}
