package dev.bogjot.music.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import dev.bogjot.music.sources.api.HttpProfile
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Маленький HTTP-сервер на 127.0.0.1 между ffmpeg и YouTube.
 *
 * YouTube отдаёт звук только «своим» клиентам: запросы кусками по 1 МБ, POST с особым телом,
 * номер запроса в адресе ([HttpProfile]). ffmpeg так не умеет, поэтому он читает обычный адрес
 * этого сервера (с перемоткой через Range), а сервер уже ходит на YouTube правильно.
 */
class StreamProxy(private val client: OkHttpClient) {

    private class Upstream(val url: String, val profile: HttpProfile) {
        @Volatile var length: Long = -1
        val requestNumber = AtomicInteger()
    }

    private val streams = ConcurrentHashMap<String, Upstream>()

    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-proxy").apply { isDaemon = true } }
        createContext("/s/") { exchange -> handle(exchange) }
        start()
    }

    /** Адрес, по которому ffmpeg прочитает этот поток. */
    fun register(url: String, profile: HttpProfile): String {
        val id = UUID.randomUUID().toString()
        streams[id] = Upstream(url, profile)
        // Старые потоки не нужны: держим только последние несколько.
        if (streams.size > MAX_STREAMS) streams.keys.take(streams.size - MAX_STREAMS).forEach { streams.remove(it) }
        return "http://127.0.0.1:${server.address.port}/s/$id"
    }

    private fun handle(ex: HttpExchange) {
        try {
            val upstream = streams[ex.requestURI.path.removePrefix("/s/")]
            if (upstream == null) ex.sendResponseHeaders(404, -1) else serve(ex, upstream)
        } catch (e: IOException) {
            // ffmpeg закрыл соединение (перемотка, следующая песня) — это нормально.
        } finally {
            ex.close()
        }
    }

    private fun serve(ex: HttpExchange, up: Upstream) {
        val range = ex.requestHeaders.getFirst("Range")
        val (from, toRequested) = parseRange(range)
        // Первый кусок — заодно узнаём длину файла.
        var position = from
        val first = fetch(up, position, position + CHUNK - 1)
        if (first == null) {
            ex.sendResponseHeaders(502, -1)
            return
        }
        val total = up.length
        val last = if (toRequested != null && total > 0) minOf(toRequested, total - 1) else total - 1
        ex.responseHeaders.add("Accept-Ranges", "bytes")
        ex.responseHeaders.add("Content-Type", "application/octet-stream")
        if (total <= 0) {
            // Длина неизвестна: отдаём что есть.
            ex.sendResponseHeaders(200, 0)
            ex.responseBody.write(first)
            return
        }
        if (from >= total) {
            ex.responseHeaders.add("Content-Range", "bytes */$total")
            ex.sendResponseHeaders(416, -1)
            return
        }
        val length = last - from + 1
        if (range != null) {
            ex.responseHeaders.add("Content-Range", "bytes $from-$last/$total")
            ex.sendResponseHeaders(206, if (ex.requestMethod == "HEAD") -1 else length)
        } else {
            ex.sendResponseHeaders(200, if (ex.requestMethod == "HEAD") -1 else length)
        }
        if (ex.requestMethod == "HEAD") return
        val out = ex.responseBody
        var chunk: ByteArray = first
        while (true) {
            val wanted = (last - position + 1).coerceAtMost(chunk.size.toLong()).toInt()
            out.write(chunk, 0, wanted)
            position += wanted
            if (position > last || chunk.isEmpty()) break
            chunk = fetch(up, position, minOf(position + CHUNK - 1, last)) ?: throw IOException("YouTube не ответил")
        }
        out.flush()
    }

    /** Скачать весь файл в [target] (для загрузок) с теми же правилами, что и при игре. */
    fun download(url: String, profile: HttpProfile, target: File, onFraction: (Float) -> Unit) {
        val up = Upstream(url, profile)
        target.parentFile?.mkdirs()
        target.outputStream().use { out ->
            var position = 0L
            while (true) {
                val bytes = fetch(up, position, position + CHUNK - 1) ?: throw IOException("сервер отказал в загрузке")
                out.write(bytes)
                position += bytes.size
                val total = up.length
                if (total > 0) onFraction((position.toFloat() / total).coerceIn(0f, 1f))
                if (bytes.isEmpty() || total in 1..position) break
            }
        }
        if (target.length() == 0L) throw IOException("файл пустой")
    }

    /** Кусок файла с YouTube (с повтором при обрыве) или null, если сервер отказал. */
    private fun fetch(up: Upstream, from: Long, to: Long): ByteArray? {
        var lastError: IOException? = null
        repeat(ATTEMPTS) {
            try {
                client.newCall(request(up, from, to)).execute().use { r ->
                    if (r.code != 200 && r.code != 206) return null
                    val bytes = r.body?.bytes() ?: return null
                    if (r.code == 206) {
                        r.header("Content-Range")?.substringAfter('/')?.toLongOrNull()?.let { up.length = it }
                        return bytes
                    }
                    // Сервер прислал файл целиком.
                    up.length = bytes.size.toLong()
                    val start = from.coerceAtMost(bytes.size.toLong()).toInt()
                    val end = (to + 1).coerceAtMost(bytes.size.toLong()).toInt()
                    return bytes.copyOfRange(start, end)
                }
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("YouTube не ответил")
    }

    private fun request(up: Upstream, from: Long, to: Long): Request {
        val profile = up.profile
        val httpUrl = up.url.toHttpUrl()
        val applies = profile.urlPathPrefix?.let { httpUrl.encodedPath.startsWith(it) } ?: true
        val numberParam = profile.requestNumberParam
        val finalUrl = if (applies && numberParam != null && httpUrl.queryParameter(numberParam) == null) {
            httpUrl.newBuilder().addQueryParameter(numberParam, up.requestNumber.getAndIncrement().toString()).build()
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

    companion object {
        /** Кусками по 1 МБ — так YouTube не урезает скорость. */
        private const val CHUNK = 1L shl 20
        private const val ATTEMPTS = 3
        private const val MAX_STREAMS = 8

        /** «bytes=100-» → (100, null); «bytes=100-199» → (100, 199); нет заголовка → (0, null). */
        internal fun parseRange(header: String?): Pair<Long, Long?> {
            val spec = header?.trim()?.removePrefix("bytes=")?.substringBefore(',') ?: return 0L to null
            val from = spec.substringBefore('-').trim().toLongOrNull() ?: 0L
            val to = spec.substringAfter('-', "").trim().toLongOrNull()
            return from to to
        }
    }
}
