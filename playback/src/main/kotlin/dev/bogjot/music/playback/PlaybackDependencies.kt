package dev.bogjot.music.playback

import dev.bogjot.music.sources.api.StreamResolver
import okhttp3.OkHttpClient

/**
 * То, что сервису плеера нужно от приложения. Сервис создаёт система,
 * поэтому зависимости он берёт у Application через [Provider].
 */
interface PlaybackDependencies {
    val streamResolver: StreamResolver
    val okHttpClient: OkHttpClient
    val playbackEvents: PlaybackEvents
    val offlineFiles: OfflineFiles
    val queueExtender: QueueExtender

    interface Provider {
        val playbackDependencies: PlaybackDependencies
    }
}

/** События плеера, которые нужны приложению (например, для истории прослушиваний). */
fun interface PlaybackEvents {
    /** Трек из библиотеки начал играть. */
    fun onTrackStarted(trackId: Long)
}

/** Скачанные файлы: если трек есть на телефоне, он играет без интернета. */
fun interface OfflineFiles {
    /** Файл для элемента очереди (mediaId = адрес трека) или null, если не скачан. */
    suspend fun fileFor(mediaId: String): java.io.File?
}

/** Бесконечная лента: когда очередь подходит к концу, плеер просит ещё треков. */
interface QueueExtender {
    /** Включена ли лента сейчас. */
    val isActive: Boolean

    /** Следующая порция треков (элементы уже готовы для плеера). */
    suspend fun nextBatch(current: androidx.media3.common.MediaItem?): List<androidx.media3.common.MediaItem>
}
