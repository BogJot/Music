package dev.bogjot.music.sources.api

/** Внешний сервис, из которого пришёл трек. SPOTIFY — только данные о треке, звук берётся с YouTube. */
enum class ServiceId { YOUTUBE, YOUTUBE_MUSIC, SOUNDCLOUD, SPOTIFY }

/**
 * Ссылка на трек во внешнем сервисе.
 * [id] — ID в сервисе (videoId у YouTube), [url] — канонический адрес страницы трека.
 */
data class ExternalRef(val service: ServiceId, val id: String, val url: String)

/** Метаданные трека из внешнего сервиса. */
data class RemoteTrack(
    val ref: ExternalRef,
    val title: String,
    val artist: String,
    val durationMs: Long?,
    val artworkUrl: String?,
)

/**
 * Как именно скачивать аудио: заголовки и особенности запросов.
 * Нужен, потому что YouTube отдаёт звук только «своим» клиентам с правильными заголовками.
 */
class HttpProfile(
    /** Заголовки, которые добавляются к каждому запросу. */
    val headers: Map<String, String> = emptyMap(),
    /** Если не null — запрос отправляется методом POST с этим телом. */
    val postBody: ByteArray? = null,
    /** Если не null — к адресу добавляется параметр с этим именем и номером запроса (0, 1, 2…). */
    val requestNumberParam: String? = null,
    /** Профиль применяется только к адресам, путь которых начинается с этого префикса. */
    val urlPathPrefix: String? = null,
) {
    companion object {
        val DEFAULT = HttpProfile()
    }
}

/** Откуда и в каком виде плеер берёт звук. */
sealed interface PlaybackSource {
    val http: HttpProfile

    /** Обычный файл по ссылке (m4a, webm, mp3). */
    data class Progressive(
        val url: String,
        val mimeType: String?,
        override val http: HttpProfile,
    ) : PlaybackSource

    /** Готовый DASH-манифест (так NewPipe отдаёт аудио YouTube для надёжной перемотки). */
    data class DashManifest(
        val manifestXml: String,
        val baseUrl: String,
        override val http: HttpProfile,
    ) : PlaybackSource

    /** HLS-плейлист (часто у SoundCloud). */
    data class Hls(
        val url: String,
        override val http: HttpProfile,
    ) : PlaybackSource
}

/** Результат получения потока: что играть и до какого момента ссылка действительна. */
data class ResolvedStream(
    val track: RemoteTrack,
    val source: PlaybackSource,
    /** Описание выбранного формата для экрана диагностики, например «m4a · 128 кбит/с». */
    val formatDescription: String,
    /** Время (epoch ms), после которого ссылку нужно получить заново; null — неизвестно. */
    val expiresAtMs: Long?,
)
