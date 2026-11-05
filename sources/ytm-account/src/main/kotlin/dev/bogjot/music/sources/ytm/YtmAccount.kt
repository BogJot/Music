package dev.bogjot.music.sources.ytm

import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.LinkResolver
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.LinkedTrack
import dev.bogjot.music.sources.api.ServiceId
import dev.bogjot.music.sources.api.SourceException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest

/**
 * Данные входа, снятые со страницы music.youtube.com после входа через Google.
 * [cookie] — все cookie сайта (главное в них — SAPISID).
 */
data class YtmSession(
    val cookie: String,
    val visitorData: String?,
    val dataSyncId: String?,
    val authUser: String = "0",
    val clientVersion: String? = null,
) {
    val sapisid: String? get() = cookieValue("SAPISID") ?: cookieValue("__Secure-3PAPISID")

    private fun cookieValue(name: String): String? = cookie.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')
        ?.takeIf { it.isNotBlank() }
}

/**
 * Чтение «Понравившейся музыки» из аккаунта YouTube Music.
 *
 * Запросы такие же, как у сайта music.youtube.com (клиент WEB_REMIX, заголовок
 * `Authorization: SAPISIDHASH …`) — так же работают открытые приложения вроде Metrolist.
 * Пока вход не выполнен ([session] возвращает null), ссылки на «Понравившиеся» не берёт.
 */
