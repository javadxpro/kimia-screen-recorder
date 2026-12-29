package com.kimia.recorder.core.service

import com.kimia.recorder.core.model.RecorderUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Process-wide observable recorder state. The service writes; the UI
 * (Compose screens, overlay) collects. A plain StateFlow singleton is enough
 * here - recording state has exactly one writer (the service) and reads from
 * the UI must never block the recording pipeline.
 */
object RecordingStateBus {

    private val _state = MutableStateFlow(RecorderUiState())
    val state: StateFlow<RecorderUiState> = _state.asStateFlow()

    fun update(transform: (RecorderUiState) -> RecorderUiState) {
        _state.update(transform)
    }

    fun setState(newState: RecorderUiState) {
        _state.value = newState
    }

    fun log(message: String) {
        update { it.copy(logs = (it.logs + message).takeLast(MAX_LOG_LINES)) }
    }

    private const val MAX_LOG_LINES = 50
}
