package dev.bogjot.music.sources.ytm

import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.LinkResolver
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.LinkedTrack
import dev.bogjot.music.sources.api.ServiceId
import dev.bogjot.music.sources.api.SourceException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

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
 * Пока вход не выполнен, ссылки на «Понравившиеся» не берёт.
 */
class YtmAccount(private val api: InnerTube) : LinkResolver {

    val isSignedIn: Boolean get() = api.signedInSession() != null

    override fun supportsLink(input: String): Boolean = isSignedIn && isLikedLink(input)

    override suspend fun resolveLink(input: String): LinkedCollection = likedSongs()

    /** Все песни из «Понравившейся музыки» (новые сверху). */
    suspend fun likedSongs(): LinkedCollection = withContext(Dispatchers.IO) {
        if (!isSignedIn) throw SourceException.Account(NOT_SIGNED_IN)

        val songs = LinkedHashMap<String, YtmSong>()
        var page = LikedParser.parse(browse(browseId = "VL$LIKED_ID"))
        if (page.loggedOut) throw SourceException.Account(SESSION_EXPIRED)
        var pages = 1
        while (true) {
            page.songs.forEach { songs.putIfAbsent(it.videoId, it) }
            val next = page.continuation ?: break
            if (pages >= MAX_PAGES) break
            page = LikedParser.parse(browse(continuation = next))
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
     * Оценка песни в YouTube Music, как кнопки 👍/👎 на сайте: 1 — нравится, -1 — не нравится,
     * null — снять оценку. Бросает [SourceException], если вход не выполнен или YouTube отказал.
     */
    suspend fun setRating(videoId: String, rating: Int?) {
        withContext(Dispatchers.IO) {
            if (!isSignedIn) throw SourceException.Account(NOT_SIGNED_IN_LIKE)
            val endpoint = when (rating) {
                1 -> "like/like"
                -1 -> "like/dislike"
                else -> "like/removelike"
            }
            api.post(endpoint, auth = true) {
                putJsonObject("target") { put("videoId", videoId) }
            }
        }
    }

    suspend fun setLike(videoId: String, liked: Boolean) = setRating(videoId, if (liked) 1 else null)

    private fun browse(browseId: String? = null, continuation: String? = null): JsonElement =
        api.post("browse", auth = true) {
            browseId?.let { put("browseId", it) }
            continuation?.let { put("continuation", it) }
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

        private const val ORIGIN = InnerTube.ORIGIN

        /** По ~100 песен на страницу: хватит на 10 000 лайков. */
        private const val MAX_PAGES = 100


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

        fun sapisidHash(sapisid: String, nowSeconds: Long = System.currentTimeMillis() / 1000): String =
            InnerTube.sapisidHash(sapisid, nowSeconds)
    }
}
