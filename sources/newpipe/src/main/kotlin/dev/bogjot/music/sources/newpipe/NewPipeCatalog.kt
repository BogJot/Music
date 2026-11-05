package dev.bogjot.music.sources.newpipe

import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.LinkedTrack
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.SearchSource
import dev.bogjot.music.sources.api.ServiceId
import dev.bogjot.music.sources.api.SourceException
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.soundcloud.linkHandler.SoundcloudSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/** Поиск и чтение плейлистов через NewPipeExtractor. Вызывается из [NewPipeSource] в фоновом потоке. */
internal object NewPipeCatalog {

    /** Сколько треков плейлиста читать максимум (защита от бесконечных «миксов»). */
    private const val MAX_PLAYLIST_ITEMS = 1000

    fun search(query: String, source: SearchSource): List<RemoteTrack> {
        val (service, filter) = when (source) {
            SearchSource.YOUTUBE_MUSIC -> ServiceList.YouTube to YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
            SearchSource.YOUTUBE -> ServiceList.YouTube to YoutubeSearchQueryHandlerFactory.VIDEOS
            SearchSource.SOUNDCLOUD -> ServiceList.SoundCloud to SoundcloudSearchQueryHandlerFactory.TRACKS
            SearchSource.YOUTUBE_MUSIC_VIDEOS -> ServiceList.YouTube to YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS
        }
        val handler = service.searchQHFactory.fromQuery(query, listOf(filter), "")
        val info = SearchInfo.getInfo(service, handler)
        val isMusicSearch = source == SearchSource.YOUTUBE_MUSIC || source == SearchSource.YOUTUBE_MUSIC_VIDEOS
        return info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filter { it.isUsableTrack() }
            .map { it.toRemoteTrack(service, artistIsUploader = isMusicSearch) }
    }

    /** Исполнители в YouTube Music. */
    fun searchArtists(query: String): List<CatalogItem> =
        musicSearch(query, YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS)
            .filterIsInstance<ChannelInfoItem>()
            .mapNotNull { item ->
                val id = CHANNEL_ID.find(item.url)?.value ?: return@mapNotNull null
                CatalogItem(CatalogItem.Kind.ARTIST, id, item.name, null, item.thumbnails.maxByOrNull { it.height }?.url)
            }

    /** Альбомы и синглы в YouTube Music (открываются как плейлисты). */
    fun searchAlbums(query: String): List<CatalogItem> =
        musicSearch(query, YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS)
            .filterIsInstance<PlaylistInfoItem>()
            .mapNotNull { item ->
                val id = PLAYLIST_ID.find(item.url)?.groupValues?.get(1) ?: return@mapNotNull null
                CatalogItem(
                    CatalogItem.Kind.PLAYLIST, id, item.name, item.uploaderName,
                    item.thumbnails.maxByOrNull { it.height }?.url,
                )
            }

    /** Подсказки YouTube при наборе запроса. */
    fun suggestions(query: String): List<String> =
        if (query.isBlank()) emptyList() else ServiceList.YouTube.suggestionExtractor.suggestionList(query).take(8)

    private fun musicSearch(query: String, filter: String): List<InfoItem> {
        val service = ServiceList.YouTube
        val handler = service.searchQHFactory.fromQuery(query, listOf(filter), "")
        return SearchInfo.getInfo(service, handler).relatedItems
    }

    private val CHANNEL_ID = Regex("""UC[\w-]{22}""")
    private val PLAYLIST_ID = Regex("""[?&]list=([\w-]+)""")

    /** То, что YouTube советует после этого трека (песни от 1 до 15 минут). */
    fun related(url: String): List<RemoteTrack> {
        val service = NewPipe.getServiceByUrl(url)
        val info = StreamInfo.getInfo(service, url)
        return info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filter { it.isUsableTrack() && it.duration in 60L..900L }
            .distinctBy { it.url }
            .map { it.toRemoteTrack(service, artistIsUploader = false) }
    }

