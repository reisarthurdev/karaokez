package com.reisarthurdev.karaokez.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.reisarthurdev.karaokez.AppContainer
import com.reisarthurdev.karaokez.data.db.TrackEntity
import com.reisarthurdev.karaokez.data.youtube.SearchMode
import com.reisarthurdev.karaokez.data.youtube.SongResult
import com.reisarthurdev.karaokez.player.PreviewPlayer
import com.reisarthurdev.karaokez.player.PreviewState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val mode: SearchMode = SearchMode.SONGS,
    val results: List<SongResult> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val searched: Boolean = false,
    internal val nextPage: Any? = null,
) {
    val canLoadMore: Boolean get() = nextPage != null && !loading && !loadingMore
}

private const val TYPING_DEBOUNCE_MS = 500L

class SearchViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    /** Músicas que já estão na biblioteca (para marcar nos resultados). */
    val library: StateFlow<Map<String, TrackEntity>> = container.tracks.observeAll()
        .map { tracks -> tracks.associateBy { it.videoId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private var searchJob: Job? = null

    private val preview = PreviewPlayer(container.context, container.youtube, viewModelScope)
    val previewState: StateFlow<PreviewState> = preview.state

    fun togglePreview(song: SongResult) = preview.toggle(song)
    fun stopPreview() = preview.stop()

    override fun onCleared() {
        preview.release()
    }

    private var debounceJob: Job? = null

    /** Busca sozinha quando a pessoa para de digitar (sem precisar apertar Enter). */
    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        debounceJob?.cancel()
        if (query.isBlank()) return
        debounceJob = viewModelScope.launch {
            delay(TYPING_DEBOUNCE_MS)
            search()
        }
    }

    fun onModeChange(mode: SearchMode) {
        _state.update { it.copy(mode = mode) }
        if (_state.value.searched) search()
    }

    /**
     * Cada busca nova (texto ou categoria) incrementa a geração; resultado de geração antiga é
     * descartado. Necessário porque a chamada ao YouTube é bloqueante e pode terminar depois
     * de ser cancelada.
     */
    private var generation = 0

    fun search() {
        debounceJob?.cancel() // Enter busca na hora; não precisa da busca automática depois
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        val gen = ++generation
        val mode = _state.value.mode
        _state.update { it.copy(loading = true, error = null, results = emptyList(), nextPage = null, searched = true) }
        searchJob = viewModelScope.launch {
            val result = runSearch { container.youtube.search(query, mode) }
            if (gen != generation) return@launch
            result
                .onSuccess { page -> _state.update { it.copy(results = page.items, nextPage = page.next, loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.message ?: "Falha na busca") } }
        }
    }

    fun loadMore() {
        val current = _state.value
        val page = current.nextPage ?: return
        if (!current.canLoadMore) return
        val gen = generation
        _state.update { it.copy(loadingMore = true) }
        searchJob = viewModelScope.launch {
            val result = runSearch { container.youtube.search(current.query.trim(), current.mode, page) }
            if (gen != generation) return@launch
            result
                .onSuccess { more ->
                    _state.update { s ->
                        val known = s.results.mapTo(HashSet()) { it.videoId }
                        s.copy(results = s.results + more.items.filter { it.videoId !in known }, nextPage = more.next, loadingMore = false)
                    }
                }
                .onFailure { _state.update { it.copy(loadingMore = false, nextPage = null) } }
        }
    }

    /** Como runCatching, mas deixa o cancelamento passar (ele não é um erro da busca). */
    private suspend fun <T> runSearch(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    fun createKaraoke(song: SongResult) = viewModelScope.launch {
        preview.stop()
        container.scheduler.enqueue(song)
    }
}
