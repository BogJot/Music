package dev.bogjot.music.playback

import android.net.Uri
import dev.bogjot.music.sources.api.ArtworkUrl
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * Договорённости между интерфейсом и сервисом плеера.
 *
 * В очереди хранится не ссылка на аудио (она живёт несколько часов), а «что играть»:
 * mediaId = ссылка или ID трека. Настоящий адрес звука сервис получает прямо перед
 * воспроизведением (см. [ResolvingMediaSource]).
 */
object PlaybackContract {
    /** Ключ в extras сессии: текст последней ошибки воспроизведения (или отсутствует). */
    const val EXTRA_LAST_ERROR = "dev.bogjot.music.LAST_ERROR"

    /** Ключ в extras метаданных: id трека в библиотеке (если трек оттуда). */
    const val EXTRA_TRACK_ID = "dev.bogjot.music.TRACK_ID"

    private const val SCHEME = "music"

    fun buildMediaItem(
        source: String,
        title: String?,
        artist: String?,
        artworkUrl: String?,
        durationMs: Long?,
        trackId: Long? = null,
        clipStartMs: Long? = null,
        clipEndMs: Long? = null,
    ): MediaItem = withPlaybackUri(
        MediaItem.Builder()
            .setMediaId(source)
            .setClippingConfiguration(clipping(clipStartMs, clipEndMs))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(ArtworkUrl.sized(artworkUrl, 720)?.let(Uri::parse))
                    .setDurationMs(durationMs)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(trackId?.let { Bundle().apply { putLong(EXTRA_TRACK_ID, it) } })
                    .build(),
            )
            .build(),
    )

    /** Обрезка песни при прослушивании (UNSET — без обрезки). */
    fun clipping(startMs: Long?, endMs: Long?): MediaItem.ClippingConfiguration {
        if (startMs == null && endMs == null) return MediaItem.ClippingConfiguration.UNSET
        return MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs ?: 0L)
            .setEndPositionMs(endMs ?: C.TIME_END_OF_SOURCE)
            .build()
    }

    /** id трека в библиотеке или null. */
    fun trackIdOf(item: MediaItem?): Long? =
        item?.mediaMetadata?.extras?.takeIf { it.containsKey(EXTRA_TRACK_ID) }?.getLong(EXTRA_TRACK_ID)

    /**
     * Плееру нужен хоть какой-то URI у элемента очереди. Ставим условный адрес
     * music://track?src=…, а реальный звук находит [ResolvingMediaSource] по mediaId.
     */
    internal fun withPlaybackUri(item: MediaItem): MediaItem =
        item.buildUpon()
            .setUri(
                Uri.Builder()
                    .scheme(SCHEME)
                    .authority("track")
                    .appendQueryParameter("src", item.mediaId)
                    .build(),
            )
            .build()
}
