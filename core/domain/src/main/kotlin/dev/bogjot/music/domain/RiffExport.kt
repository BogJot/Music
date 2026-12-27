package dev.bogjot.music.domain

/**
 * Файл с плейлистами для плеера Riff (Android и ПК). Формат взят из его исходников (import.js, github.com/rootscripts):
 * - Riff на телефоне при `app = "Riff"` дополняет уже перенесённые плейлисты с тем же именем (повторный перенос не
 *   создаёт копий), а `favorites` кладёт в «Избранное»;
 * - Riff на ПК читает только `playlists`, поэтому понравившиеся есть и отдельным плейлистом;
 * - другой плеер с именем Riff (leovaldez2k22) читает из этого же файла `items` — как в выгрузке Spotify.
 */
object RiffExport {
    /** [link] — YouTube или SoundCloud; без неё Riff найдёт песню сам по исполнителю и названию. */
    data class Song(
        val title: String,
        val artist: String,
        val album: String? = null,
        val durationMs: Long? = null,
        val cover: String? = null,
        val link: String? = null,
    )

    data class Playlist(val name: String, val songs: List<Song>)

    /** [songs] — разных песен в файле, [searched] — из них без ссылки (Riff будет искать их сам). */
    data class Result(val json: String, val playlists: Int, val songs: Int, val searched: Int)

    fun build(playlists: List<Playlist>, liked: List<Song> = emptyList()): Result {
        val all = (listOfNotNull(liked.takeIf { it.isNotEmpty() }?.let { Playlist(LIKED, it) }) + playlists)
            .map { it.copy(songs = it.songs.filter { s -> s.title.isNotBlank() }) }
            .filter { it.songs.isNotEmpty() }
        val json = buildString {
            append("{\"app\":\"Riff\"")
            if (liked.isNotEmpty()) append(",\"favorites\":").append(liked.filter { it.title.isNotBlank() }.joinToString(",", "[", "]", transform = ::track))
            append(",\"playlists\":[\n")
            append(
                all.joinToString(",\n") { p ->
                    val cover = p.songs.firstNotNullOfOrNull { it.cover }.orEmpty()
                    "{\"name\":${quote(p.name.ifBlank { "Плейлист" })},\"cover\":${quote(cover)}," +
                        "\"tracks\":${p.songs.joinToString(",\n", "[", "]", transform = ::track)}," +
                        "\"items\":${p.songs.joinToString(",", "[", "]", transform = ::spotifyItem)}}"
                },
            )
            append("\n]}")
        }
        val unique = all.flatMap { it.songs }.distinctBy { source(it).id }
        return Result(json, all.size, unique.size, unique.count { source(it).url.isEmpty() })
    }

    /** Имя файла из названия плейлиста: без знаков, которые нельзя в именах файлов. */
    fun fileName(playlist: String?): String {
        val clean = playlist.orEmpty().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim(' ', '.').take(60).trim()
        return if (clean.isEmpty()) "Riff.json" else "Riff - $clean.json"
    }

    const val LIKED = "Понравившиеся"
    const val MINE = "Мои треки"

    private class Source(val platform: String, val id: String, val url: String)

    private val youtube = Regex("""^https?://(?:[\w-]+\.)?(?:youtube\.com/(?:watch\?(?:[^#]*&)?v=|shorts/|embed/)|youtu\.be/)([\w-]{11})(?![\w-])""")
    private val soundcloud = Regex("""^https?://(?:[\w-]+\.)?soundcloud\.com/\S+$""")

    private fun source(s: Song): Source {
        val link = s.link.orEmpty().trim()
        youtube.find(link)?.let { m ->
            val id = m.groupValues[1]
            return Source("ytmusic", id, "https://music.youtube.com/watch?v=$id")
        }
        if (soundcloud.matches(link)) return Source("soundcloud", link, link)
        // «sp_» — так Riff сам помечает песни, которые надо искать по названию.
        val key = "${s.artist} - ${s.title}".lowercase()
        return Source("ytmusic", "sp_" + Integer.toHexString(key.hashCode()) + key.length, "")
    }

    private fun track(s: Song): String {
        val from = source(s)
        val cover = quote(s.cover.orEmpty())
        return "{\"title\":${quote(s.title)},\"artist\":${quote(s.artist)},\"album\":${quote(s.album.orEmpty())}," +
            "\"duration\":${((s.durationMs ?: 0) + 500) / 1000},\"platform\":\"${from.platform}\",\"source\":\"${from.platform}\"," +
            "\"id\":${quote(from.id)},\"url\":${quote(from.url)},\"cover\":$cover,\"thumbnail\":$cover}"
    }

    private fun spotifyItem(s: Song) =
        "{\"track\":{\"trackName\":${quote(s.title)},\"artistName\":${quote(s.artist)},\"albumName\":${quote(s.album.orEmpty())}}}"

    private fun quote(text: String) = buildString {
        append('"')
        for (c in text) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c < ' ' || c == '\u2028' || c == '\u2029' || c.isSurrogate() -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
