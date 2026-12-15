package dev.bogjot.music.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Трек. Один на песню, откуда бы он ни пришёл.
 * origin_* — где трек нашли (YouTube, SoundCloud, Spotify), playback_url — откуда играть звук.
 */
@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["origin_service", "origin_id"], unique = true),
        Index(value = ["playback_url"]),
        Index(value = ["match_key"]),
        Index(value = ["in_library", "added_at"]),
    ],
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val artist: String,
    val album: String?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String?,
    @ColumnInfo(name = "origin_service") val originService: String,
    @ColumnInfo(name = "origin_id") val originId: String,
    @ColumnInfo(name = "playback_url") val playbackUrl: String?,
    @ColumnInfo(name = "match_status") val matchStatus: String,
    @ColumnInfo(name = "match_key") val matchKey: String,
    @ColumnInfo(name = "search_text") val searchText: String,
    @ColumnInfo(name = "in_library") val inLibrary: Boolean,
    @ColumnInfo(name = "added_at") val addedAt: Long?,
    @ColumnInfo(name = "last_played_at") val lastPlayedAt: Long? = null,
    @ColumnInfo(name = "play_count") val playCount: Int = 0,
    /** Путь к скачанному файлу (если скачан). */
    @ColumnInfo(name = "local_path") val localPath: String? = null,
    /** null — не скачан, QUEUED — ждёт скачивания, DONE — скачан, FAILED — не удалось. */
    @ColumnInfo(name = "download_state") val downloadState: String? = null,
    /** Почему не скачалось (для FAILED). */
    @ColumnInfo(name = "download_error") val downloadError: String? = null,
    /** 1 — нравится, -1 — не нравится (не предлагать в ленте), null — без оценки. */
    @ColumnInfo(name = "rating") val rating: Int? = null,
    /** Настроения, определённые автоматически («WORKOUT,FOCUS»); null — ещё не определяли, "" — не нашлось. */
    @ColumnInfo(name = "mood_auto") val moodAuto: String? = null,
    /** Настроения, выбранные вручную; если заданы, автоматические не используются. */
    @ColumnInfo(name = "mood_manual") val moodManual: String? = null,
    /** Обрезка при прослушивании: откуда начинать и где закончить (null — с начала / до конца). */
    @ColumnInfo(name = "trim_start_ms") val trimStartMs: Long? = null,
    @ColumnInfo(name = "trim_end_ms") val trimEndMs: Long? = null,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Ссылка, из которой плейлист был скопирован (если был). */
    @ColumnInfo(name = "source_url") val sourceUrl: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlist_id", "track_id"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["track_id"])],
)
data class PlaylistTrackEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: Long,
    @ColumnInfo(name = "track_id") val trackId: Long,
    val position: Int,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

/** Плейлист для списка: название, сколько треков и обложка первого. */
data class PlaylistSummaryRow(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "track_count") val trackCount: Int,
    @ColumnInfo(name = "cover_url") val coverUrl: String?,
)

/** Одно прослушивание (для статистики «за неделю / месяц / год»). */
@Entity(
    tableName = "plays",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["track_id"]), Index(value = ["played_at"])],
)
data class PlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "track_id") val trackId: Long,
    @ColumnInfo(name = "played_at") val playedAt: Long,
    /** Сколько трек реально звучал, мс (null — записи до версии 8: известно только, что включали). */
    @ColumnInfo(name = "listened_ms") val listenedMs: Long? = null,
)

/** Одно прослушивание вместе с треком. */
data class PlayWithTrackRow(
    @ColumnInfo(name = "play_id") val playId: Long,
    @ColumnInfo(name = "played_at") val playedAt: Long,
    @ColumnInfo(name = "listened_ms") val listenedMs: Long?,
    @androidx.room.Embedded val track: TrackEntity,
)

/** Трек и сколько раз его слушали. */
data class TrackPlaysRow(
    @androidx.room.Embedded val track: TrackEntity,
    @ColumnInfo(name = "plays") val plays: Int,
)

/** Исполнитель и сколько раз его слушали. */
data class ArtistPlaysRow(
    @ColumnInfo(name = "artist") val artist: String,
    @ColumnInfo(name = "plays") val plays: Int,
)

/** Итоги за период: прослушиваний и примерно минут. */
data class PlayTotalsRow(
    @ColumnInfo(name = "plays") val plays: Int,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
)

