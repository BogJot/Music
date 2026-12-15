package dev.bogjot.music.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {

    @Query(
        """
        SELECT * FROM tracks
        WHERE in_library = 1 AND (:query = '' OR search_text LIKE '%' || :query || '%')
        ORDER BY added_at DESC
        """,
    )
    fun observeLibrary(query: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE last_played_at IS NOT NULL ORDER BY last_played_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE play_count > 0 ORDER BY play_count DESC, last_played_at DESC LIMIT :limit")
    fun observeFrequent(limit: Int): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE in_library = 1 AND playback_url IS NOT NULL AND (last_played_at IS NULL OR last_played_at < :before)
        ORDER BY COALESCE(last_played_at, 0) ASC, added_at DESC
        LIMIT :limit
        """,
    )
    fun observeForgotten(before: Long, limit: Int): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE rating = 1 ORDER BY COALESCE(added_at, last_played_at, 0) DESC")
    suspend fun liked(): List<TrackEntity>

    /** Добавленные в коллекцию за период (для итогов года). */
    @Query("SELECT * FROM tracks WHERE in_library = 1 AND added_at >= :from AND added_at < :to ORDER BY added_at")
    suspend fun addedBetween(from: Long, to: Long): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE download_state = 'DONE' ORDER BY title")
    fun observeDownloaded(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE download_state = 'QUEUED' AND playback_url IS NOT NULL ORDER BY id LIMIT 1")
    suspend fun nextQueuedDownload(): TrackEntity?

    @Query("SELECT COUNT(*) FROM tracks WHERE download_state = 'QUEUED'")
    suspend fun queuedDownloadCount(): Int

    @Query(
        """
        UPDATE tracks SET download_state = 'QUEUED', download_error = NULL
        WHERE id IN (:ids) AND (download_state IS NULL OR download_state != 'DONE')
        """,
    )
    suspend fun queueDownloads(ids: List<Long>)

    @Query("UPDATE tracks SET download_state = :state, local_path = :path, download_error = NULL WHERE id = :id")
    suspend fun setDownload(id: Long, state: String?, path: String?)

    @Query("UPDATE tracks SET download_state = 'FAILED', local_path = NULL, download_error = :error WHERE id = :id")
    suspend fun setDownloadFailed(id: Long, error: String)

    /** Не скачавшиеся — снова в очередь. */
    @Query("UPDATE tracks SET download_state = 'QUEUED', download_error = NULL WHERE download_state = 'FAILED'")
    suspend fun retryFailedDownloads(): Int

    /** Spotify-треки, для которых не нашлось пары на YouTube: скачивать нечего. */
    @Query(
        """
        UPDATE tracks SET download_state = 'FAILED', download_error = :error
        WHERE download_state = 'QUEUED' AND playback_url IS NULL AND match_status = 'NOT_FOUND'
        """,
    )
    suspend fun failUnmatchedDownloads(error: String)

    /** Не скачавшиеся и ждущие пары на YouTube — для списка «Не скачались». */
    @Query(
        """
        SELECT * FROM tracks
        WHERE download_state = 'FAILED' OR (download_state = 'QUEUED' AND playback_url IS NULL)
        ORDER BY title
        """,
    )
    fun observeDownloadIssues(): Flow<List<TrackEntity>>

    @Query("SELECT local_path FROM tracks WHERE playback_url = :url AND download_state = 'DONE' LIMIT 1")
    suspend fun localPathFor(url: String): String?

    @Query("UPDATE tracks SET trim_start_ms = :startMs, trim_end_ms = :endMs WHERE id = :id")
    suspend fun setTrim(id: Long, startMs: Long?, endMs: Long?)

    @Query("UPDATE tracks SET rating = :rating WHERE id = :id")
    suspend fun setRating(id: Long, rating: Int?)

    /** Пометить «нравится» те, у которых ещё нет оценки (лайки из YouTube Music). */
    @Query("UPDATE tracks SET rating = 1 WHERE id IN (:ids) AND rating IS NULL")
    suspend fun markLikedIfUnrated(ids: List<Long>)

    /** Треки библиотеки и плейлистов, у которых настроение ещё не определяли. */
    @Query(
        """
        SELECT * FROM tracks WHERE mood_auto IS NULL
            AND (in_library = 1 OR id IN (SELECT track_id FROM playlist_tracks))
        """,
    )
    suspend fun withoutMood(): List<TrackEntity>

    @Query("UPDATE tracks SET mood_auto = :moods WHERE id = :id")
    suspend fun setMoodAuto(id: Long, moods: String?)

    @Query("UPDATE tracks SET mood_manual = :moods WHERE id = :id")
    suspend fun setMoodManual(id: Long, moods: String?)

    /** Индекс настроений обновился — определить заново. */
    @Query("UPDATE tracks SET mood_auto = NULL")
    suspend fun resetMoodAuto()

    @Query("SELECT rating FROM tracks WHERE playback_url = :url LIMIT 1")
    fun observeRatingByUrl(url: String): Flow<Int?>

    @Query("SELECT origin_id FROM tracks WHERE rating = -1")
    suspend fun dislikedOriginIds(): List<String>

    @Query("SELECT playback_url FROM tracks WHERE last_played_at > :since AND playback_url IS NOT NULL")
    suspend fun playedSince(since: Long): List<String>

    @Query("UPDATE tracks SET playback_url = :url, artwork_url = COALESCE(:artwork, artwork_url), match_status = 'AUTO' WHERE id = :id")
    suspend fun replaceSource(id: Long, url: String, artwork: String?)

    @Query("SELECT * FROM tracks WHERE origin_service = :service AND origin_id = :originId LIMIT 1")
    suspend fun findByOrigin(service: String, originId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE playback_url = :url LIMIT 1")
    suspend fun findByPlaybackUrl(url: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getById(id: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE match_status = :status")
    suspend fun withStatus(status: String): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(track: TrackEntity): Long

    @Update
    suspend fun update(track: TrackEntity)

    @Query("UPDATE tracks SET in_library = :inLibrary, added_at = :addedAt WHERE id = :id")
    suspend fun setInLibrary(id: Long, inLibrary: Boolean, addedAt: Long?)

    @Query("UPDATE tracks SET last_played_at = :time, play_count = play_count + 1 WHERE id = :id")
    suspend fun markPlayed(id: Long, time: Long)
}

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT p.id AS id, p.name AS name, COUNT(pt.track_id) AS track_count,
            (SELECT t.artwork_url FROM playlist_tracks pt2
                JOIN tracks t ON t.id = pt2.track_id
                WHERE pt2.playlist_id = p.id AND t.artwork_url IS NOT NULL
                ORDER BY pt2.position LIMIT 1) AS cover_url
        FROM playlists p
        LEFT JOIN playlist_tracks pt ON pt.playlist_id = p.id
        GROUP BY p.id
        ORDER BY p.updated_at DESC
        """,
    )
    fun observeSummaries(): Flow<List<PlaylistSummaryRow>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observe(id: Long): Flow<PlaylistEntity?>

    @Query(
        """
        SELECT t.* FROM tracks t
        JOIN playlist_tracks pt ON pt.track_id = t.id
        WHERE pt.playlist_id = :playlistId
        ORDER BY pt.position
        """,
    )
    fun observeTracks(playlistId: Long): Flow<List<TrackEntity>>

    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    @Query("SELECT id FROM playlists WHERE source_url = :url ORDER BY id LIMIT 1")
    suspend fun findBySource(url: String): Long?

    @Query("SELECT track_id FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun trackIds(playlistId: Long): List<Long>

    @Query("UPDATE playlists SET name = :name, updated_at = :time WHERE id = :id")
    suspend fun rename(id: Long, name: String, time: Long)

    @Query("UPDATE playlists SET updated_at = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Query("SELECT COALESCE(MIN(position), 0) FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun minPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTracks(items: List<PlaylistTrackEntity>)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlist_id = :playlistId AND track_id = :trackId")
    suspend fun setPosition(playlistId: Long, trackId: Long, position: Int)

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId AND track_id = :trackId")
    suspend fun removeTrack(playlistId: Long, trackId: Long)
}

@Dao
interface StatsDao {

    @Insert
    suspend fun insert(play: PlayEntity): Long

    @Query("UPDATE plays SET listened_ms = COALESCE(listened_ms, 0) + :ms WHERE id = :id")
    suspend fun addListened(id: Long, ms: Long)

    /** Прослушивания за период вместе с треками — для итогов года. */
    @Query(
        """
        SELECT p.id AS play_id, p.played_at AS played_at, p.listened_ms AS listened_ms, t.*
        FROM plays p JOIN tracks t ON t.id = p.track_id
        WHERE p.played_at >= :from AND p.played_at < :to
        ORDER BY p.played_at
        """,
    )
    suspend fun playsBetween(from: Long, to: Long): List<PlayWithTrackRow>

    /** Самое раннее прослушивание (с какого года есть итоги). */
    @Query("SELECT MIN(played_at) FROM plays")
    suspend fun firstPlayAt(): Long?

    @Query(
        """
        SELECT t.*, COUNT(p.id) AS plays FROM plays p
        JOIN tracks t ON t.id = p.track_id
        WHERE p.played_at >= :since
        GROUP BY t.id
        ORDER BY plays DESC, MAX(p.played_at) DESC
        LIMIT :limit
        """,
    )
    suspend fun topTracks(since: Long, limit: Int): List<TrackPlaysRow>

    @Query(
        """
        SELECT t.artist AS artist, COUNT(p.id) AS plays FROM plays p
        JOIN tracks t ON t.id = p.track_id
        WHERE p.played_at >= :since
        GROUP BY t.artist
        ORDER BY plays DESC
        """,
    )
    suspend fun artists(since: Long): List<ArtistPlaysRow>

    @Query(
        """
        SELECT COUNT(p.id) AS plays, SUM(COALESCE(p.listened_ms, t.duration_ms)) AS duration_ms FROM plays p
        JOIN tracks t ON t.id = p.track_id
        WHERE p.played_at >= :since
        """,
    )
    suspend fun totals(since: Long): PlayTotalsRow

    /** Всё время: по счётчикам треков (они ведутся с самого начала, раньше таблицы plays). */
    @Query("SELECT *, play_count AS plays FROM tracks WHERE play_count > 0 ORDER BY play_count DESC LIMIT :limit")
    suspend fun topTracksAllTime(limit: Int): List<TrackPlaysRow>

    @Query("SELECT artist AS artist, SUM(play_count) AS plays FROM tracks WHERE play_count > 0 GROUP BY artist ORDER BY plays DESC")
    suspend fun artistsAllTime(): List<ArtistPlaysRow>

    @Query("SELECT SUM(play_count) AS plays, SUM(play_count * COALESCE(duration_ms, 0)) AS duration_ms FROM tracks")
    suspend fun totalsAllTime(): PlayTotalsRow
}

