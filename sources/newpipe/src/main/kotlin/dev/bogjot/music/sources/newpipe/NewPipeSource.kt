package dev.bogjot.music.sources.newpipe

import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.CatalogSearch
import dev.bogjot.music.sources.api.ExternalRef
import dev.bogjot.music.sources.api.HttpProfile
import dev.bogjot.music.sources.api.LinkResolver
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.MetadataProvider
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.RelatedProvider
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.ResolvedStream
import dev.bogjot.music.sources.api.SearchProvider
import dev.bogjot.music.sources.api.SearchSource
import dev.bogjot.music.sources.api.ServiceId
import dev.bogjot.music.sources.api.SourceException
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.CreationException
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * YouTube, YouTube Music и SoundCloud через NewPipeExtractor.
 * Всё, что связано с NewPipe, живёт только в этом модуле.
 */
class NewPipeSource private constructor() :
    StreamResolver, MetadataProvider, SearchProvider, LinkResolver, RelatedProvider, CatalogSearch {

    private class CacheEntry(val stream: ResolvedStream, val validUntilMs: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    override fun canResolve(input: String): Boolean {
        val url = InputParser.normalize(input) ?: return false
        return try {
            NewPipe.getServiceByUrl(url).streamLHFactory.acceptUrl(url)
        } catch (e: Exception) {
            false
        }
    }

    override fun invalidate(input: String) {
        InputParser.normalize(input)?.let { cache.remove(it) }
    }

    override suspend fun getTrack(input: String): RemoteTrack = resolve(input).track

    override suspend fun search(query: String, source: SearchSource): List<RemoteTrack> =
        withContext(Dispatchers.IO) {
            try {
                NewPipeCatalog.search(query, source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                throw mapError(e)
            }
        }

    override suspend fun searchArtists(query: String): List<CatalogItem> = io { NewPipeCatalog.searchArtists(query) }

    override suspend fun searchAlbums(query: String): List<CatalogItem> = io { NewPipeCatalog.searchAlbums(query) }

    override suspend fun suggestions(query: String): List<String> = io { NewPipeCatalog.suggestions(query) }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw mapError(e)
        }
    }

    override suspend fun related(url: String): List<RemoteTrack> = withContext(Dispatchers.IO) {
        try {
            NewPipeCatalog.related(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw mapError(e)
        }
    }

    override suspend fun radio(url: String): List<RemoteTrack> = withContext(Dispatchers.IO) {
        try {
            NewPipeCatalog.radio(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw mapError(e)
        }
    }

    override fun supportsLink(input: String): Boolean {
        val url = InputParser.normalize(input) ?: return false
        return try {
            val service = NewPipe.getServiceByUrl(url)
            service.serviceId == ServiceList.YouTube.serviceId || service.serviceId == ServiceList.SoundCloud.serviceId
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun resolveLink(input: String): LinkedCollection = withContext(Dispatchers.IO) {
        val url = InputParser.normalize(input) ?: throw SourceException.Unsupported(input)
        try {
            NewPipeCatalog.resolveLink(url) { resolve(it).track }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw mapError(e)
        }
    }

    override suspend fun resolve(input: String): ResolvedStream = withContext(Dispatchers.IO) {
        val url = InputParser.normalize(input) ?: throw SourceException.Unsupported(input)
        val now = System.currentTimeMillis()
        cache[url]?.takeIf { it.validUntilMs > now }?.let { return@withContext it.stream }

        val resolved = try {
            extract(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw mapError(e)
        }
        val validUntil = resolved.expiresAtMs?.minus(EXPIRY_SAFETY_MS) ?: (now + DEFAULT_TTL_MS)
        cache[url] = CacheEntry(resolved, validUntil)
        resolved
    }

    private fun extract(url: String): ResolvedStream {
        val info = StreamInfo.getInfo(url)
        val service = when (info.serviceId) {
            ServiceList.YouTube.serviceId ->
                if (url.contains("music.youtube.com")) ServiceId.YOUTUBE_MUSIC else ServiceId.YOUTUBE
            ServiceList.SoundCloud.serviceId -> ServiceId.SOUNDCLOUD
            else -> throw SourceException.Unsupported(url)
        }

        val (artist, title) = TitleParser.split(info.name.orEmpty(), info.uploaderName.orEmpty())
        val track = RemoteTrack(
            ref = ExternalRef(service, info.id, info.url),
            title = title,
            artist = artist,
            durationMs = info.duration.takeIf { it > 0 }?.times(1000),
            artworkUrl = info.thumbnails.maxByOrNull { it.height }?.url,
        )

        val stream = pickAudio(info.audioStreams)
            ?: throw SourceException.ExtractorBroken("не найдено ни одного аудиопотока")

        val isYoutube = info.serviceId == ServiceList.YouTube.serviceId
        val source: PlaybackSource = when (stream.deliveryMethod) {
            DeliveryMethod.PROGRESSIVE_HTTP ->
                if (isYoutube) youtubeSource(stream, info.duration) else PlaybackSource.Progressive(
                    url = stream.content,
                    mimeType = stream.format?.mimeType,
                    http = genericProfile(),
                )
            DeliveryMethod.HLS -> PlaybackSource.Hls(stream.content, genericProfile())
            else -> throw SourceException.ExtractorBroken("неподдерживаемый способ доставки ${stream.deliveryMethod}")
        }

        return ResolvedStream(
            track = track,
            source = source,
            formatDescription = describe(stream, source),
            expiresAtMs = parseExpiry(stream.content),
        )
    }

    private fun youtubeSource(stream: AudioStream, durationSeconds: Long): PlaybackSource {
        val url = stream.content
        val profile = youtubeProfile(url)
        val itag = stream.itagItem
        if (itag != null) {
            try {
                // Так же делает приложение NewPipe: для аудио YouTube строится DASH-манифест,
                // иначе перемотка и загрузка работают хуже.
                val manifest = YoutubeProgressiveDashManifestCreator
                    .fromProgressiveStreamingUrl(url, itag, durationSeconds)
                return PlaybackSource.DashManifest(manifest, url, profile)
            } catch (e: CreationException) {
                // Не получилось — играем как обычный файл.
            }
        }
        return PlaybackSource.Progressive(url, stream.format?.mimeType, profile)
    }

    private fun youtubeProfile(url: String): HttpProfile {
        val headers = buildMap {
            put(
                "User-Agent",
                if (YoutubeParsingHelper.isVisionOsStreamingUrl(url)) {
                    YoutubeParsingHelper.getVisionOsUserAgent(null)
                } else {
                    OkHttpDownloader.USER_AGENT
                },
            )
            if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
                put("Origin", YOUTUBE_BASE_URL)
                put("Referer", YOUTUBE_BASE_URL)
                put("Sec-Fetch-Dest", "empty")
                put("Sec-Fetch-Mode", "cors")
                put("Sec-Fetch-Site", "cross-site")
            }
        }
        // POST с телом {0x78, 0} и параметр rn — так запрашивают звук официальные клиенты YouTube.
        return HttpProfile(
            headers = headers,
            postBody = byteArrayOf(0x78, 0),
            requestNumberParam = "rn",
            urlPathPrefix = "/videoplayback",
        )
    }

    private fun genericProfile() = HttpProfile(headers = mapOf("User-Agent" to OkHttpDownloader.USER_AGENT))

    private fun describe(stream: AudioStream, source: PlaybackSource): String {
        val format = stream.format?.suffix ?: "?"
        val bitrate = stream.averageBitrate.takeIf { it > 0 }?.let { "${it / 1000} кбит/с" } ?: "битрейт неизвестен"
        val kind = when (source) {
            is PlaybackSource.DashManifest -> "DASH"
            is PlaybackSource.Progressive -> "файл"
            is PlaybackSource.Hls -> "HLS"
        }
        return "$format · $bitrate · $kind"
    }

    internal fun mapError(e: Throwable): SourceException = when (e) {
        is SourceException -> e
        is ReCaptchaException -> SourceException.RateLimited(e)
        is ContentNotAvailableException -> SourceException.Unavailable(e.message ?: "без объяснения", e)
        is ExtractionException -> SourceException.ExtractorBroken(e.message ?: e.javaClass.simpleName, e)
        is IOException -> SourceException.Network(e)
        else -> SourceException.ExtractorBroken(e.message ?: e.javaClass.simpleName, e)
    }

    companion object {
        private const val YOUTUBE_BASE_URL = "https://www.youtube.com"
        private const val EXPIRY_SAFETY_MS = 10 * 60 * 1000L
        private const val DEFAULT_TTL_MS = 30 * 60 * 1000L

        @Volatile
        private var instance: NewPipeSource? = null

        /** Инициализирует NewPipeExtractor (один раз на процесс) и возвращает источник. */
        fun create(client: OkHttpClient, locale: Locale = Locale.getDefault()): NewPipeSource =
            instance ?: synchronized(this) {
                instance ?: run {
                    val country = locale.country.takeIf { it.length == 2 } ?: "US"
                    NewPipe.init(
                        OkHttpDownloader(client),
                        Localization.fromLocale(locale),
                        ContentCountry(country),
                    )
                    NewPipeSource().also { instance = it }
                }
            }

        internal fun pickAudio(streams: List<AudioStream>): AudioStream? {
            val usable = streams.filter {
                it.isUrl && it.content.isNotBlank() &&
                    (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP || it.deliveryMethod == DeliveryMethod.HLS)
            }
            // Оригинальная дорожка, а не дубляж или тифлокомментарий.
            val original = usable
                .filter { it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL }
                .ifEmpty { usable }
            return original.maxWithOrNull(
                compareBy<AudioStream>(
                    { if (it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP) 1 else 0 },
                    { it.averageBitrate },
                    // При равном битрейте: AAC и MP3 надёжнее скачиваются и перематываются, чем Opus.
                    {
                        when (it.format) {
                            org.schabi.newpipe.extractor.MediaFormat.M4A -> 2
                            org.schabi.newpipe.extractor.MediaFormat.MP3 -> 1
                            else -> 0
                        }
                    },
                ),
            )
        }

        /** У ссылок googlevideo есть параметр expire=<секунды> — до этого момента ссылка рабочая. */
        internal fun parseExpiry(url: String): Long? = try {
            URI(url).rawQuery
                ?.split('&')
                ?.firstOrNull { it.startsWith("expire=") }
                ?.substringAfter('=')
                ?.toLongOrNull()
                ?.times(1000)
        } catch (e: Exception) {
            null
        }
    }
}
