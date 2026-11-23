package com.reisarthurdev.karaokez.tools

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ToolsUiState(
    val checking: Boolean = false,
    val result: ToolsCheck? = null,
    /** 0..1 durante o download; null fora dele. */
    val installProgress: Float? = null,
    val installError: String? = null,
    /** Versão que acabou de ser instalada nesta tela. */
    val justInstalled: String? = null,
    val hasToken: Boolean = false,
) {
    val available: ToolUpdate? get() = (result as? ToolsCheck.Available)?.update
}

class ToolsViewModel(private val tools: ToolsManager) : ViewModel() {
    private val _state = MutableStateFlow(ToolsUiState(hasToken = tools.token != null))
    val state: StateFlow<ToolsUiState> = _state.asStateFlow()
    val installedVersion: StateFlow<String?> = tools.installedVersion

    private var installJob: Job? = null

    fun check() {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true, installError = null, justInstalled = null) }
        viewModelScope.launch {
            val result = tools.check()
            _state.update { it.copy(checking = false, result = result) }
        }
    }

    fun saveToken(token: String) {
        tools.token = token
        _state.update { it.copy(hasToken = tools.token != null) }
        check()
    }

    fun install() {
        val update = _state.value.available ?: return
        if (installJob?.isActive == true) return
        _state.update { it.copy(installProgress = 0f, installError = null) }
        installJob = viewModelScope.launch {
            runCatching { tools.install(update) { p -> _state.update { it.copy(installProgress = p) } } }
                .onSuccess {
                    _state.update {
                        it.copy(installProgress = null, result = ToolsCheck.UpToDate, justInstalled = update.version)
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(installProgress = null, installError = e.message ?: "Falha ao atualizar") }
                }
        }
    }
}