class YtmAccount(
    private val client: OkHttpClient,
    private val session: () -> YtmSession?,
    private val hl: String = "ru",
    private val gl: String = "RU",
) : LinkResolver {

    val isSignedIn: Boolean get() = session()?.sapisid != null

    override fun supportsLink(input: String): Boolean = isSignedIn && isLikedLink(input)

    override suspend fun resolveLink(input: String): LinkedCollection = likedSongs()

    /** Все песни из «Понравившейся музыки» (новые сверху). */
    suspend fun likedSongs(): LinkedCollection = withContext(Dispatchers.IO) {
        val s = session()?.takeIf { it.sapisid != null }
            ?: throw SourceException.Account(NOT_SIGNED_IN)

        val songs = LinkedHashMap<String, YtmSong>()
        var page = LikedParser.parse(browse(s, browseId = "VL$LIKED_ID"))
        if (page.loggedOut) throw SourceException.Account(SESSION_EXPIRED)
        var pages = 1
        while (true) {
            page.songs.forEach { songs.putIfAbsent(it.videoId, it) }
            val next = page.continuation ?: break
            if (pages >= MAX_PAGES) break
            page = LikedParser.parse(browse(s, continuation = next))
            pages++
        }

        LinkedCollection(
            kind = LinkedCollection.Kind.PLAYLIST,
            title = LIKED_TITLE,
            tracks = songs.values.map { it.toLinked() },
            truncated = page.continuation != null,
            canonicalUrl = LIKED_URL,
        )
    }

    /**
     * Поставить или снять лайк песне в YouTube Music (как кнопка 👍 на сайте).
     * Бросает [SourceException], если вход не выполнен или YouTube отказал.
     */
    suspend fun setLike(videoId: String, liked: Boolean) {
        withContext(Dispatchers.IO) {
            val s = session()?.takeIf { it.sapisid != null }
                ?: throw SourceException.Account(NOT_SIGNED_IN_LIKE)
            post(s, if (liked) "like/like" else "like/removelike") {
                putJsonObject("target") { put("videoId", videoId) }
            }
        }
    }

    private fun browse(s: YtmSession, browseId: String? = null, continuation: String? = null): JsonElement =
        post(s, "browse") {
            browseId?.let { put("browseId", it) }
            continuation?.let { put("continuation", it) }
        }

    private fun post(s: YtmSession, endpoint: String, fill: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonElement {
        val version = s.clientVersion?.takeIf { it.isNotBlank() } ?: DEFAULT_CLIENT_VERSION
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", version)
                    put("hl", hl)
                    put("gl", gl)
                    s.visitorData?.let { put("visitorData", it) }
                }
                putJsonObject("user") {
                    s.dataSyncId?.takeIf { it.isNotBlank() }?.let { put("onBehalfOfUser", it) }
                }
            }
            fill()
        }
        val request = Request.Builder()
            .url("$ORIGIN/youtubei/v1/$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "$hl-$gl,$hl;q=0.9")
            .header("Origin", ORIGIN)
            .header("X-Origin", ORIGIN)
            .header("Referer", "$ORIGIN/")
            .header("X-Goog-Api-Format-Version", "1")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", version)
            .header("X-Goog-AuthUser", s.authUser)
            .header("Cookie", s.cookie)
            .header("Authorization", sapisidHash(s.sapisid!!))
            .apply { s.visitorData?.let { header("X-Goog-Visitor-Id", it) } }
            .build()

        val text = try {
            client.newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) throw SourceException.Account(SESSION_EXPIRED)
                if (!response.isSuccessful) throw IOException("YouTube Music ответил ${response.code}")
                response.body?.string().orEmpty()
            }
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException.Network(e)
        }
        return runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw SourceException.ExtractorBroken("непонятный ответ YouTube Music", it) }
    }

    private fun YtmSong.toLinked(): LinkedTrack {
        val url = "$ORIGIN/watch?v=$videoId"
        return LinkedTrack(
            origin = ExternalRef(ServiceId.YOUTUBE_MUSIC, videoId, url),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = artworkUrl,
            playable = true,
        )
    }

    companion object {
        const val LIKED_ID = "LM"
        const val LIKED_URL = "https://music.youtube.com/playlist?list=LM"
        const val LIKED_TITLE = "Понравившаяся музыка"

        const val NOT_SIGNED_IN =
            "Чтобы добавить «Понравившуюся музыку», войдите в Google: Библиотека → «Войти через Google»."
        const val NOT_SIGNED_IN_LIKE =
            "Лайк сохранён только в приложении. Чтобы он ставился и в YouTube Music, войдите в Google (Библиотека)."
        const val SESSION_EXPIRED =
            "Вход в Google устарел. Библиотека → «⋮» → «Выйти из Google», затем войдите снова."

        private const val ORIGIN = "https://music.youtube.com"

        /** Как у сайта; при входе берётся точная версия со страницы, это — запасная. */
        const val DEFAULT_CLIENT_VERSION = "1.20260707.12.00"
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

        /** По ~100 песен на страницу: хватит на 10 000 лайков. */
        private const val MAX_PAGES = 100

        private val json = Json { ignoreUnknownKeys = true }

        /** Ссылка на «Понравившуюся музыку» (LM) или «Понравившиеся видео» (LL). */
        fun isLikedLink(input: String): Boolean {
            val text = input.trim()
            if (!text.contains("youtube.com") && !text.contains("youtu.be")) return false
            return Regex("""[?&]list=(LM|LL)(&|#|$)""").containsMatchIn(text)
        }

        /** ID песни YouTube из адреса (watch?v=…, youtu.be/…); null — это не YouTube. */
        fun videoIdOf(url: String): String? {
            if (!url.contains("youtube.com") && !url.contains("youtu.be")) return null
            return Regex("""(?:[?&]v=|youtu\.be/)([\w-]{11})""").find(url)?.groupValues?.get(1)
        }

        /** Заголовок авторизации, как его считает сайт: SHA-1 от «время SAPISID origin». */
        fun sapisidHash(sapisid: String, nowSeconds: Long = System.currentTimeMillis() / 1000): String {
            val digest = MessageDigest.getInstance("SHA-1").digest("$nowSeconds $sapisid $ORIGIN".toByteArray())
            return "SAPISIDHASH ${nowSeconds}_" + digest.joinToString("") { "%02x".format(it) }
        }
    }
}
