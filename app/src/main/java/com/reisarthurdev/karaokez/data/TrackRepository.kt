package com.reisarthurdev.karaokez.data

import android.content.Context
import com.reisarthurdev.karaokez.data.db.TrackDao
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.db.TrackStatus
import com.reisarthurdev.karaokez.data.youtube.SongResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

/** Biblioteca local: banco + arquivos de cada faixa em files/tracks/<videoId>/. */
class TrackRepository(context: Context, private val dao: TrackDao) {
    private val tracksDir = File(context.filesDir, "tracks")

    fun observeAll(): Flow<List<TrackEntity>> = dao.observeAll()
    fun observe(videoId: String): Flow<TrackEntity?> = dao.observe(videoId)
    suspend fun get(videoId: String): TrackEntity? = dao.get(videoId)

    fun dirFor(videoId: String): File = File(tracksDir, videoId).apply { mkdirs() }

    /**
     * Áudio original (com voz) baixado do YouTube. Fica guardado para tocar junto com a letra
     * enquanto a separação ainda roda. Só existe depois do download completo.
     */
    fun originalFile(videoId: String): File = File(File(tracksDir, videoId), "original.audio")

    suspend fun setThumbnail(videoId: String, file: File) = dao.updateThumbnail(videoId, file.absolutePath)

    /** Cria (ou reinicia) o registro de uma faixa que vai entrar na fila de processamento. */
    suspend fun startProcessing(song: SongResult) {
        val existing = dao.get(song.videoId)
        dao.upsert(
            (existing ?: TrackEntity(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                durationMs = song.durationSec * 1000,
                thumbnailUrl = song.thumbnailUrl,
            )).copy(status = TrackStatus.PROCESSING, error = null),
        )
    }

    suspend fun markReady(
        videoId: String,
        instrumental: File,
        thumbnail: File?,
        durationMs: Long,
        lyrics: String?,
        synced: Boolean,
    ) {
        val track = dao.get(videoId) ?: return
        dao.upsert(
            track.copy(
                instrumentalPath = instrumental.absolutePath,
                thumbnailPath = thumbnail?.absolutePath ?: track.thumbnailPath,
                durationMs = durationMs.takeIf { it > 0 } ?: track.durationMs,
                lyrics = lyrics ?: track.lyrics,
                lyricsSynced = if (lyrics != null) synced else track.lyricsSynced,
                status = TrackStatus.READY,
                error = null,
            ),
        )
    }

    suspend fun markProcessing(videoId: String) = dao.updateStatus(videoId, TrackStatus.PROCESSING, null)

    suspend fun markFailed(videoId: String, error: String) = dao.updateStatus(videoId, TrackStatus.FAILED, error)

    suspend fun setLyrics(videoId: String, lyrics: String?, synced: Boolean) = dao.updateLyrics(videoId, lyrics, synced)

    suspend fun setLyricsOffset(videoId: String, offsetMs: Long) = dao.updateLyricsOffset(videoId, offsetMs)

    suspend fun delete(videoId: String) = withContext(Dispatchers.IO) {
        dao.delete(videoId)
        File(tracksDir, videoId).deleteRecursively()
    }
}
