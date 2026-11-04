package dev.bogjot.music.diagnostics

import dev.bogjot.music.sources.api.HttpProfile
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Проверка всей цепочки на эталонном ролике: получить ссылку через экстрактор
 * и скачать первые байты звука с теми же заголовками, что использует плеер.
 */
class Diagnostics(
    private val resolver: StreamResolver,
    private val client: OkHttpClient,
) {
    suspend fun checkYoutube(): String = withContext(Dispatchers.IO) {
        val lines = mutableListOf<String>()
        val started = System.currentTimeMillis()
        resolver.invalidate(TEST_VIDEO)
        val resolved = try {
            resolver.resolve(TEST_VIDEO)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext "✗ Не удалось получить ссылку на звук.\n${e.message}"
        }
        lines += "✓ Ссылка получена за ${System.currentTimeMillis() - started} мс"
        lines += "Трек: ${resolved.track.artist} — ${resolved.track.title}"
        lines += "Формат: ${resolved.formatDescription}"

        val url = when (val s = resolved.source) {
            is PlaybackSource.DashManifest -> s.baseUrl
            is PlaybackSource.Progressive -> s.url
            is PlaybackSource.Hls -> s.url
        }
        lines += try {
            val code = probe(url, resolved.source.http)
            if (code == 200 || code == 206) {
                "✓ Звук скачивается (ответ сервера $code)"
            } else {
                "✗ Сервер не отдаёт звук (ответ $code)"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "✗ Ошибка при скачивании звука: ${e.message ?: e.javaClass.simpleName}"
        }
        lines.joinToString("\n")
    }

    private fun probe(url: String, profile: HttpProfile): Int {
        val httpUrl = url.toHttpUrl()
        val applies = profile.urlPathPrefix?.let { httpUrl.encodedPath.startsWith(it) } ?: true
        val numberParam = profile.requestNumberParam
        val finalUrl = if (applies && numberParam != null && httpUrl.queryParameter(numberParam) == null) {
            httpUrl.newBuilder().addQueryParameter(numberParam, "0").build()
        } else {
            httpUrl
        }
        val builder = Request.Builder().url(finalUrl).header("Range", "bytes=0-4095")
        if (applies) {
            profile.headers.forEach { (k, v) -> builder.header(k, v) }
            profile.postBody?.let { builder.post(it.toRequestBody()) }
        }
        client.newCall(builder.build()).execute().use { return it.code }
    }

    companion object {
        /** «Me at the zoo» — первое видео на YouTube, никуда не денется. */
        const val TEST_VIDEO = "https://www.youtube.com/watch?v=jNQXAC9IVRw"
    }
}
