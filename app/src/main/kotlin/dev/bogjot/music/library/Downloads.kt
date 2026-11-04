package dev.bogjot.music.library

import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.Track
import dev.bogjot.music.sources.api.HttpProfile
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

/**
 * Скачивание музыки на телефон для прослушивания без интернета.
 * Очередь хранится в базе, поэтому после перезапуска приложения скачивание продолжается.
 * Треки из Spotify скачиваются после того, как для них найдена пара на YouTube.
 */
class Downloads(
    private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val resolver: StreamResolver,
    private val client: OkHttpClient,
    private val dir: File,
) {
    data class Progress(val title: String, val fraction: Float, val remaining: Int, val failed: Int)

    private val _progress = MutableStateFlow<Progress?>(null)

    /** Что скачивается сейчас (null — ничего). */
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private var job: Job? = null
    private var failed = 0

    /** Поставить треки в очередь скачивания. */
    fun download(tracks: List<Track>) {
        val ids = tracks.filter { !it.isDownloaded }.map { it.id }
        if (ids.isEmpty()) return
        scope.launch {
            library.queueDownloads(ids)
            ensureRunning()
        }
    }

    /** Удалить скачанный файл (трек остаётся в библиотеке). */
    fun delete(track: Track) {
        scope.launch {
            withContext(Dispatchers.IO) {
                library.localPathOf(track.id)?.let { File(it).delete() }
            }
            library.clearDownload(track.id)
        }
    }

    /** Перекачать трек (после замены версии). */
    fun redownload(track: Track) {
        scope.launch {
            withContext(Dispatchers.IO) {
                library.localPathOf(track.id)?.let { File(it).delete() }
            }
            library.clearDownload(track.id)
            library.queueDownloads(listOf(track.id))
            ensureRunning()
        }
    }

    /** Запустить скачивание очереди, если оно ещё не идёт. */
    fun ensureRunning() {
        if (job?.isActive == true) return
        job = scope.launch {
            failed = 0
            try {
                while (true) {
                    val track = library.nextQueuedDownload() ?: break
                    val remaining = library.queuedDownloadCount()
                    _progress.value = Progress("${track.artist} — ${track.title}", 0f, remaining, failed)
                    try {
                        val file = withContext(Dispatchers.IO) { fetch(track, remaining) }
                        library.markDownloaded(track.id, file.absolutePath)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                        library.clearDownload(track.id)
                    }
                }
            } finally {
                _progress.value = null
            }
        }
    }

    private suspend fun fetch(track: Track, remaining: Int): File {
        val url = track.playbackUrl ?: throw IOException("нет звука")
        resolver.invalidate(url) // свежая ссылка, чтобы не протухла посреди скачивания
        val resolved = resolver.resolve(url)
        val (streamUrl, profile) = when (val source = resolved.source) {
            is PlaybackSource.DashManifest -> source.baseUrl to source.http
            is PlaybackSource.Progressive -> source.url to source.http
            is PlaybackSource.Hls -> throw IOException("этот трек нельзя скачать (поток HLS)")
        }
        dir.mkdirs()
        val target = File(dir, "${track.id}.audio")
        val temp = File(dir, "${track.id}.part")
        temp.delete()
        temp.outputStream().use { out ->
            var position = 0L
            var total = -1L
            var request = 0
            while (total < 0 || position < total) {
                val end = position + CHUNK_BYTES - 1
                client.newCall(buildRequest(streamUrl, profile, position, end, request++)).execute().use { response ->
                    if (response.code != 200 && response.code != 206) {
                        throw IOException("сервер ответил ${response.code}")
                    }
                    val body = response.body ?: throw IOException("пустой ответ")
                    val bytes = body.bytes()
                    out.write(bytes)
                    position += bytes.size
                    total = if (response.code == 200) {
                        position // сервер прислал файл целиком
                    } else {
                        response.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: position
                    }
                    if (bytes.isEmpty()) total = position
                }
                if (total > 0) {
                    _progress.value = Progress(
                        "${track.artist} — ${track.title}",
                        (position.toFloat() / total).coerceIn(0f, 1f),
                        remaining,
                        failed,
                    )
                }
            }
        }
        if (temp.length() == 0L) throw IOException("файл пустой")
        target.delete()
        if (!temp.renameTo(target)) throw IOException("не удалось сохранить файл")
        return target
    }

    /** Запрос куска файла с теми же заголовками, что использует плеер (см. HttpProfile). */
    private fun buildRequest(url: String, profile: HttpProfile, from: Long, to: Long, number: Int): Request {
        val httpUrl = url.toHttpUrl()
        val applies = profile.urlPathPrefix?.let { httpUrl.encodedPath.startsWith(it) } ?: true
        val numberParam = profile.requestNumberParam
        val finalUrl = if (applies && numberParam != null && httpUrl.queryParameter(numberParam) == null) {
            httpUrl.newBuilder().addQueryParameter(numberParam, number.toString()).build()
        } else {
            httpUrl
        }
        val builder = Request.Builder()
            .url(finalUrl)
            .header("Range", "bytes=$from-$to")
            .header("Accept-Encoding", "identity")
        if (applies) {
            profile.headers.forEach { (k, v) -> builder.header(k, v) }
            profile.postBody?.let { builder.post(it.toRequestBody()) }
        }
        return builder.build()
    }

    private companion object {
        /** Скачиваем кусками по 1 МБ — так YouTube не урезает скорость. */
        const val CHUNK_BYTES = 1L shl 20
    }
}
