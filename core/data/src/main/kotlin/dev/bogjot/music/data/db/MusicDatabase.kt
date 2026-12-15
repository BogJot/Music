package dev.bogjot.music.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TrackEntity::class, PlaylistEntity::class, PlaylistTrackEntity::class, PlayEntity::class],
    version = 8,
    exportSchema = true,
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun statsDao(): StatsDao

    companion object {
        /** Версия 2: скачивание музыки на телефон. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN local_path TEXT")
                db.execSQL("ALTER TABLE tracks ADD COLUMN download_state TEXT")
            }
        }

        /** Версия 3: оценки «нравится / не нравится» для ленты. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN rating INTEGER")
            }
        }

        /** Версия 4: журнал прослушиваний для статистики. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `plays` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`track_id` INTEGER NOT NULL, " +
                        "`played_at` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`track_id`) REFERENCES `tracks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plays_track_id` ON `plays` (`track_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_plays_played_at` ON `plays` (`played_at`)")
            }
        }

        /** Версия 5: настроения треков (для фильтра в плейлистах). */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN mood_auto TEXT")
                db.execSQL("ALTER TABLE tracks ADD COLUMN mood_manual TEXT")
            }
        }

        /** Версия 6: причина, почему трек не скачался. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN download_error TEXT")
            }
        }

        /** Версия 7: обрезка песни при прослушивании. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tracks ADD COLUMN trim_start_ms INTEGER")
                db.execSQL("ALTER TABLE tracks ADD COLUMN trim_end_ms INTEGER")
            }
        }

        /** Версия 8: сколько каждый трек реально звучал (для итогов года). */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE plays ADD COLUMN listened_ms INTEGER")
            }
        }

        fun create(context: Context): MusicDatabase =
            Room.databaseBuilder(context, MusicDatabase::class.java, "music.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .build()
    }
}
