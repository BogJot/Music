package dev.bogjot.music.library

import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.data.MatchStatus
import dev.bogjot.music.data.NewTrack
import dev.bogjot.music.data.Track
import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.sources.api.LinkResolver
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.LinkedTrack
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.SourceException
import dev.bogjot.music.sources.ytm.YtmAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Добавление музыки по ссылкам (YouTube, YouTube Music, SoundCloud, Spotify) и поиск
 * пар на YouTube для Spotify-треков. Поиск пар идёт в фоне и продолжается после перезапуска.
 */
class ImportManager(
    private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val resolvers: List<LinkResolver>,
    private val matcher: TrackMatcher,
    private val onMatched: () -> Unit = {},
) {
    data class Progress(val total: Int, val done: Int, val notFound: Int)

    sealed interface Result {
        data class TrackAdded(val trackId: Long, val title: String, val artist: String, val playable: Boolean) : Result
        data class PlaylistImported(
            val playlistId: Long,
            val name: String,
            val count: Int,
            val truncated: Boolean,
            val needsMatching: Boolean,
            /** true — плейлист уже был, в него добавлены только новые треки ([added] штук). */
            val updated: Boolean = false,
            val added: Int = count,
        ) : Result
    }

    private val _progress = MutableStateFlow<Progress?>(null)

    /** Ход фонового поиска пар на YouTube (null — ничего не ищем). */
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val parallelSearches = Semaphore(3)
    private var matchJob: Job? = null
    private var rerunRequested = false

    fun supports(input: String): Boolean = resolvers.any { it.supportsLink(input) }

    /** Открыть ссылку и сохранить трек или плейлист в библиотеку. Бросает [SourceException]. */
    suspend fun import(input: String): Result {
        val resolver = resolvers.firstOrNull { it.supportsLink(input) }
            ?: throw SourceException.Unsupported(input)
        val collection = resolver.resolveLink(input)

        if (collection.kind == LinkedCollection.Kind.TRACK) {
            val linked = collection.tracks.first()
            val id = library.saveTrack(linked.toNewTrack())
            var playable = linked.playable
            if (!playable) {
                // Одиночный трек из Spotify ищем сразу, чтобы его можно было тут же послушать.
                playable = matchTrack(id, linked.title, linked.artist, linked.durationMs)
            }
            return Result.TrackAdded(id, linked.title, linked.artist, playable)
        }

        val name = collection.title?.takeIf { it.isNotBlank() } ?: "Плейлист"
        val sourceUrl = collection.canonicalUrl ?: input.trim()
        val existing = collection.canonicalUrl?.let { library.findPlaylistBySource(it) }
        val playlistId = existing ?: library.createPlaylist(name, sourceUrl = sourceUrl)
        val before = if (existing != null) library.playlistTrackIds(existing) else emptySet()
        val ids = collection.tracks.map { library.saveTrack(it.toNewTrack()) }
        val fresh = ids.distinct().filter { it !in before }
        // В уже существующий плейлист новое добавляем сверху: так лайки идут от новых к старым.
        if (existing != null) library.addToPlaylistStart(playlistId, fresh) else library.addToPlaylist(playlistId, fresh)
        // Лайки из YouTube Music сразу отмечаем 👍 и в приложении.
        if (collection.canonicalUrl == YtmAccount.LIKED_URL) library.markLiked(ids)
        val needsMatching = collection.tracks.any { !it.playable }
        if (needsMatching) ensureMatching()
        return Result.PlaylistImported(
            playlistId = playlistId,
            name = name,
            count = ids.size,
            truncated = collection.truncated,
            needsMatching = needsMatching,
            updated = existing != null,
            added = fresh.size,
        )
    }

    /**
     * Сохранить трек из результатов поиска. [addToLibrary] = false — только запомнить
     * (для истории прослушиваний), но не показывать в «Моих треках».
     */
    suspend fun saveRemote(track: RemoteTrack, addToLibrary: Boolean = true): Long = library.saveTrack(
        NewTrack(
            title = track.title,
            artist = track.artist,
            album = null,
            durationMs = track.durationMs,
            artworkUrl = track.artworkUrl,
            originService = track.ref.service,
            originId = track.ref.id,
            playbackUrl = track.ref.url,
            matchStatus = MatchStatus.ORIGIN,
        ),
        addToLibrary = addToLibrary,
    )

    /** Запустить фоновый поиск пар для всех треков со статусом «ищем». */
    fun ensureMatching() {
        rerunRequested = true
        if (matchJob?.isActive == true) return
        matchJob = scope.launch {
            try {
                while (rerunRequested) {
                    rerunRequested = false
                    matchPending()
                }
            } finally {
                _progress.value = null
                onMatched()
            }
        }
    }

    private suspend fun matchPending() {
        val pending = library.tracksWithStatus(MatchStatus.PENDING)
        if (pending.isEmpty()) return
        var done = 0
        var notFound = 0
        _progress.value = Progress(pending.size, 0, 0)
        coroutineScope {
            pending.map { track ->
                async {
                    val found = parallelSearches.withPermit { matchTrack(track) }
                    done++
                    if (!found) notFound++
                    _progress.value = Progress(pending.size, done, notFound)
                }
            }.awaitAll()
        }
    }

    private suspend fun matchTrack(track: Track): Boolean =
        matchTrack(track.id, track.title, track.artist, track.durationMs)

    /** true — пара найдена и трек можно играть. */
    private suspend fun matchTrack(trackId: Long, title: String, artist: String, durationMs: Long?): Boolean {
        val match = try {
            matcher.findBest(title, artist, durationMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Сеть или YouTube подвели — оставляем «ищем», попробуем при следующем запуске.
            return false
        }
        if (match == null) {
            library.applyMatch(trackId, null, null, MatchStatus.NOT_FOUND)
            return false
        }
        library.applyMatch(
            trackId,
            match.track.ref.url,
            match.track.artworkUrl,
            if (match.confident) MatchStatus.AUTO else MatchStatus.UNCERTAIN,
        )
        return true
    }

    private fun LinkedTrack.toNewTrack() = NewTrack(
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        originService = origin.service,
        originId = origin.id,
        playbackUrl = if (playable) origin.url else null,
        matchStatus = if (playable) MatchStatus.ORIGIN else MatchStatus.PENDING,
    )
}
