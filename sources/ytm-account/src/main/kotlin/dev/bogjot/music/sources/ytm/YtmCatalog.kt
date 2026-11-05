package dev.bogjot.music.sources.ytm

import dev.bogjot.music.sources.api.CatalogItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Ряд на странице: «Альбомы», «Синглы», «Похожие исполнители», плейлисты настроения… */
data class CatalogSection(val title: String, val items: List<CatalogItem>)

/** Страница исполнителя в YouTube Music. */
data class ArtistPage(
    val name: String,
    val artworkUrl: String?,
    /** Популярные песни (обычно 5). */
    val songs: List<YtmSong>,
    /** Плейлист «Все песни исполнителя», если YouTube его дал. */
    val allSongsPlaylistId: String?,
    val sections: List<CatalogSection>,
)

/** Кнопка настроения или жанра («Для тренировки», «Рок»…). */
data class Mood(val title: String, val color: Long?, val browseId: String, val params: String?)

data class MoodGroup(val title: String, val moods: List<Mood>)

/** Каталог YouTube Music без входа: исполнители, настроения и жанры, тексты песен. */
class YtmCatalog(private val api: InnerTube) {

    suspend fun artist(channelId: String): ArtistPage = withContext(Dispatchers.IO) {
        CatalogParser.artist(browse(channelId, null))
    }

    suspend fun moods(): List<MoodGroup> = withContext(Dispatchers.IO) {
        CatalogParser.moods(browse("FEmusic_moods_and_genres", null))
    }

    /** Плейлисты выбранного настроения или жанра. */
    suspend fun moodPlaylists(mood: Mood): List<CatalogSection> = withContext(Dispatchers.IO) {
        CatalogParser.sections(browse(mood.browseId, mood.params))
    }

    /** Текст песни из YouTube Music (без привязки ко времени) или null. */
    suspend fun lyrics(videoId: String): String? = withContext(Dispatchers.IO) {
        val next = api.post("next", auth = false) {
            put("videoId", videoId)
            put("isAudioOnly", true)
        }
        val browseId = CatalogParser.lyricsBrowseId(next) ?: return@withContext null
        CatalogParser.lyricsText(browse(browseId, null))
    }

    private fun browse(browseId: String, params: String?): JsonElement =
        api.post("browse", auth = false) {
            put("browseId", browseId)
            params?.let { put("params", it) }
        }
}

/** Разбор ответов каталога. Ищем блоки по именам, а не по жёстким путям: разметка у YouTube плавает. */
object CatalogParser {

    fun artist(root: JsonElement): ArtistPage {
        val header = listOf("musicImmersiveHeaderRenderer", "musicVisualHeaderRenderer", "musicHeaderRenderer")
            .firstNotNullOfOrNull { findFirst(root, it) }
        val name = header?.obj("title").text().orEmpty()
        val artwork = header?.obj("thumbnail", "musicThumbnailRenderer", "thumbnail").bestThumbnail()
            ?: header?.obj("foregroundThumbnail", "musicThumbnailRenderer", "thumbnail").bestThumbnail()

        val shelf = findFirst(root, "musicShelfRenderer")
        val songs = shelf?.arr("contents").orEmpty()
            .mapNotNull { it.obj("musicResponsiveListItemRenderer") }
            .mapNotNull(LikedParser::parseSong)
        val allSongs = shelf?.arr("title", "runs")?.firstOrNull()
            ?.str("navigationEndpoint", "browseEndpoint", "browseId")
            ?.takeIf { it.startsWith("VL") }
            ?.removePrefix("VL")

        return ArtistPage(name, artwork, songs, allSongs, sections(root))
    }

    /** Все ряды карточек: карусели и сетки. */
    fun sections(root: JsonElement): List<CatalogSection> {
        val carousels = findAll(root, "musicCarouselShelfRenderer").map { shelf ->
            CatalogSection(
                title = shelf.obj("header", "musicCarouselShelfBasicHeaderRenderer", "title").text().orEmpty(),
                items = shelf.arr("contents").mapNotNull { it.obj("musicTwoRowItemRenderer")?.let(::twoRowItem) },
            )
        }
        val grids = findAll(root, "gridRenderer").map { grid ->
            CatalogSection(
                title = grid.obj("header", "gridHeaderRenderer", "title").text().orEmpty(),
                items = grid.arr("items").mapNotNull { it.obj("musicTwoRowItemRenderer")?.let(::twoRowItem) },
            )
        }
        return (carousels + grids).filter { it.items.isNotEmpty() }
    }

    fun moods(root: JsonElement): List<MoodGroup> = findAll(root, "gridRenderer").mapNotNull { grid ->
        val moods = grid.arr("items").mapNotNull { item ->
            val button = item.obj("musicNavigationButtonRenderer") ?: return@mapNotNull null
            val title = button.obj("buttonText").text() ?: return@mapNotNull null
            val browseId = button.str("clickCommand", "browseEndpoint", "browseId") ?: return@mapNotNull null
            Mood(
                title = title,
                color = (button.path("solid", "leftStripeColor") as? JsonPrimitive)?.longOrNull,
                browseId = browseId,
                params = button.str("clickCommand", "browseEndpoint", "params"),
            )
        }
        val title = grid.obj("header", "gridHeaderRenderer", "title").text().orEmpty()
        if (moods.isEmpty()) null else MoodGroup(title, moods)
    }

    /** Карточка (альбом, плейлист, исполнитель, клип) → [CatalogItem]. */
    fun twoRowItem(r: JsonObject): CatalogItem? {
        val title = r.obj("title").text()?.takeIf { it.isNotBlank() } ?: return null
        val subtitle = r.obj("subtitle").text()
        val art = r.obj("thumbnailRenderer", "musicThumbnailRenderer", "thumbnail").bestThumbnail()
        val nav = r.obj("navigationEndpoint")
        nav?.str("watchEndpoint", "videoId")?.let {
            return CatalogItem(CatalogItem.Kind.SONG, it, title, subtitle, art)
        }
        val browseId = nav?.str("browseEndpoint", "browseId")
        val pageType = nav?.str(
            "browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType",
        )
        val play = r.obj("thumbnailOverlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint")
        val playlistId = play?.str("watchPlaylistEndpoint", "playlistId") ?: play?.str("watchEndpoint", "playlistId")
        return when {
            browseId != null && (browseId.startsWith("UC") || pageType == "MUSIC_PAGE_TYPE_ARTIST" || pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL") ->
                CatalogItem(CatalogItem.Kind.ARTIST, browseId, title, subtitle, art)
            browseId != null && browseId.startsWith("VL") ->
                CatalogItem(CatalogItem.Kind.PLAYLIST, browseId.removePrefix("VL"), title, subtitle, art)
            playlistId != null -> CatalogItem(CatalogItem.Kind.PLAYLIST, playlistId, title, subtitle, art)
            else -> null
        }
    }

    fun lyricsBrowseId(root: JsonElement): String? =
        findAll(root, "browseEndpoint").firstNotNullOfOrNull { e ->
            e.str("browseId")?.takeIf { it.startsWith("MPLYt") }
        }

    fun lyricsText(root: JsonElement): String? =
        findFirst(root, "musicDescriptionShelfRenderer")?.obj("description").text()?.takeIf { it.isNotBlank() }
}
