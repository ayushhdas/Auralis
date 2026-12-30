package com.auralis.player.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        LyricsCacheEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        VideoProgressEntity::class,
        BluetoothSyncProfileEntity::class,
        ListeningEventEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class AuralisDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun videoProgressDao(): VideoProgressDao
    abstract fun bluetoothProfileDao(): BluetoothProfileDao
    abstract fun listeningEventDao(): ListeningEventDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_source` ON `tracks` (`source`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_isFavorite` ON `tracks` (`isFavorite`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_lastPlayedAtMs` ON `tracks` (`lastPlayedAtMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_listening_events_timestampMs` ON `listening_events` (`timestampMs`)")
                // Remove any orphaned playlist_tracks before recreating with foreign key cascade
                db.execSQL("DELETE FROM `playlist_tracks` WHERE `playlistId` NOT IN (SELECT `id` FROM `playlists`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playlist_tracks_new` (
                        `playlistId` INTEGER NOT NULL,
                        `trackId` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        PRIMARY KEY(`playlistId`, `trackId`),
                        FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO `playlist_tracks_new` (`playlistId`, `trackId`, `position`) " +
                        "SELECT `playlistId`, `trackId`, `position` FROM `playlist_tracks`"
                )
                db.execSQL("DROP TABLE `playlist_tracks`")
                db.execSQL("ALTER TABLE `playlist_tracks_new` RENAME TO `playlist_tracks`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_playlistId` ON `playlist_tracks` (`playlistId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_tracks_trackId` ON `playlist_tracks` (`trackId`)")
            }
        }

        fun build(context: Context): AuralisDatabase = Room.databaseBuilder(
            context.applicationContext,
            AuralisDatabase::class.java,
            "auralis.db"
        )
            .addMigrations(MIGRATION_1_2)
            .build()
    }
}
