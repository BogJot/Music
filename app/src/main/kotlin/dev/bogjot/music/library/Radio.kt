package dev.bogjot.music.library

import androidx.media3.common.MediaItem
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.Track
import dev.bogjot.music.domain.TextNormalizer
import dev.bogjot.music.playback.PlaybackContract
import dev.bogjot.music.playback.QueueExtender
import dev.bogjot.music.sources.api.RelatedProvider
import dev.bogjot.music.sources.api.RemoteTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Бесконечная лента из YouTube Music.
 *
 * Берёт «радио» YouTube Music по треку-семени, убирает то, что недавно играло, что вы
 * отметили «не нравится» и что уже было в ленте, и подкладывает новые порции, когда
 * очередь подходит к концу. Семена чередуются: последний лайк → текущий трек → ваш
 * любимый трек из библиотеки, чтобы лента не уходила далеко от вашего вкуса.
 */
class Radio(
    private val library: LibraryRepository,
    private val provider: RelatedProvider,
) : QueueExtender {

    data class State(val active: Boolean = false, val title: String = "")

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    override val isActive: Boolean get() = _state.value.active

    /** id треков (videoId), уже бывших в ленте за эту сессию. */
    private val seen = mutableSetOf<String>()

    /** Исполнители, которых вы «дизлайкнули» в этой сессии. */
    private val bannedArtists = mutableSetOf<String>()

    /** Лайкнутые в ленте треки — следующие семена. */
    private val likedSeeds = ArrayDeque<String>()

    private var batchNumber = 0

    /** Первая порция ленты. [seed] — трек, от которого начать (null — от вашего вкуса). */
    suspend fun start(seed: Track?): List<MediaItem> {
        seen.clear()
        bannedArtists.clear()
        likedSeeds.clear()
        batchNumber = 0
        val seedUrl = seed?.playbackUrl?.takeIf { it.isYoutubeMusic() } ?: pickFavoriteSeed()
            ?: throw IllegalStateException("Чтобы лента знала ваш вкус, добавьте или послушайте хотя бы одну песню с YouTube Music")
        val title = if (seed != null) "Лента: ${seed.title}" else "Моя лента"
        val batch = fetch(seedUrl)
        if (batch.isEmpty()) throw IllegalStateException("YouTube Music не вернул подборку, попробуйте ещё раз")
        _state.value = State(active = true, title = title)
        return batch
    }

    fun stop() {
        _state.value = State()
    }

    override suspend fun nextBatch(current: MediaItem?): List<MediaItem> {
        batchNumber++
        val fromCurrent = if (batchNumber % 2 == 1) current?.mediaId?.takeIf { it.isYoutubeMusic() } else null
        val seed = likedSeeds.removeFirstOrNull()
            ?: fromCurrent
            ?: pickFavoriteSeed()
            ?: return emptyList()
        return fetch(seed)
    }

    /** «Нравится»: трек станет семенем следующей порции. */
    fun like(url: String) {
        if (url.isYoutubeMusic()) likedSeeds.addFirst(url)
    }

    /** «Не нравится»: больше не предлагать этого исполнителя в этой ленте. */
    fun dislike(artist: String) {
        bannedArtists += TextNormalizer.normalize(TextNormalizer.primaryArtist(artist))
    }

    private suspend fun fetch(seedUrl: String): List<MediaItem> {
        val disliked = library.dislikedOriginIds()
        val recent = library.playedSince(System.currentTimeMillis() - RECENT_MS)
        val tracks = provider.radio(seedUrl)
            .filter { it.ref.id !in seen && it.ref.id !in disliked && it.ref.url !in recent }
            .filter { TextNormalizer.normalize(TextNormalizer.primaryArtist(it.artist)) !in bannedArtists }
            .distinctBy { TextNormalizer.matchKey(it.title, it.artist) }
            .let(::limitPerArtist)
            .take(BATCH_SIZE)
        seen += tracks.map { it.ref.id }
        return tracks.map { it.toItem() }
    }

    /** Не больше двух треков одного исполнителя в порции. */
    private fun limitPerArtist(tracks: List<RemoteTrack>): List<RemoteTrack> {
        val counts = mutableMapOf<String, Int>()
        return tracks.filter { t ->
            val key = TextNormalizer.normalize(TextNormalizer.primaryArtist(t.artist))
            val n = counts.getOrDefault(key, 0)
            counts[key] = n + 1
            n < 2
        }
    }

    /** Случайный трек из «часто слушаю» или из библиотеки. */
    private suspend fun pickFavoriteSeed(): String? {
        val frequent = library.observeFrequent(30).first().mapNotNull { it.playbackUrl }.filter { it.isYoutubeMusic() }
        val all = library.observeLibrary("").first().mapNotNull { it.playbackUrl }.filter { it.isYoutubeMusic() }
        return (frequent.takeIf { it.isNotEmpty() } ?: all).randomOrNull()
    }

    private fun RemoteTrack.toItem() = PlaybackContract.buildMediaItem(
        source = ref.url,
        title = title,
        artist = artist,
        artworkUrl = artworkUrl,
        durationMs = durationMs,
    )

    private fun String.isYoutubeMusic() = contains("youtube.com/watch") || contains("youtu.be/")

    private companion object {
        const val BATCH_SIZE = 15
        const val RECENT_MS = 3L * 60 * 60 * 1000
    }
}
