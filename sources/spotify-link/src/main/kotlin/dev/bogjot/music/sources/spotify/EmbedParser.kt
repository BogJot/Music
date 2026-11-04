package dev.bogjot.music.sources.spotify

import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.LinkedTrack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/**
 * Достаёт данные из страницы open.spotify.com/embed/...
 * Spotify кладёт их в JSON внутри тега <script>. Разные версии страницы хранили его по-разному,
 * поэтому проверяем все известные варианты (так же делает библиотека spotify-url-info).
 */
internal object EmbedParser {

    private const val MAX_PLAYLIST_TRACKS = 100

    private val scriptTag = Regex("""<script([^>]*)>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun findEntity(html: String): JsonObject? {
        for (match in scriptTag.findAll(html)) {
            val attributes = match.groupValues[1]
            val body = match.groupValues[2].trim()
            if (body.isEmpty()) continue
            val entity = when {
                attributes.contains("\"__NEXT_DATA__\"") ->
                    parse(body)?.path("props", "pageProps", "state", "data", "entity")
                attributes.contains("\"initial-state\"") ->
                    parse(decodeBase64(body))?.path("data", "entity")
                attributes.contains("\"resource\"") ->
                    parse(decodeBase64(body))
                else -> null
            }
            if (entity is JsonObject) return entity
        }
        return null
    }

    fun toCollection(entity: JsonObject, target: SpotifyUrl.Target): LinkedCollection {
        val name = entity.string("name") ?: entity.string("title")
        val cover = artwork(entity)
        val trackList = entity["trackList"] as? JsonArray

        if (trackList == null) {
            // Одиночный трек.
            val title = entity.string("title") ?: name ?: ""
            val artist = artists(entity) ?: entity.string("subtitle").orEmpty()
            return LinkedCollection(
                kind = LinkedCollection.Kind.TRACK,
                title = null,
                tracks = listOf(
                    linkedSpotifyTrack(
                        id = target.id,
                        title = title,
                        artist = cleanArtist(artist),
                        album = null,
                        durationMs = entity.long("duration"),
                        artworkUrl = cover,
                    ),
                ),
            )
        }

        val isAlbum = target.type == "album"
        val tracks = trackList.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val uri = item.string("uri") ?: return@mapNotNull null
            if (!uri.startsWith("spotify:track:")) return@mapNotNull null // подкасты и т.п.
            val title = item.string("title") ?: return@mapNotNull null
            linkedSpotifyTrack(
                id = uri.substringAfterLast(':'),
                title = title,
                artist = cleanArtist(artists(item) ?: item.string("subtitle").orEmpty()),
                album = if (isAlbum) name else null,
                durationMs = item.long("duration"),
                // У альбома у всех треков одна обложка; у плейлиста обложку возьмём с YouTube.
                artworkUrl = if (isAlbum) cover else null,
            )
        }
        return LinkedCollection(
            kind = if (isAlbum) LinkedCollection.Kind.ALBUM else LinkedCollection.Kind.PLAYLIST,
            title = name,
            tracks = tracks,
            truncated = !isAlbum && tracks.size >= MAX_PLAYLIST_TRACKS,
        )
    }

    private fun artists(obj: JsonObject): String? {
        val list = obj["artists"] as? JsonArray ?: return null
        val names = list.mapNotNull { (it as? JsonObject)?.string("name") }
        return names.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun artwork(entity: JsonObject): String? {
        val sources = (entity.path("coverArt", "sources") as? JsonArray)
            ?: (entity.path("visualIdentity", "image") as? JsonArray)
            ?: (entity["images"] as? JsonArray)
            ?: return null
        return sources
            .mapNotNull { it as? JsonObject }
            .maxByOrNull { it.long("width") ?: it.long("maxWidth") ?: 0L }
            ?.string("url")
    }

    private fun cleanArtist(artist: String) = artist.replace(' ', ' ').trim()

    private fun parse(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun decodeBase64(text: String): String =
        runCatching { String(Base64.getDecoder().decode(text.trim()), Charsets.UTF_8) }.getOrDefault("")

    private fun JsonElement.path(vararg keys: String): JsonElement? {
        var current: JsonElement? = this
        for (key in keys) current = (current as? JsonObject)?.get(key) ?: return null
        return current
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
}

/** Для тестов: тот же разбор, но без сети. */
internal fun parseEmbedHtml(html: String, target: SpotifyUrl.Target): List<LinkedTrack>? =
    EmbedParser.findEntity(html)?.let { EmbedParser.toCollection(it, target).tracks }
