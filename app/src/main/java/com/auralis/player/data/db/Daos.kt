package com.auralis.player.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY dateAddedSec DESC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks")
    suspend fun getAllOnce(): List<TrackEntity>

    @Query("SELECT id FROM tracks WHERE source = 'LOCAL'")
    suspend fun getLocalIdsOnce(): List<String>

    @Upsert
    suspend fun upsert(track: TrackEntity)

    @Upsert
    suspend fun upsertAll(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE tracks SET localCachePath = :path WHERE id = :id")
    suspend fun setLocalCachePath(id: String, path: String?)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAtMs = :nowMs WHERE id = :id")
    suspend fun recordPlay(id: String, nowMs: Long)

    @Query("UPDATE tracks SET title = :title, artist = :artist, album = :album WHERE id = :id")
    suspend fun updateMetadata(id: String, title: String, artist: String, album: String)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Transaction
    suspend fun pruneMissingLocalSafe(activeIds: Set<String>) {
        val missing = getLocalIdsOnce().filter { it !in activeIds }
        // Chunked below SQLite's 999 bind-parameter limit on Android 9/10
        for (chunk in missing.chunked(900)) {
            deleteByIds(chunk)
        }
    }
}

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics_cache WHERE trackKey = :key LIMIT 1")
    suspend fun get(key: String): LyricsCacheEntity?

    @Upsert
    suspend fun put(entity: LyricsCacheEntity)

    @Query("UPDATE lyrics_cache SET offsetMs = :offsetMs WHERE trackKey = :key")
    suspend fun updateOffset(key: String, offsetMs: Long)

    @Query("DELETE FROM lyrics_cache WHERE trackKey = :key")
    suspend fun delete(key: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAtMs DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_tracks ORDER BY playlistId, position")
    fun observeAllCrossRefs(): Flow<List<PlaylistTrackCrossRef>>

    @Insert
    suspend fun insertPlaylist(entity: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addTrack(ref: PlaylistTrackCrossRef)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrack(playlistId: Long, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylistRow(id: Long)

    @Transaction
    suspend fun deletePlaylist(id: Long) {
        clearPlaylistTracks(id)
        deletePlaylistRow(id)
    }

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun nextPosition(playlistId: Long): Int

    @Transaction
    suspend fun appendTrack(playlistId: Long, trackId: String) {
        val pos = nextPosition(playlistId)
        addTrack(PlaylistTrackCrossRef(playlistId, trackId, pos))
    }
}

@Dao
interface VideoProgressDao {
    @Query("SELECT * FROM video_progress")
    fun observeAll(): Flow<List<VideoProgressEntity>>

    @Query("SELECT * FROM video_progress WHERE videoId = :id LIMIT 1")
    suspend fun get(id: String): VideoProgressEntity?

    @Upsert
    suspend fun upsert(entity: VideoProgressEntity)
}

@Dao
interface BluetoothProfileDao {
    @Query("SELECT * FROM bluetooth_sync_profiles WHERE deviceKey = :key LIMIT 1")
    suspend fun get(key: String): BluetoothSyncProfileEntity?

    @Query("SELECT * FROM bluetooth_sync_profiles")
    suspend fun getAllOnce(): List<BluetoothSyncProfileEntity>

    @Upsert
    suspend fun upsert(profile: BluetoothSyncProfileEntity)
}

@Dao
interface ListeningEventDao {
    @Insert
    suspend fun insert(event: ListeningEventEntity)

    @Query("SELECT * FROM listening_events ORDER BY timestampMs DESC LIMIT 500")
    fun observeRecent(): Flow<List<ListeningEventEntity>>

    @Query("SELECT COALESCE(SUM(durationListenedMs), 0) FROM listening_events")
    fun observeTotalMs(): Flow<Long>

    @Query("SELECT COUNT(*) FROM listening_events")
    fun observeTotalPlays(): Flow<Int>

    @Query("SELECT COUNT(DISTINCT trackId) FROM listening_events")
    fun observeUniqueTrackCount(): Flow<Int>

    @Query("DELETE FROM listening_events WHERE id NOT IN (SELECT id FROM listening_events ORDER BY timestampMs DESC LIMIT 5000)")
    suspend fun pruneOldEvents()
}
