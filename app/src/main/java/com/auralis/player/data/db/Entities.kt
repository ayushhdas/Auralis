package com.auralis.player.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["source"]),
        Index(value = ["isFavorite"]),
        Index(value = ["lastPlayedAtMs"])
    ]
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val contentUri: String,
    val artworkUri: String?,
    val folderPath: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val source: String, // LOCAL, ONLINE, BUILT_IN
    val onlineVideoId: String?,
    val isFavorite: Boolean,
    val localCachePath: String?,
    val playCount: Int,
    val lastPlayedAtMs: Long
)

@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val trackKey: String,
    val provider: String,
    val rawContent: String,
    val isWordSynced: Boolean,
    val offsetMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAtMs: Long
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["trackId"])
    ]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: String,
    val position: Int
)

@Entity(tableName = "video_progress")
data class VideoProgressEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val contentUri: String,
    val positionMs: Long,
    val durationMs: Long,
    val externalSubtitleUri: String?,
    val subtitleDelayMs: Long,
    val audioTrackId: Int,
    val updatedAtMs: Long
)

@Entity(tableName = "bluetooth_sync_profiles")
data class BluetoothSyncProfileEntity(
    @PrimaryKey val deviceKey: String,
    val delayMs: Int,
    val externalVolume: Float,
    val eqPresetName: String,
    val updatedAtMs: Long
)

@Entity(
    tableName = "listening_events",
    indices = [Index(value = ["timestampMs"])]
)
data class ListeningEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val title: String,
    val artist: String,
    val durationListenedMs: Long,
    val timestampMs: Long
)
