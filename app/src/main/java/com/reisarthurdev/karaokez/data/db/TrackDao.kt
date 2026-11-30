package com.reisarthurdev.karaokez.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE videoId = :videoId")
    fun observe(videoId: String): Flow<TrackEntity?>

    @Query("SELECT * FROM tracks WHERE videoId = :videoId")
    suspend fun get(videoId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE status = :status")
    suspend fun withStatus(status: TrackStatus): List<TrackEntity>

    @Upsert
    suspend fun upsert(track: TrackEntity)

    @Query("UPDATE tracks SET status = :status, error = :error WHERE videoId = :videoId")
    suspend fun updateStatus(videoId: String, status: TrackStatus, error: String?)

    @Query("UPDATE tracks SET lyrics = :lyrics, lyricsSynced = :synced, lyricsOffsetMs = 0 WHERE videoId = :videoId")
    suspend fun updateLyrics(videoId: String, lyrics: String?, synced: Boolean)

    @Query("UPDATE tracks SET thumbnailPath = :path WHERE videoId = :videoId")
    suspend fun updateThumbnail(videoId: String, path: String)

    @Query("UPDATE tracks SET lyricsOffsetMs = :offsetMs WHERE videoId = :videoId")
    suspend fun updateLyricsOffset(videoId: String, offsetMs: Long)

    @Query("DELETE FROM tracks WHERE videoId = :videoId")
    suspend fun delete(videoId: String)
}
