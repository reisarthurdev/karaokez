package com.reisarthurdev.karaokez.ui.player

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import com.reisarthurdev.karaokez.AppContainer
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.db.TrackStatus
import com.reisarthurdev.karaokez.data.lyrics.LrcLibTrack
import com.reisarthurdev.karaokez.data.lyrics.LrcParser
import com.reisarthurdev.karaokez.data.lyrics.LyricLine
import com.reisarthurdev.karaokez.data.lyrics.LyricsRepository.Companion.toFetched
import com.reisarthurdev.karaokez.data.lyrics.TitleCleaner
import com.reisarthurdev.karaokez.player.PlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.reisarthurdev.karaokez.player.liveMediaId
import com.reisarthurdev.karaokez.work.ProcessingProgress
import kotlinx.coroutines.withContext

data class LyricsContent(val lines: List<LyricLine>, val synced: Boolean)

data class BackgroundColors(val top: Color, val bottom: Color)

sealed interface LyricsSearchState {
    data object Idle : LyricsSearchState
    data object Loading : LyricsSearchState
    data class Results(val items: List<LrcLibTrack>) : LyricsSearchState
    data class Error(val message: String) : LyricsSearchState
}

private const val SEEK_STEP_MS = 5_000L
private const val RESTART_LINE_AFTER_MS = 2_000L
private const val LIVE_POLL_MS = 500L

class PlayerViewModel(private val container: AppContainer, private val videoId: String) : ViewModel() {
    val track: StateFlow<TrackEntity?> = container.tracks.observe(videoId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val lyrics: StateFlow<LyricsContent?> = track
        .filterNotNull()
        .map { Triple(it.lyrics, it.lyricsSynced, it.durationMs) }
        .distinctUntilChanged()
        .map { (text, synced, duration) ->
            when {
                text.isNullOrBlank() -> LyricsContent(emptyList(), synced = false)
                synced -> LyricsContent(LrcParser.parse(text, duration), synced = true)
                else -> LyricsContent(LrcParser.plain(text), synced = false)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val playback: StateFlow<PlaybackState> = container.player.state

    private val _colors = MutableStateFlow<BackgroundColors?>(null)
    val colors: StateFlow<BackgroundColors?> = _colors.asStateFlow()

    private val _lyricsSearch = MutableStateFlow<LyricsSearchState>(LyricsSearchState.Idle)
    val lyricsSearch: StateFlow<LyricsSearchState> = _lyricsSearch.asStateFlow()

    /** Progresso da separação, enquanto a faixa ainda está sendo processada. */
    val processing: StateFlow<ProcessingProgress?> = container.scheduler.observeProgress()
        .map { it[videoId] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** true enquanto toca o instrumental "ao vivo" (a separação ainda não terminou). */
    val playingLive: StateFlow<Boolean> = container.player.state
        .map { it.mediaId == liveMediaId(videoId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        // Reage ao estado da faixa: pronta → instrumental final; processando → instrumental "ao
        // vivo" assim que a separação começar (toca o que já foi separado e espera o resto).
        viewModelScope.launch {
            track.filterNotNull()
                .distinctUntilChanged { a, b -> a.status == b.status && a.thumbnailPath == b.thumbnailPath }
                .collectLatest { current ->
                    if (_colors.value == null) _colors.value = extractColors(current.thumbnailPath)
                    when (current.status) {
                        TrackStatus.READY -> container.player.play(current)
                        TrackStatus.PROCESSING -> {
                            while (!container.live.isActive(videoId)) delay(LIVE_POLL_MS)
                            container.player.playLive(videoId, container.live.file(videoId)) {
                                container.live.isActive(videoId)
                            }
                        }
                        TrackStatus.FAILED -> Unit
                    }
                }
        }
    }

    /** Sair do player da letra para a música (girar a tela não passa por aqui). */
    override fun onCleared() {
        container.player.stopIf(videoId)
    }

    fun positionMs(): Long = container.player.positionMs()
    fun togglePlay() = container.player.togglePlay()
    fun seekTo(ms: Long) = container.player.seekTo(ms)
    fun seekBy(deltaMs: Long) = container.player.seekBy(deltaMs)

    /**
     * Botões anterior/próximo: pulam de linha em linha da letra sincronizada (útil para ensaiar
     * um trecho). "Anterior" depois de 2 s dentro da linha volta ao começo dela, como num player
     * de música. Sem letra sincronizada, voltam/avançam 5 s.
     */
    fun previousLine() = jumpLine(forward = false)
    fun nextLine() = jumpLine(forward = true)

    private fun jumpLine(forward: Boolean) {
        val offset = track.value?.lyricsOffsetMs ?: 0L
        val starts = lyrics.value?.takeIf { it.synced }?.lines?.map { it.startMs }?.filter { it >= 0 }.orEmpty()
        if (starts.isEmpty()) {
            seekBy(if (forward) SEEK_STEP_MS else -SEEK_STEP_MS)
            return
        }
        val position = positionMs() - offset
        val current = starts.indexOfLast { it <= position }
        val target = if (forward) {
            starts.getOrNull(current + 1) ?: return
        } else if (current >= 0 && position - starts[current] > RESTART_LINE_AFTER_MS) {
            starts[current]
        } else {
            starts.getOrNull(current - 1) ?: 0L
        }
        seekTo(target + offset)
    }

    fun adjustOffset(deltaMs: Long) = viewModelScope.launch {
        val current = track.value?.lyricsOffsetMs ?: 0L
        container.tracks.setLyricsOffset(videoId, if (deltaMs == 0L) 0L else current + deltaMs)
    }

    fun defaultLyricsQuery(): String = track.value?.let {
        "${TitleCleaner.cleanArtist(it.artist)} ${TitleCleaner.cleanTitle(it.title)}".trim()
    }.orEmpty()

    fun searchLyrics(query: String) {
        if (query.isBlank()) return
        _lyricsSearch.value = LyricsSearchState.Loading
        viewModelScope.launch {
            _lyricsSearch.value = runCatching { container.lyrics.searchManual(query) }
                .fold(
                    onSuccess = { LyricsSearchState.Results(it) },
                    onFailure = { LyricsSearchState.Error(it.message ?: "Falha na busca") },
                )
        }
    }

    fun applyLyrics(result: LrcLibTrack) = viewModelScope.launch {
        val fetched = result.toFetched() ?: return@launch
        container.tracks.setLyrics(videoId, fetched.text, fetched.synced)
        _lyricsSearch.value = LyricsSearchState.Idle
    }

    fun resetLyricsSearch() {
        _lyricsSearch.value = LyricsSearchState.Idle
    }

    /** Cores do fundo tiradas da capa (como o Metrolist faz com a arte do álbum). */
    private suspend fun extractColors(path: String?): BackgroundColors? = withContext(Dispatchers.Default) {
        path ?: return@withContext null
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 4 })
            ?: return@withContext null
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val fallback = 0xFF202020.toInt()
        val top = palette.getVibrantColor(palette.getDominantColor(fallback))
        val bottom = palette.getDarkMutedColor(palette.getDarkVibrantColor(fallback))
        BackgroundColors(Color(top), Color(bottom))
    }
}
