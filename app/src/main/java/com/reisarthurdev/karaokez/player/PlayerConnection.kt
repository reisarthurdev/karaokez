package com.reisarthurdev.karaokez.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.reisarthurdev.karaokez.data.db.TrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

data class PlaybackState(
    val mediaId: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0,
)

/** Conexão única com o [PlaybackService] via MediaController, compartilhada pelo app. */
/** mediaId do áudio original (com voz) de uma faixa ainda em separação. */
fun originalMediaId(videoId: String) = "$videoId#original"

class PlayerConnection(private val context: Context) {
    private val lock = Mutex()
    private var controller: MediaController? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    suspend fun controller(): MediaController = lock.withLock {
        controller?.takeIf { it.isConnected } ?: run {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            MediaController.Builder(context, token).buildAsync().await().also {
                it.addListener(listener)
                controller = it
                publish(it)
            }
        }
    }

    /**
     * Carrega o instrumental da faixa (se ainda não for o atual) e toca. Se estava tocando o
     * original da mesma faixa (durante a separação), continua do mesmo ponto e no mesmo estado.
     */
    suspend fun play(track: TrackEntity) {
        val c = controller()
        val current = c.currentMediaItem?.mediaId
        if (current == track.videoId) return
        val path = track.instrumentalPath ?: return
        val continuing = current == originalMediaId(track.videoId)
        load(
            c,
            mediaId = track.videoId,
            file = File(path),
            track = track,
            startMs = if (continuing) c.currentPosition else 0L,
            playWhenReady = if (continuing) c.playWhenReady else true,
        )
    }

    /** Toca o áudio original (com voz) enquanto o instrumental ainda está sendo separado. */
    suspend fun playOriginal(track: TrackEntity, file: File) {
        val c = controller()
        val current = c.currentMediaItem?.mediaId
        if (current == track.videoId || current == originalMediaId(track.videoId)) return
        load(c, originalMediaId(track.videoId), file, track, startMs = 0L, playWhenReady = true)
    }

    private fun load(c: MediaController, mediaId: String, file: File, track: TrackEntity, startMs: Long, playWhenReady: Boolean) {
        val item = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(Uri.fromFile(file))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setArtworkUri(track.thumbnailPath?.let { Uri.fromFile(File(it)) })
                    .build(),
            )
            .build()
        c.setMediaItem(item, startMs)
        c.prepare()
        c.playWhenReady = playWhenReady
    }

    /** Posição atual lida direto do controller (para animação por frame). */
    fun positionMs(): Long = controller?.currentPosition ?: 0L

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
            c.play()
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0))
    }

    fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        seekTo(c.currentPosition + deltaMs)
    }

    /** Para e solta a faixa (ex.: quando ela é apagada da biblioteca). */
    fun stopIf(videoId: String) {
        val c = controller ?: return
        if (c.currentMediaItem?.mediaId in setOf(videoId, originalMediaId(videoId))) {
            c.stop()
            c.clearMediaItems()
        }
    }

    private fun publish(player: Player) {
        _state.value = PlaybackState(
            mediaId = player.currentMediaItem?.mediaId,
            isPlaying = player.isPlaying,
            durationMs = player.duration.takeIf { it > 0 } ?: 0L,
        )
    }
}
