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
    val alternativeSources: AlternativeSources

    interface Provider {
        val playbackDependencies: PlaybackDependencies
    }
}

/** События плеера, которые нужны приложению (например, для истории прослушиваний). */
fun interface PlaybackEvents {
    /**
     * Трек начал играть. [trackId] — id в библиотеке, если он есть; иначе приложение
     * само запомнит трек по [item] (для истории и статистики).
     */
    fun onTrackStarted(trackId: Long?, item: androidx.media3.common.MediaItem)

    /** Трек сменился или плеер закрылся: сколько он реально звучал (по часам, без пауз). */
    fun onTrackListened(trackId: Long?, item: androidx.media3.common.MediaItem, listenedMs: Long) {}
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

/**
 * Запасная версия песни: если YouTube упорно не отдаёт звук (ошибка 403), плеер просит
 * другой ролик с той же песней (клип, другая загрузка) вместо того, чтобы пропускать её.
 */
fun interface AlternativeSources {
    /** Адрес другой версии или null, если подходящей нет. */
    suspend fun alternativeFor(url: String, title: String, artist: String, durationMs: Long?): String?
}
