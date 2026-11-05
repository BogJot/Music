package dev.bogjot.music.sources.ytm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Песня из списка YouTube Music. */
data class YtmSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
)

/** Одна страница списка: песни и ключ следующей страницы (null — страниц больше нет). */
data class YtmPage(val songs: List<YtmSong>, val continuation: String?, val loggedOut: Boolean)

/**
 * Разбор ответов `youtubei/v1/browse` для плейлиста (первая страница и продолжения).
 *
 * Разметка ответа у YouTube меняется, поэтому список ищется по имени контейнера в любом
 * месте ответа, а не по жёсткому пути. Блоки «Рекомендуем» сюда не попадают: берём только
 * сам список плейлиста.
 */
object LikedParser {

    /** Контейнеры со списком песен: первая страница и продолжения разных лет. */
    private val shelfKeys = listOf(
        "musicPlaylistShelfRenderer",
        "musicPlaylistShelfContinuation",
        "appendContinuationItemsAction",
        "musicShelfContinuation",
        "musicShelfRenderer",
    )

    fun parse(root: JsonElement): YtmPage {
        val loggedOut = root.path("responseContext", "mainAppWebResponseContext", "loggedOut")
            ?.let { (it as? JsonPrimitive)?.contentOrNull == "true" } ?: false
        val shelf = shelfKeys.firstNotNullOfOrNull { findFirst(root, it) }
            ?: return YtmPage(emptyList(), null, loggedOut)

        val entries = ((shelf["contents"] ?: shelf["continuationItems"]) as? JsonArray).orEmpty()
        val songs = entries.mapNotNull { (it as? JsonObject)?.get("musicResponsiveListItemRenderer") as? JsonObject }
            .mapNotNull(::parseSong)

        val continuation = entries.firstNotNullOfOrNull { entry ->
            entry.path("continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token")?.string()
        } ?: (shelf["continuations"] as? JsonArray)?.firstNotNullOfOrNull { c ->
            c.path("nextContinuationData", "continuation")?.string()
        }
        return YtmPage(songs, continuation, loggedOut)
    }

    internal fun parseSong(item: JsonObject): YtmSong? {
        val flex = (item["flexColumns"] as? JsonArray).orEmpty().map { col ->
            col.path("musicResponsiveListItemFlexColumnRenderer", "text")
        }
        val titleRuns = flex.getOrNull(0)?.runs().orEmpty()
        val videoId = item.path("playlistItemData", "videoId")?.string()
            ?: item.path(
                "overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer",
                "playNavigationEndpoint", "watchEndpoint", "videoId",
            )?.string()
            ?: titleRuns.firstNotNullOfOrNull { it.path("navigationEndpoint", "watchEndpoint", "videoId")?.string() }
            ?: return null // удалённая или недоступная песня
        val title = titleRuns.joinToString("") { it.path("text")?.string().orEmpty() }.trim()
        if (title.isEmpty()) return null

        // Вторая колонка: «Исполнитель & Соавтор» (иногда с « • альбом • 3:21» в конце).
        val artist = flex.getOrNull(1)?.runs().orEmpty()
            .joinToString("") { it.path("text")?.string().orEmpty() }
            .substringBefore(" • ")
            .trim()
        val album = flex.getOrNull(2)?.runs()?.firstOrNull()?.path("text")?.string()?.takeIf { it.isNotBlank() }

        val durationText = (item["fixedColumns"] as? JsonArray)?.firstOrNull()
            ?.let { (it as? JsonObject)?.values?.firstOrNull() }
            ?.let { r -> r.path("text")?.let { t -> t.runs()?.firstOrNull()?.path("text")?.string() ?: t.path("simpleText")?.string() } }

        val thumbnails = item.path("thumbnail", "musicThumbnailRenderer", "thumbnail", "thumbnails") as? JsonArray
        val artwork = thumbnails?.lastOrNull()?.path("url")?.string()

        return YtmSong(
            videoId = videoId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationText?.let(::parseDuration),
            artworkUrl = artwork,
        )
    }

    /** «3:21» или «1:02:03» → миллисекунды. */
    fun parseDuration(text: String): Long? {
        val parts = text.trim().split(':').map { it.toLongOrNull() ?: return null }
        if (parts.isEmpty() || parts.size > 3) return null
        return parts.fold(0L) { acc, p -> acc * 60 + p } * 1000
    }

    /** Первый объект с ключом [key] при обходе в глубину. */
    private fun findFirst(element: JsonElement, key: String): JsonObject? = when (element) {
        is JsonObject -> (element[key] as? JsonObject)
            ?: element.values.firstNotNullOfOrNull { findFirst(it, key) }
        is JsonArray -> element.firstNotNullOfOrNull { findFirst(it, key) }
        else -> null
    }

    private fun JsonElement.path(vararg keys: String): JsonElement? {
        var current: JsonElement? = this
        for (k in keys) current = (current as? JsonObject)?.get(k) ?: return null
        return current
    }

    private fun JsonElement.runs(): List<JsonElement>? = (path("runs") as? JsonArray)?.toList()

    private fun JsonElement.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList() ?: emptyList()
}
