package dev.bogjot.music.desktop

import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.sources.api.ArtworkUrl
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Скачивание песен в MP3 (с обложкой, названием и исполнителем) в папку «Музыка\BogJot Music».
 * Скачанные песни играют без интернета. По одной за раз, чтобы не злить YouTube.
 */
class Downloads(
    private val scope: CoroutineScope,
    private val client: OkHttpClient,
    private val resolver: StreamResolver,
    private val matcher: TrackMatcher,
    private val proxy: StreamProxy,
    private val library: LibraryStore,
    private val onDownloaded: (Song) -> Unit,
) {
    /** Песня в очереди загрузок: сколько скачано (0..1) или почему не получилось. */
    data class Task(val song: Song, val fraction: Float = 0f, val error: String? = null)

    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    val tasks: StateFlow<List<Task>> = _tasks.asStateFlow()
    private var worker: Job? = null

    fun download(songs: List<Song>) {
        val busy = _tasks.value.map { it.song.url }.toSet()
        val fresh = songs.filter { it.url !in busy && library.fileFor(it) == null }.distinctBy { it.url }
        if (fresh.isEmpty()) return
        _tasks.update { it + fresh.map { s -> Task(s) } }
        ensureRunning()
    }

    fun retry(song: Song) {
        _tasks.update { list -> list.map { if (it.song.url == song.url) it.copy(error = null, fraction = 0f) else it } }
        ensureRunning()
    }

    fun dismiss(song: Song) = _tasks.update { list -> list.filterNot { it.song.url == song.url && it.error != null } }

    private fun ensureRunning() {
        if (worker?.isActive == true) return
        worker = scope.launch(Dispatchers.IO) {
            while (true) {
                val task = _tasks.value.firstOrNull { it.error == null } ?: break
                try {
                    val file = downloadOne(task.song) { f -> progress(task.song, f) }
                    val saved = task.song.copy(file = file.path)
                    library.markDownloaded(task.song, file)
                    onDownloaded(saved)
                    _tasks.update { list -> list.filterNot { it.song.url == task.song.url } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val reason = e.message ?: "не удалось скачать"
                    _tasks.update { list -> list.map { if (it.song.url == task.song.url) it.copy(error = reason) else it } }
                }
            }
        }
    }

    private fun progress(song: Song, fraction: Float) =
        _tasks.update { list -> list.map { if (it.song.url == song.url) it.copy(fraction = fraction) else it } }

    private suspend fun downloadOne(song: Song, onFraction: (Float) -> Unit): File {
        val ffmpeg = Ffmpeg.path ?: throw IOException("не найден ffmpeg")
        val url = if (song.playable) {
            song.url
        } else {
            song.matchedUrl ?: matcher.findBest(song.title, song.artist, song.durationMs)?.track?.ref?.url
                ?.also { library.rememberMatch(song, it) }
            ?: throw IOException("не нашлось на YouTube")
        }
        resolver.invalidate(url) // свежая ссылка, чтобы не протухла посреди загрузки
        val resolved = resolver.resolve(url)
        val work = File(AppDirs.cache, "download").apply { mkdirs() }
        val audio = File(work, "audio.tmp")
        val cover = File(work, "cover.jpg")
        try {
            val input: AudioInput = when (val source = resolved.source) {
                is PlaybackSource.Progressive -> {
                    proxy.download(source.url, source.http, audio) { onFraction(it * 0.85f) }
                    AudioInput(audio.path)
                }
                is PlaybackSource.DashManifest -> {
                    proxy.download(source.baseUrl, source.http, audio) { onFraction(it * 0.85f) }
                    AudioInput(audio.path)
                }
                is PlaybackSource.Hls -> AudioInput(source.url, source.http.headers)
            }
            val hasCover = downloadCover(song.artworkUrl ?: resolved.track.artworkUrl, cover)
            val target = uniqueFile(AppDirs.music, "${song.artist} - ${song.title}")
            val partial = File(target.path + ".part")
            convert(ffmpeg, input, if (hasCover) cover else null, song, partial)
            onFraction(1f)
            if (!partial.renameTo(target)) throw IOException("не удалось сохранить файл")
            return target
        } finally {
            audio.delete()
            cover.delete()
        }
    }

    private fun downloadCover(url: String?, target: File): Boolean {
        val address = ArtworkUrl.sized(url, ArtworkUrl.LARGE) ?: return false
        return runCatching {
            client.newCall(Request.Builder().url(address).build()).execute().use { r ->
                if (!r.isSuccessful) return false
                target.writeBytes(r.body?.bytes() ?: return false)
            }
            target.length() > 0
        }.getOrDefault(false)
    }

    /** MP3 ~190 кбит/с с обложкой и подписями (видны в проводнике и любом плеере). */
    private fun convert(ffmpeg: String, input: AudioInput, cover: File?, song: Song, output: File) {
        val command = buildList {
            addAll(listOf(ffmpeg, "-y", "-nostdin", "-hide_banner", "-loglevel", "error"))
            if (input.location.startsWith("http")) {
                input.headers["User-Agent"]?.let { addAll(listOf("-user_agent", it)) }
            }
            addAll(listOf("-i", input.location))
            if (cover != null) addAll(listOf("-i", cover.path))
            addAll(listOf("-map", "0:a:0"))
            if (cover != null) {
                addAll(listOf("-map", "1:v:0", "-c:v", "mjpeg", "-disposition:v", "attached_pic"))
                addAll(listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)"))
            }
            addAll(listOf("-c:a", "libmp3lame", "-q:a", "2", "-id3v2_version", "3"))
            addAll(listOf("-metadata", "title=${song.title}", "-metadata", "artist=${song.artist}"))
            addAll(listOf("-f", "mp3", output.path))
        }
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val log = process.inputStream.bufferedReader().readText()
        val code = process.waitFor()
        if (code != 0 || !output.isFile || output.length() == 0L) {
            output.delete()
            throw IOException("ffmpeg не смог сохранить MP3: ${log.lines().lastOrNull { it.isNotBlank() }?.take(160) ?: "код $code"}")
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        val safe = name.replace(Regex("""[\\/:*?"<>|\r\n\t]"""), "_").trim().trimEnd('.').take(150).ifBlank { "Песня" }
        var file = File(dir, "$safe.mp3")
        var n = 2
        while (file.exists()) file = File(dir, "$safe ($n).mp3").also { n++ }
        return file
    }
}
