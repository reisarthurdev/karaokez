package com.reisarthurdev.karaokez.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TrackStatus { PROCESSING, READY, FAILED }

/** Uma faixa de karaokê salva (ou em processamento). A chave é o id do vídeo no YouTube. */
@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val videoId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val thumbnailUrl: String?,
    val thumbnailPath: String? = null,
    val instrumentalPath: String? = null,
    /** Texto LRC (sincronizado) ou letra simples, conforme [lyricsSynced]. */
    val lyrics: String? = null,
    val lyricsSynced: Boolean = false,
    val lyricsOffsetMs: Long = 0,
    val status: TrackStatus = TrackStatus.PROCESSING,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)
