package com.reisarthurdev.karaokez.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.reisarthurdev.karaokez.data.youtube.SongResult
import com.reisarthurdev.karaokez.data.youtube.YouTubeRepository
import com.reisarthurdev.karaokez.data.youtube.YouTubeStreams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

data class PreviewState(
    val videoId: String? = null,
    val loading: Boolean = false,
    val playing: Boolean = false,
    /** 0..1 dentro dos 15 s da prévia. */
    val progress: Float = 0f,
    val error: String? = null,
)

/**
 * Prévia de 15 s de um resultado da busca, tocada direto do YouTube (streaming, sem baixar a
 * música toda). Começa por volta de 1/3 da música, onde geralmente já tem voz/refrão.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PreviewPlayer(
    context: Context,
    private val youtube: YouTubeRepository,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var progressJob: Job? = null
    private var clipStartMs = 0L

    private var exoPlayer: ExoPlayer? = null

    /** Criado só na primeira prévia (abrir a busca não deve alocar um player). */
    private val player: ExoPlayer
        get() = exoPlayer ?: buildPlayer().also { exoPlayer = it }

    private fun buildPlayer(): ExoPlayer {
        // Mesmo formato de pedido do download (POST, rn, User-Agent do visionOS, header Range).
        val requestNumber = AtomicInteger(0)
        val dataSource = ResolvingDataSource.Factory(DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)) { spec ->
            val url = spec.uri.toString()
            spec.buildUpon()
                .setUri(YouTubeStreams.withRequestNumber(url, requestNumber.getAndIncrement()))
                .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                .setHttpBody(YouTubeStreams.POST_BODY)
                .setHttpRequestHeaders(spec.httpRequestHeaders + YouTubeStreams.headers(youtube.userAgentFor(url)))
                .build()
        }
        return ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true, // pausa o karaokê que estiver tocando
            )
            .build()
            .apply { addListener(listener) }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(playing = isPlaying, loading = if (isPlaying) false else it.loading) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) stop()
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(loading = false, playing = false, error = "Não deu pra tocar a prévia") }
        }
    }

    /** Toca a prévia da música, ou para se ela já estiver tocando. */
    fun toggle(song: SongResult) {
        if (_state.value.videoId == song.videoId) {
            stop()
            return
        }
        stop()
        _state.value = PreviewState(videoId = song.videoId, loading = true)
        loadJob = scope.launch {
            val stream = runCatching { youtube.audioStreams(song.videoId).first() }.getOrElse {
                _state.update { s -> s.copy(loading = false, error = "Não deu pra carregar a prévia") }
                return@launch
            }
            val durationMs = song.durationSec * 1000
            clipStartMs = if (durationMs > MIN_DURATION_FOR_OFFSET_MS) durationMs / 3 else 0L
            val item = MediaItem.Builder()
                .setUri(stream.url)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clipStartMs)
                        .setEndPositionMs(clipStartMs + PREVIEW_MS)
                        .build(),
                )
                .build()
            player.setMediaItem(item)
            player.prepare()
            player.play()
            trackProgress()
        }
    }

    fun stop() {
        loadJob?.cancel()
        progressJob?.cancel()
        exoPlayer?.run {
            stop()
            clearMediaItems()
        }
        _state.value = PreviewState()
    }

    fun release() {
        stop()
        exoPlayer?.release()
        exoPlayer = null
    }

    private fun trackProgress() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                // Com clipping, a posição já começa em 0 no início do trecho.
                val progress = (player.currentPosition.toFloat() / PREVIEW_MS).coerceIn(0f, 1f)
                _state.update { it.copy(progress = progress) }
                delay(100)
            }
        }
    }

    private companion object {
        const val PREVIEW_MS = 15_000L
        const val MIN_DURATION_FOR_OFFSET_MS = 45_000L
    }
}
