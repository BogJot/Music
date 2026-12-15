package dev.bogjot.music.data

import androidx.room.withTransaction
import dev.bogjot.music.data.db.ArtistPlaysRow
import dev.bogjot.music.data.db.MusicDatabase
import dev.bogjot.music.data.db.PlayEntity
import dev.bogjot.music.data.db.PlayTotalsRow
import dev.bogjot.music.data.db.TrackPlaysRow
import dev.bogjot.music.data.db.PlaylistEntity
import dev.bogjot.music.data.db.PlaylistTrackEntity
import dev.bogjot.music.data.db.TrackEntity
import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.domain.RecapAdded
import dev.bogjot.music.domain.RecapPlay
import dev.bogjot.music.domain.RecapTrack
import dev.bogjot.music.domain.YearRecap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import dev.bogjot.music.domain.TextNormalizer
import dev.bogjot.music.sources.api.ServiceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Насколько надёжно найден звук для трека. */
enum class MatchStatus {
    /** Трек сам с YouTube/SoundCloud — играем как есть. */
    ORIGIN,

    /** Пара на YouTube найдена уверенно. */
    AUTO,

    /** Пара найдена, но не уверенно — стоит проверить на слух. */
    UNCERTAIN,

    /** Ещё ищем пару на YouTube. */
    PENDING,

    /** Не нашли ничего похожего. */
    NOT_FOUND,
}

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
    val playbackUrl: String?,
    val matchStatus: MatchStatus,
    val originService: String,
    val inLibrary: Boolean,
    /** ID трека в исходном сервисе (videoId, id в Spotify). */
    val originId: String = "",
    val lastPlayedAt: Long? = null,
    val addedAt: Long? = null,
    val playCount: Int = 0,
    val downloadState: DownloadState = DownloadState.NONE,
    /** Почему не скачалось (для [DownloadState.FAILED]). */
    val downloadError: String? = null,
    /** Настроения трека (выбранные вручную или определённые автоматически). */
    val moods: Set<MoodCategory> = emptySet(),
    /** false — настроение ещё не определяли. */
    val moodKnown: Boolean = false,
    /** Настроение выбрано вручную. */
    val moodManual: Boolean = false,
    /** Обрезка при прослушивании: откуда начинать и где закончить (null — с начала / до конца). */
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
) {
    val isTrimmed: Boolean get() = trimStartMs != null || trimEndMs != null
    val isPlayable: Boolean get() = playbackUrl != null
    val isDownloaded: Boolean get() = downloadState == DownloadState.DONE
}

enum class DownloadState { NONE, QUEUED, DONE, FAILED }

data class Playlist(val id: Long, val name: String, val sourceUrl: String?)

data class PlaylistSummary(val id: Long, val name: String, val trackCount: Int, val coverUrl: String?)

/** Данные для сохранения трека. */
data class NewTrack(
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val artworkUrl: String?,
    val originService: ServiceId,
    val originId: String,
    val playbackUrl: String?,
    val matchStatus: MatchStatus,
)

/** Библиотека и плейлисты: всё хранится на телефоне в базе Room. */
class LibraryRepository(private val db: MusicDatabase) {

    private val tracks = db.trackDao()
    private val playlists = db.playlistDao()
    private val stats = db.statsDao()

    fun observeLibrary(query: String): Flow<List<Track>> =
        tracks.observeLibrary(TextNormalizer.normalize(query)).map { list -> list.map { it.toModel() } }

    /** Недавно игравшие (в том числе найденные через поиск). */
    fun observeRecent(limit: Int = 30): Flow<List<Track>> =
        tracks.observeRecent(limit).map { list -> list.map { it.toModel() } }

    /** Чаще всего слушаю. */
    fun observeFrequent(limit: Int = 40): Flow<List<Track>> =
        tracks.observeFrequent(limit).map { list -> list.map { it.toModel() } }

    /** Треки библиотеки, которые давно (2 недели+) или ни разу не звучали. */
    fun observeForgotten(limit: Int = 30): Flow<List<Track>> =
        tracks.observeForgotten(System.currentTimeMillis() - FORGOTTEN_AFTER_MS, limit)
            .map { list -> list.map { it.toModel() } }

    /** Понравившиеся (оценка «нравится»). */
    suspend fun likedTracks(): List<Track> = tracks.liked().map { it.toModel() }

