package dev.bogjot.music.library

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.Track
import dev.bogjot.music.sources.api.HttpProfile
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.SourceException
import dev.bogjot.music.sources.api.StreamResolver
import dev.bogjot.music.sources.newpipe.HlsDownloader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Скачивание музыки на телефон для прослушивания без интернета.
 * Очередь хранится в базе, поэтому после перезапуска приложения скачивание продолжается.
 * Треки из Spotify скачиваются после того, как для них найдена пара на YouTube.
 *
 * Скачивание «настойчивое»: если YouTube отказал, пробуем ещё раз со свежей ссылкой, потом
 * качаем другую версию той же песни. Пропал интернет — ждём его и продолжаем. Что так и не
 * скачалось, помечается с причиной и пробуется снова при следующем запуске приложения.
 */
class Downloads(
    private val context: Context,
    private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val resolver: StreamResolver,
    private val client: OkHttpClient,
    private val dir: File,
    /** Адрес другой версии той же песни (null — нет). */
    private val alternative: suspend (url: String, title: String, artist: String, durationMs: Long?) -> String?,
) {
    /** [waitingForNetwork] — скачивание на паузе, пока нет интернета. */
    data class Progress(
        val title: String,
        val fraction: Float,
        val remaining: Int,
        val failed: Int,
        val waitingForNetwork: Boolean = false,
    )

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

    /** Снова поставить в очередь всё, что не скачалось. Возвращает, сколько таких. */
    suspend fun retryFailed(): Int {
        val count = library.retryFailedDownloads()
        ensureRunning()
        return count
    }

    /** При запуске приложения: заново попробовать не скачавшееся и продолжить очередь. */
    fun resume() {
        scope.launch {
            library.retryFailedDownloads()
            ensureRunning()
        }
    }

    /** Запустить скачивание очереди, если оно ещё не идёт. */
    fun ensureRunning() {
        if (job?.isActive == true) return
        job = scope.launch {
            failed = 0
            var waiting = false
            try {
                while (true) {
                    // Spotify-треки без пары на YouTube скачать нельзя — сразу в «не скачались».
                    library.failUnmatchedDownloads(NOT_ON_YOUTUBE)
                    val track = library.nextQueuedDownload() ?: break
                    val remaining = library.queuedDownloadCount()
                    _progress.value = Progress(track.label, 0f, remaining, failed)
                    try {
                        val file = withContext(Dispatchers.IO) {
                            fetchPersistently(
                                url = track.playbackUrl,
                                title = track.title,
                                artist = track.artist,
                                durationMs = track.durationMs,
                                target = File(dir, "${track.id}.audio"),
                            ) { fraction -> _progress.value = Progress(track.label, fraction, remaining, failed) }
                        }
                        library.markDownloaded(track.id, file.absolutePath)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Offline) {
                        // Трек остаётся в очереди; продолжим, когда появится интернет.
                        _progress.value = Progress(track.label, 0f, remaining, failed, waitingForNetwork = true)
                        waiting = true
                        waitForNetwork()
                        return@launch
                    } catch (e: Exception) {
                        failed++
                        library.markDownloadFailed(track.id, reasonOf(e))
                    }
                }
            } finally {
                if (!waiting) _progress.value = null
            }
        }
    }

    /**
     * Скачать трек, не сдаваясь сразу: [ATTEMPTS] попыток со свежей ссылкой, затем
     * другая версия той же песни. Бросает [Offline], если пропал интернет.
     */
    private suspend fun fetchPersistently(
        url: String?,
        title: String,
        artist: String,
        durationMs: Long?,
        target: File,
        onFraction: (Float) -> Unit,
    ): File {
        if (url == null) throw IOException(NOT_ON_YOUTUBE)
        var lastError: Exception = IOException("не удалось скачать")

        suspend fun attempt(source: String): File? {
            repeat(ATTEMPTS) { n ->
                try {
                    return fetch(source, target, onFraction)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e.isNetworkError() && !isOnline()) throw Offline()
                    lastError = e
                    // Удалён / недоступен в регионе — повторять бесполезно.
                    if (e is SourceException.Unavailable || e is HlsOnly) return null
                    if (n < ATTEMPTS - 1) delay(RETRY_DELAY_MS * (n + 1))
                }
            }
            return null
        }

        attempt(url)?.let { return it }
        val other = runCatching { alternative(url, title, artist, durationMs) }
            .getOrElse { e ->
                if (e is CancellationException) throw e
                if (e.isNetworkError() && !isOnline()) throw Offline()
                null
            }
        if (other != null) attempt(other)?.let { return it }
        throw lastError
    }

    /**
     * Скачать звук песни в [target] с теми же повторами и запасной версией, что и очередь,
     * но не трогая библиотеку (например, для видео). Без интернета бросает IOException.
     */
    suspend fun fetchToFile(
        url: String,
        title: String,
        artist: String,
        durationMs: Long?,
        target: File,
        onFraction: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        try {
            fetchPersistently(url, title, artist, durationMs, target, onFraction)
        } catch (e: Offline) {
            throw IOException("Нет интернета", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw IOException(reasonOf(e), e)
        }
    }

    private suspend fun fetch(url: String, target: File, onFraction: (Float) -> Unit): File {
        resolver.invalidate(url) // свежая ссылка, чтобы не протухла посреди скачивания
        val resolved = resolver.resolve(url)
        val (streamUrl, profile) = when (val source = resolved.source) {
            is PlaybackSource.DashManifest -> source.baseUrl to source.http
            is PlaybackSource.Progressive -> source.url to source.http
            is PlaybackSource.Hls -> return fetchHls(source, target, onFraction)
        }
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".part")
        temp.delete()
        temp.outputStream().use { out ->
            var position = 0L
            var total = -1L
            var request = 0
            while (total < 0 || position < total) {
                val end = position + CHUNK_BYTES - 1
                client.newCall(buildRequest(streamUrl, profile, position, end, request++)).execute().use { response ->
                    if (response.code != 200 && response.code != 206) throw HttpError(response.code)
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
                if (total > 0) onFraction((position.toFloat() / total).coerceIn(0f, 1f))
            }
        }
        if (temp.length() == 0L) throw IOException("файл пустой")
        target.delete()
        if (!temp.renameTo(target)) throw IOException("не удалось сохранить файл")
        return target
    }

    /**
     * Звук кусочками (HLS, так отдаёт SoundCloud): скачать все кусочки, склеить и, если нужно,
     * перепаковать в обычный файл, чтобы работала перемотка.
     */
    private fun fetchHls(source: PlaybackSource.Hls, target: File, onFraction: (Float) -> Unit): File {
        target.parentFile?.mkdirs()
        val temp = File(target.path + ".part")
        temp.delete()
        val container = try {
            temp.outputStream().buffered().use { out ->
                HlsDownloader.download(client, source.url, source.http.headers, out, onFraction)
            }
        } catch (e: HlsDownloader.Protected) {
            temp.delete()
            throw HlsOnly()
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
        if (temp.length() == 0L) throw IOException("файл пустой")
        target.delete()
        val needsRemux = container == HlsDownloader.Container.MPEG_TS || container == HlsDownloader.Container.FMP4
        if (needsRemux) {
            val packed = File(target.path + ".m4a.part")
            if (AudioRemux.toM4a(temp, packed) && packed.renameTo(target)) {
                temp.delete()
                return target
            }
            packed.delete()
            // Не получилось перепаковать — оставляем склеенный файл: слушать можно, перемотка хуже.
        }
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

    // ---------- Сеть ----------

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    /** Есть ли подключение (Wi‑Fi или мобильный интернет). */
    private fun isOnline(): Boolean {
        val cm = connectivity ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Продолжить скачивание, как только появится интернет. */
    private fun waitForNetwork() {
        val cm = connectivity ?: return
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
                scope.launch {
                    stopWaiting()
                    ensureRunning()
                }
            }
        }
        networkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }.onFailure { networkCallback = null }
    }

    private fun stopWaiting() {
        val callback = networkCallback ?: return
        networkCallback = null
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
    }

    // ---------- Ошибки ----------

    private class Offline : IOException("нет интернета")
    private class HlsOnly : IOException("звук защищён, скачать нельзя")
    private class HttpError(val code: Int) : IOException("сервер ответил $code")

    private fun Throwable.isNetworkError(): Boolean =
        this is SourceException.Network || this is UnknownHostException ||
            this is ConnectException || this is SocketTimeoutException

    /** Понятная причина для списка «Не скачались». */
    private fun reasonOf(e: Exception): String = when (e) {
        is HttpError -> if (e.code == 403 || e.code == 410) {
            "YouTube не отдал звук (ни эту, ни другие версии)"
        } else {
            "сервер ответил ошибкой ${e.code}"
        }
        is SourceException.Unavailable -> e.message ?: "песня недоступна"
        is SourceException.RateLimited -> "YouTube временно ограничил запросы"
        is HlsOnly -> "звук защищён, скачать нельзя"
        else -> if (e.isNetworkError()) "плохая связь" else e.message ?: "не удалось скачать"
    }

    private val Track.label: String get() = "$artist — $title"

    private companion object {
        /** Скачиваем кусками по 1 МБ — так YouTube не урезает скорость. */
        const val CHUNK_BYTES = 1L shl 20

        /** Попыток на одну версию песни. */
        const val ATTEMPTS = 3
        const val RETRY_DELAY_MS = 2_000L

        const val NOT_ON_YOUTUBE = "не нашлось на YouTube"
    }
}
