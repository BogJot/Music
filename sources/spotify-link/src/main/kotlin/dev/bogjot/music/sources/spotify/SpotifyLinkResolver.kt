package dev.bogjot.music.sources.spotify

import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.LinkResolver
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.LinkedTrack
import dev.bogjot.music.sources.api.ServiceId
import dev.bogjot.music.sources.api.SourceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Открывает ссылки Spotify на трек, альбом или плейлист и возвращает список песен
 * (название, исполнитель, длительность). Звука здесь нет — его найдёт сопоставление с YouTube.
 *
 * Ограничение Spotify: без входа в аккаунт страница плейлиста отдаёт только первые 100 треков.
 */
class SpotifyLinkResolver(private val client: OkHttpClient) : LinkResolver {

    override fun supportsLink(input: String): Boolean =
        SpotifyUrl.parse(input) != null || SpotifyUrl.isShortLink(input)

    override suspend fun resolveLink(input: String): LinkedCollection = withContext(Dispatchers.IO) {
        try {
            val target = SpotifyUrl.parse(input)
                ?: SpotifyUrl.findShortLink(input)?.let { expandShortLink(it) }
                ?: throw SourceException.Unsupported(input)
            val html = fetch(target.embedUrl)
            val entity = EmbedParser.findEntity(html)
                ?: throw SourceException.ExtractorBroken("Spotify изменил страницу — не нашёл список треков")
            val collection = EmbedParser.toCollection(entity, target)
            if (collection.tracks.isEmpty()) {
                throw SourceException.Unavailable("по ссылке Spotify не нашлось ни одного трека")
            }
            collection
        } catch (e: CancellationException) {
            throw e
        } catch (e: SourceException) {
            throw e
        } catch (e: IOException) {
            throw SourceException.Network(e)
        } catch (e: Exception) {
            throw SourceException.ExtractorBroken(e.message ?: e.javaClass.simpleName, e)
        }
    }

    /** Короткие ссылки spotify.link ведут на страницу, где есть обычная ссылка open.spotify.com. */
    private fun expandShortLink(url: String): SpotifyUrl.Target? {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            SpotifyUrl.parse(response.request.url.toString())?.let { return it }
            return SpotifyUrl.parse(response.body?.string().orEmpty())
        }
    }

    private fun fetch(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "ru,en;q=0.8")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 404) throw SourceException.Unavailable("Spotify не нашёл этот трек или плейлист")
                throw IOException("Spotify ответил ошибкой ${response.code}")
            }
            return response.body?.string().orEmpty()
        }
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"
    }
}

/** Разбор ссылок вида open.spotify.com/track/ID, spotify:album:ID и коротких spotify.link/... */
internal object SpotifyUrl {
    data class Target(val type: String, val id: String) {
        val embedUrl get() = "https://open.spotify.com/embed/$type/$id"
    }

    private val webUrl = Regex(
        """open\.spotify\.com/(?:intl-[a-zA-Z-]+/)?(?:embed/)?(track|album|playlist)/([A-Za-z0-9]{22})""",
    )
    private val uri = Regex("""spotify:(track|album|playlist):([A-Za-z0-9]{22})""")
    private val shortLink = Regex("""https?://(?:spotify\.link|spoti\.fi)/[A-Za-z0-9]+""")

    fun parse(text: String): Target? {
        val match = webUrl.find(text) ?: uri.find(text) ?: return null
        return Target(match.groupValues[1], match.groupValues[2])
    }

    fun isShortLink(text: String) = shortLink.containsMatchIn(text)

    fun findShortLink(text: String): String? = shortLink.find(text)?.value
}

internal fun linkedSpotifyTrack(
    id: String,
    title: String,
    artist: String,
    album: String?,
    durationMs: Long?,
    artworkUrl: String?,
) = LinkedTrack(
    origin = ExternalRef(ServiceId.SPOTIFY, id, "https://open.spotify.com/track/$id"),
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs,
    artworkUrl = artworkUrl,
    playable = false,
)
