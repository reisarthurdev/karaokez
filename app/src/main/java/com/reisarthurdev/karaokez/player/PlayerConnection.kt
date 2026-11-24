package com.reisarthurdev.karaokez.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.reisarthurdev.karaokez.data.db.TrackEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class PlaybackState(
    /** videoId tocando, ou [liveMediaId] se for o instrumental ainda em separação. */
    val mediaId: String? = null,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0,
)

/** mediaId do instrumental "ao vivo" de uma faixa ainda em separação. */
fun liveMediaId(videoId: String) = "$videoId#live"

/**
 * Player do app: um ExoPlayer simples, só enquanto o player da letra está aberto (sem serviço
 * em segundo plano nem notificação). Todos os métodos devem ser chamados na thread principal.
 */
@OptIn(UnstableApi::class)
class PlayerConnection(context: Context) {
    private val appContext = context.applicationContext
    private var exoPlayer: ExoPlayer? = null
    private var currentId: String? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()
    }

    /** Criado na primeira música e liberado em [stop]. */
    private val player: ExoPlayer
        get() = exoPlayer ?: ExoPlayer.Builder(appContext)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // pausa ao tirar o fone
            .build()
            .also {
                it.addListener(listener)
                exoPlayer = it
            }

    /**
     * Toca o instrumental pronto. Se estava tocando a versão "ao vivo" da mesma faixa, continua
     * do mesmo ponto e no mesmo estado (tocando/pausado).
     */
    fun play(track: TrackEntity) {
        if (currentId == track.videoId) return
        val path = track.instrumentalPath ?: return
        val continuing = currentId == liveMediaId(track.videoId)
        val start = if (continuing) player.currentPosition else 0L
        val playWhenReady = if (continuing) player.playWhenReady else true
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))), start)
        start(track.videoId, playWhenReady)
    }

    /** Toca o instrumental enquanto ele ainda é separado (WAV crescendo). */
    fun playLive(videoId: String, file: File, isGrowing: () -> Boolean) {
        if (currentId == videoId || currentId == liveMediaId(videoId)) return
        val source = ProgressiveMediaSource.Factory(DataSource.Factory { GrowingFileDataSource(file, isGrowing) })
            .createMediaSource(MediaItem.fromUri(Uri.fromFile(file)))
        player.setMediaSource(source)
        start(liveMediaId(videoId), playWhenReady = true)
    }

    private fun start(id: String, playWhenReady: Boolean) {
        currentId = id
        player.prepare()
        player.playWhenReady = playWhenReady
        publish()
    }

    fun positionMs(): Long = exoPlayer?.currentPosition ?: 0L

    fun togglePlay() {
        val p = exoPlayer ?: return
        if (p.isPlaying) {
            p.pause()
        } else {
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            p.play()
        }
    }

    fun seekTo(positionMs: Long) {
        exoPlayer?.seekTo(positionMs.coerceAtLeast(0))
    }

    fun seekBy(deltaMs: Long) {
        val p = exoPlayer ?: return
        seekTo(p.currentPosition + deltaMs)
    }

    /** Para a música e libera o player (ao sair do player da letra). */
    fun stop() {
        exoPlayer?.run {
            removeListener(listener)
            release()
        }
        exoPlayer = null
        currentId = null
        _state.value = PlaybackState()
    }

    /** Para se estiver tocando essa faixa (ex.: quando ela é apagada). */
    fun stopIf(videoId: String) {
        if (currentId == videoId || currentId == liveMediaId(videoId)) stop()
    }

    private fun publish() {
        val p = exoPlayer
        _state.value = PlaybackState(
            mediaId = currentId,
            isPlaying = p?.isPlaying == true,
            durationMs = p?.duration?.takeIf { it > 0 } ?: 0L,
        )
    }
}
