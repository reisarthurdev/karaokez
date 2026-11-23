package com.reisarthurdev.karaokez.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class UpdateUiState(
    val checking: Boolean = false,
    val result: UpdateCheck? = null,
    /** 0..1 durante o download; null fora dele. */
    val downloadProgress: Float? = null,
    val downloaded: File? = null,
    val downloadError: String? = null,
    val hasToken: Boolean = false,
) {
    val available: AppUpdate? get() = (result as? UpdateCheck.Available)?.update
}

class UpdateViewModel(private val repository: UpdateRepository) : ViewModel() {
    private val _state = MutableStateFlow(UpdateUiState(hasToken = repository.token != null))
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    val currentVersion: Int get() = repository.currentVersion
    private var downloadJob: Job? = null

    init {
        check() // verificação silenciosa ao abrir o app
    }

    fun check() {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true, downloadError = null) }
        viewModelScope.launch {
            val result = repository.check()
            _state.update { it.copy(checking = false, result = result) }
        }
    }

    fun saveToken(token: String) {
        repository.token = token
        _state.update { it.copy(hasToken = repository.token != null) }
        check()
    }

    fun download() {
        val update = _state.value.available ?: return
        if (downloadJob?.isActive == true) return
        _state.update { it.copy(downloadProgress = 0f, downloadError = null, downloaded = null) }
        downloadJob = viewModelScope.launch {
            runCatching { repository.download(update) { p -> _state.update { it.copy(downloadProgress = p) } } }
                .onSuccess { file -> _state.update { it.copy(downloadProgress = null, downloaded = file) } }
                .onFailure { e -> _state.update { it.copy(downloadProgress = null, downloadError = e.message ?: "Falha no download") } }
        }
    }
}
