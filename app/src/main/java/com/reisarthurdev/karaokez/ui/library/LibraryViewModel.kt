package com.reisarthurdev.karaokez.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reisarthurdev.karaokez.AppContainer
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.db.TrackStatus
import com.reisarthurdev.karaokez.data.youtube.SongResult
import com.reisarthurdev.karaokez.separation.SeparationModel
import com.reisarthurdev.karaokez.work.ProcessingProgress
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryItem(
    val track: TrackEntity,
    /** Progresso do processamento, se estiver na fila/rodando. */
    val progress: ProcessingProgress?,
) {
    /** Ficou como "processando" mas não há trabalho ativo (app morto, cancelado...). */
    val isInterrupted: Boolean get() = track.status == TrackStatus.PROCESSING && progress == null
}

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    val items: StateFlow<List<LibraryItem>?> = combine(
        container.tracks.observeAll(),
        container.scheduler.observeProgress(),
    ) { tracks, progress ->
        tracks.map { LibraryItem(it, progress[it.videoId]) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val selectedModel: StateFlow<SeparationModel> = container.models.selected

    fun selectModel(model: SeparationModel) = container.models.select(model)

    fun isModelDownloaded(model: SeparationModel) = container.models.isDownloaded(model)

    fun retry(track: TrackEntity) = viewModelScope.launch {
        container.scheduler.enqueue(
            SongResult(track.videoId, track.title, track.artist, track.durationMs / 1000, track.thumbnailUrl),
        )
    }

    fun delete(track: TrackEntity) = viewModelScope.launch {
        container.scheduler.cancel(track.videoId)
        container.player.stopIf(track.videoId)
        container.tracks.delete(track.videoId)
    }
}
