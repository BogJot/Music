package dev.bogjot.music.playback

import android.net.Uri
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

    private const val SCHEME = "music"

    fun buildMediaItem(
        source: String,
        title: String?,
        artist: String?,
        artworkUrl: String?,
        durationMs: Long?,
    ): MediaItem = withPlaybackUri(
        MediaItem.Builder()
            .setMediaId(source)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artworkUrl?.let(Uri::parse))
                    .setDurationMs(durationMs)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build(),
    )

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
