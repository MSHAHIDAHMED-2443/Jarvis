package com.shahid.jarvis.service

import com.shahid.jarvis.data.AssistantState
import com.shahid.jarvis.data.ChatTurn
import com.shahid.jarvis.data.JarvisUiState
import com.shahid.jarvis.data.PendingConfirmation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared singleton state bridging JarvisForegroundService, FloatingOverlayController, and Compose UI.
 */
object JarvisStateHolder {

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _uiState.update { it.copy(serviceRunning = running) }
    }

    fun setState(state: AssistantState, detail: String = "") {
        _uiState.update {
            it.copy(
                assistantState = state,
                statusDetail = detail,
                errorMessage = if (state == AssistantState.ERROR) detail else null
            )
        }
    }

    fun setWakeWordStatus(status: String) {
        _uiState.update { it.copy(wakeWordStatus = status) }
    }

    fun setTranscript(transcript: String) {
        _uiState.update { it.copy(lastTranscript = transcript) }
    }

    fun setReply(reply: String) {
        _uiState.update { it.copy(lastReply = reply) }
    }

    fun setPendingConfirmation(pending: PendingConfirmation?) {
        _uiState.update { it.copy(pendingConfirmation = pending) }
    }

    fun setHistory(turns: List<ChatTurn>) {
        _uiState.update { it.copy(history = turns) }
    }

    fun setError(message: String?) {
        _uiState.update {
            it.copy(
                assistantState = if (message != null) AssistantState.ERROR else it.assistantState,
                errorMessage = message,
                statusDetail = message ?: it.statusDetail
            )
        }
    }
}