    /** Микс YouTube Music («радио») по треку: плейлист RDAMVM<id>. */
    fun radio(url: String): List<RemoteTrack> {
        val service = ServiceList.YouTube
        val id = service.streamLHFactory.getId(url)
        val mixUrl = "https://music.youtube.com/watch?v=$id&list=RDAMVM$id"
        val info = PlaylistInfo.getInfo(service, mixUrl)
        val items = info.relatedItems.toMutableList()
        var hasNext = info.hasNextPage()
        var page = info.nextPage
        var pages = 0
        while (hasNext && items.size < 60 && pages < 3) {
            val next = PlaylistInfo.getMoreItems(service, mixUrl, page)
            items += next.items
            hasNext = next.hasNextPage()
            page = next.nextPage
            pages++
        }
        return items
            .filter { it.isUsableTrack() && (it.duration <= 0 || it.duration in 60L..900L) }
            .distinctBy { it.url }
            .map { it.toRemoteTrack(service, artistIsUploader = false) }
            .map { t ->
                // Играем и запоминаем как трек YouTube Music.
                val musicUrl = "https://music.youtube.com/watch?v=${t.ref.id}"
                t.copy(ref = t.ref.copy(service = dev.bogjot.music.sources.api.ServiceId.YOUTUBE_MUSIC, url = musicUrl))
            }
    }

    suspend fun resolveLink(
        url: String,
        resolveTrack: suspend (String) -> RemoteTrack,
    ): LinkedCollection {
        if (url.contains("list=LM") || url.contains("list=LL")) {
            // Сюда попадаем, только если вход в Google не выполнен (иначе ссылку берёт YtmAccount).
            throw SourceException.Account(
                "«Понравившаяся музыка» закрыта для всех, кроме вас. " +
                    "Войдите в Google: Библиотека → «Войти через Google» — и лайки добавятся сами.",
            )
        }
        val service = NewPipe.getServiceByUrl(url)
        return when (service.getLinkTypeByUrl(url)) {
            StreamingService.LinkType.STREAM -> {
                val track = resolveTrack(url)
                LinkedCollection(
                    kind = LinkedCollection.Kind.TRACK,
                    title = null,
                    tracks = listOf(track.toLinked()),
                )
            }
            StreamingService.LinkType.PLAYLIST -> readPlaylist(service, url)
            else -> throw SourceException.Unsupported(url)
        }
    }

    private fun readPlaylist(service: StreamingService, url: String): LinkedCollection {
        val info = try {
            PlaylistInfo.getInfo(service, url)
        } catch (e: ContentNotAvailableException) {
            throw SourceException.Unavailable(
                "плейлист закрытый или удалён. Откройте его в YouTube Music → «Изменить» → доступ «По ссылке».",
                e,
            )
        }
        val items = info.relatedItems.toMutableList()
        var hasNext = info.hasNextPage()
        var page = info.nextPage
        while (hasNext && items.size < MAX_PLAYLIST_ITEMS) {
            val next = PlaylistInfo.getMoreItems(service, url, page)
            items += next.items
            hasNext = next.hasNextPage()
            page = next.nextPage
        }
        val tracks = items
            .filter { it.isUsableTrack() }
            .distinctBy { it.url }
            .take(MAX_PLAYLIST_ITEMS)
            .map { it.toRemoteTrack(service, artistIsUploader = false).toLinked() }
        return LinkedCollection(
            kind = LinkedCollection.Kind.PLAYLIST,
            title = info.name,
            tracks = tracks,
            truncated = hasNext,
        )
    }

    private fun StreamInfoItem.isUsableTrack(): Boolean =
        streamType != StreamType.LIVE_STREAM &&
            streamType != StreamType.AUDIO_LIVE_STREAM &&
            !isShortFormContent &&
            !url.isNullOrBlank()

    private fun StreamInfoItem.toRemoteTrack(service: StreamingService, artistIsUploader: Boolean): RemoteTrack {
        val uploader = uploaderName.orEmpty()
        val (artist, title) = if (artistIsUploader) {
            // В поиске YouTube Music «загрузивший» — это и есть исполнитель(и) песни.
            uploader.removeSuffix(" - Topic") to name.orEmpty()
        } else {
            TitleParser.split(name.orEmpty(), uploader)
        }
        val serviceId = when {
            service.serviceId == ServiceList.SoundCloud.serviceId -> ServiceId.SOUNDCLOUD
            url.contains("music.youtube.com") -> ServiceId.YOUTUBE_MUSIC
            else -> ServiceId.YOUTUBE
        }
        val id = runCatching { service.streamLHFactory.getId(url) }.getOrNull() ?: url
        return RemoteTrack(
            ref = ExternalRef(serviceId, id, url),
            title = title,
            artist = artist,
            durationMs = duration.takeIf { it > 0 }?.times(1000),
            artworkUrl = thumbnails.maxByOrNull { it.height }?.url,
        )
    }

    private fun RemoteTrack.toLinked() = LinkedTrack(
        origin = ref,
        title = title,
        artist = artist,
        album = null,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        playable = true,
    )
}