    fun observePlaylists(): Flow<List<PlaylistSummary>> =
        playlists.observeSummaries().map { rows ->
            rows.map { PlaylistSummary(it.id, it.name, it.trackCount, it.coverUrl) }
        }

    fun observePlaylist(id: Long): Flow<Playlist?> =
        playlists.observe(id).map { it?.let { p -> Playlist(p.id, p.name, p.sourceUrl) } }

    fun observePlaylistTracks(id: Long): Flow<List<Track>> =
        playlists.observeTracks(id).map { list -> list.map { it.toModel() } }

    /**
     * Сохраняет трек (или находит уже сохранённый такой же) и возвращает его id.
     * [addToLibrary] — показывать ли трек в «Моих треках».
     */
    suspend fun saveTrack(track: NewTrack, addToLibrary: Boolean = true): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        val existing = tracks.findByOrigin(track.originService.name, track.originId)
            ?: track.playbackUrl?.let { tracks.findByPlaybackUrl(it) }
        if (existing != null) {
            if (addToLibrary && !existing.inLibrary) tracks.setInLibrary(existing.id, true, now)
            if (existing.playbackUrl == null && track.playbackUrl != null) {
                tracks.update(
                    existing.copy(
                        playbackUrl = track.playbackUrl,
                        matchStatus = track.matchStatus.name,
                        artworkUrl = existing.artworkUrl ?: track.artworkUrl,
                    ),
                )
            }
            existing.id
        } else {
            tracks.insert(
                TrackEntity(
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    artworkUrl = track.artworkUrl,
                    originService = track.originService.name,
                    originId = track.originId,
                    playbackUrl = track.playbackUrl,
                    matchStatus = track.matchStatus.name,
                    matchKey = TextNormalizer.matchKey(track.title, track.artist),
                    searchText = TextNormalizer.searchText(track.title, track.artist, track.album),
                    inLibrary = addToLibrary,
                    addedAt = if (addToLibrary) now else null,
                ),
            )
        }
    }

    // ---------- Скачивание ----------

    fun observeDownloaded(): Flow<List<Track>> =
        tracks.observeDownloaded().map { list -> list.map { it.toModel() } }

    suspend fun queueDownloads(ids: List<Long>) = tracks.queueDownloads(ids)

    /** Следующий трек в очереди скачивания (у которого уже есть звук) и его путь к файлу не нужен. */
    suspend fun nextQueuedDownload(): Track? = tracks.nextQueuedDownload()?.toModel()

    suspend fun queuedDownloadCount(): Int = tracks.queuedDownloadCount()

    suspend fun markDownloaded(id: Long, path: String) = tracks.setDownload(id, "DONE", path)

    suspend fun clearDownload(id: Long) = tracks.setDownload(id, null, null)

    suspend fun markDownloadFailed(id: Long, error: String) = tracks.setDownloadFailed(id, error)

    /** Все не скачавшиеся — снова в очередь. Возвращает, сколько их. */
    suspend fun retryFailedDownloads(): Int = tracks.retryFailedDownloads()

    suspend fun failUnmatchedDownloads(error: String) = tracks.failUnmatchedDownloads(error)

    /** Не скачавшиеся и ждущие пары на YouTube. */
    fun observeDownloadIssues(): Flow<List<Track>> =
        tracks.observeDownloadIssues().map { list -> list.map { it.toModel() } }

    suspend fun localPathOf(id: Long): String? = tracks.getById(id)?.localPath

    /** Путь к скачанному файлу по адресу трека (для воспроизведения без сети). */
    suspend fun localPathFor(playbackUrl: String): String? = tracks.localPathFor(playbackUrl)

    // ---------- Оценки и лента ----------

    suspend fun setRating(id: Long, rating: Int?) = tracks.setRating(id, rating)

    suspend fun markLiked(ids: List<Long>) = ids.chunked(500).forEach { tracks.markLikedIfUnrated(it) }

    /** Оценка трека, который сейчас играет (по адресу звука); null — без оценки или трека нет в базе. */
    fun observeRating(playbackUrl: String): Flow<Int?> = tracks.observeRatingByUrl(playbackUrl)

    suspend fun dislikedOriginIds(): Set<String> = tracks.dislikedOriginIds().toSet()

    suspend fun playedSince(since: Long): Set<String> = tracks.playedSince(since).toSet()

    /** Выбрать другую версию трека (ручная замена). */
    suspend fun replaceSource(id: Long, url: String, artworkUrl: String?) = tracks.replaceSource(id, url, artworkUrl)

    suspend fun getTrack(id: Long): Track? = tracks.getById(id)?.toModel()

    suspend fun removeFromLibrary(trackId: Long) = tracks.setInLibrary(trackId, false, null)

    suspend fun tracksWithStatus(status: MatchStatus): List<Track> =
        tracks.withStatus(status.name).map { it.toModel() }

    /** Записать результат поиска пары на YouTube. */
    suspend fun applyMatch(trackId: Long, playbackUrl: String?, artworkUrl: String?, status: MatchStatus) {
        val existing = tracks.getById(trackId) ?: return
        tracks.update(
            existing.copy(
                playbackUrl = playbackUrl,
                artworkUrl = existing.artworkUrl ?: artworkUrl,
                matchStatus = status.name,
            ),
        )
    }

    /** Трек начал играть: счётчик и запись в журнал. Возвращает номер записи (для [addListened]). */
    suspend fun markPlayed(trackId: Long): Long = db.withTransaction {
        val now = System.currentTimeMillis()
        tracks.markPlayed(trackId, now)
        stats.insert(PlayEntity(trackId = trackId, playedAt = now))
    }

    /** Сколько это прослушивание реально звучало. */
    suspend fun addListened(playId: Long, listenedMs: Long) = stats.addListened(playId, listenedMs)

    // ---------- Настроения ----------

    suspend fun tracksWithoutMood(): List<Track> = tracks.withoutMood().map { it.toModel() }

    suspend fun setMoodAuto(id: Long, moods: Set<MoodCategory>) = tracks.setMoodAuto(id, MoodCategory.format(moods))

    /** null — снова определять автоматически. */
    suspend fun setMoodManual(id: Long, moods: Set<MoodCategory>?) =
        tracks.setMoodManual(id, moods?.let(MoodCategory::format))

    suspend fun resetMoodAuto() = tracks.resetMoodAuto()

    /** Обрезка при прослушивании; null — без обрезки с этой стороны. */
    suspend fun setTrim(id: Long, startMs: Long?, endMs: Long?) = tracks.setTrim(id, startMs, endMs)

    /** Статистика прослушиваний за период. */
    suspend fun stats(period: StatsPeriod): Stats {
        val rows: List<TrackPlaysRow>
        val artistRows: List<ArtistPlaysRow>
        val totals: PlayTotalsRow
        if (period.days == null) {
            rows = stats.topTracksAllTime(TOP)
            artistRows = stats.artistsAllTime()
            totals = stats.totalsAllTime()
        } else {
            val since = System.currentTimeMillis() - period.days * DAY_MS
            rows = stats.topTracks(since, TOP)
            artistRows = stats.artists(since)
            totals = stats.totals(since)
        }
        // «A feat. B» и «A» — один исполнитель.
        val artists = artistRows
            .groupBy { TextNormalizer.primaryArtist(it.artist).ifBlank { it.artist } }
            .map { (name, list) -> name to list.sumOf { it.plays } }
            .sortedByDescending { it.second }
            .take(TOP)
        return Stats(
            plays = totals.plays,
            minutes = (totals.durationMs ?: 0L) / 60_000,
            topTracks = rows.map { it.track.toModel() to it.plays },
            topArtists = artists,
        )
    }

    /** Итоги года: цифры и сами треки (чтобы их можно было включить). */
    suspend fun yearRecap(year: Int, zone: ZoneId = ZoneId.systemDefault()): YearRecapData {
        val from = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = stats.playsBetween(from, to)
        val added = tracks.addedBetween(from, to)
        val models = (rows.map { it.track } + added).distinctBy { it.id }.associate { it.id to it.toModel() }
        return withContext(Dispatchers.Default) {
            val recapTracks = models.mapValues { (_, t) -> RecapTrack(t.id, t.title, t.artist, t.artworkUrl, t.durationMs, t.moods) }
            val recap = YearRecap.compute(
                year = year,
                plays = rows.map { RecapPlay(it.playedAt, it.listenedMs, recapTracks.getValue(it.track.id)) },
                added = added.mapNotNull { e -> e.addedAt?.let { RecapAdded(it, recapTracks.getValue(e.id)) } },
                zone = zone,
            )
            YearRecapData(recap, models)
        }
    }

    /** Годы, за которые есть прослушивания (новые первыми); текущий — всегда. */
    suspend fun recapYears(zone: ZoneId = ZoneId.systemDefault()): List<Int> {
        val now = LocalDate.now(zone).year
        val first = stats.firstPlayAt()?.let { java.time.Instant.ofEpochMilli(it).atZone(zone).year } ?: now
        return (minOf(first, now)..now).reversed().toList()
    }

    suspend fun createPlaylist(name: String, sourceUrl: String? = null): Long {
        val now = System.currentTimeMillis()
        return playlists.insert(PlaylistEntity(name = name.trim(), sourceUrl = sourceUrl, createdAt = now, updatedAt = now))
    }

    /** Плейлист, скопированный по этой ссылке раньше (если он ещё есть). */
    suspend fun findPlaylistBySource(url: String): Long? = playlists.findBySource(url)

    suspend fun playlistTrackIds(playlistId: Long): Set<Long> = playlists.trackIds(playlistId).toSet()

    suspend fun renamePlaylist(id: Long, name: String) =
        playlists.rename(id, name.trim(), System.currentTimeMillis())

    suspend fun deletePlaylist(id: Long) = playlists.delete(id)

    /** Добавить треки в конец плейлиста (уже имеющиеся пропускаются). */
    suspend fun addToPlaylist(playlistId: Long, trackIds: List<Long>) = db.withTransaction {
        val now = System.currentTimeMillis()
        var position = playlists.maxPosition(playlistId)
        playlists.addTracks(
            trackIds.distinct().map { PlaylistTrackEntity(playlistId, it, ++position, now) },
        )
        playlists.touch(playlistId, now)
    }

    /** Добавить треки в начало плейлиста в том же порядке (для новых лайков). */
    suspend fun addToPlaylistStart(playlistId: Long, trackIds: List<Long>) = db.withTransaction {
        val now = System.currentTimeMillis()
        val ids = trackIds.distinct()
        val start = playlists.minPosition(playlistId) - ids.size
        playlists.addTracks(ids.mapIndexed { i, id -> PlaylistTrackEntity(playlistId, id, start + i, now) })
        playlists.touch(playlistId, now)
    }

    /** Новый порядок треков плейлиста (после перетаскивания). */
    suspend fun reorderPlaylist(playlistId: Long, trackIds: List<Long>) = db.withTransaction {
        trackIds.forEachIndexed { i, id -> playlists.setPosition(playlistId, id, i) }
        playlists.touch(playlistId, System.currentTimeMillis())
    }

    suspend fun removeFromPlaylist(playlistId: Long, trackId: Long) {
        playlists.removeTrack(playlistId, trackId)
        playlists.touch(playlistId, System.currentTimeMillis())
    }

    private companion object {
        const val FORGOTTEN_AFTER_MS = 14L * 24 * 60 * 60 * 1000
        const val DAY_MS = 24L * 60 * 60 * 1000
        const val TOP = 20
    }

    private fun TrackEntity.toModel() = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        artworkUrl = artworkUrl,
        playbackUrl = playbackUrl,
        matchStatus = runCatching { MatchStatus.valueOf(matchStatus) }.getOrDefault(MatchStatus.ORIGIN),
        originService = originService,
        inLibrary = inLibrary,
        originId = originId,
        lastPlayedAt = lastPlayedAt,
        addedAt = addedAt,
        playCount = playCount,
        downloadState = when (downloadState) {
            "DONE" -> if (localPath != null) DownloadState.DONE else DownloadState.NONE
            "QUEUED" -> DownloadState.QUEUED
            "FAILED" -> DownloadState.FAILED
            else -> DownloadState.NONE
        },
        downloadError = downloadError,
        moods = MoodCategory.parse(moodManual ?: moodAuto),
        moodKnown = moodManual != null || moodAuto != null,
        moodManual = moodManual != null,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
    )
}

/** Период статистики; days = null — всё время. */
enum class StatsPeriod(val title: String, val days: Int?) {
    WEEK("Неделя", 7),
    MONTH("Месяц", 30),
    YEAR("Год", 365),
    ALL("Всё время", null),
}

/** Итоги года и треки из них по id (для «Играть»). */
data class YearRecapData(val recap: YearRecap, val tracks: Map<Long, Track>)

data class Stats(
    val plays: Int,
    /** Примерно минут прослушано (по длительности треков). */
    val minutes: Long,
    val topTracks: List<Pair<Track, Int>>,
    val topArtists: List<Pair<String, Int>>,
)

