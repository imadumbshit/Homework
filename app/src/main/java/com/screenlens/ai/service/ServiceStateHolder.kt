package com.screenlens.ai.service

import com.screenlens.ai.domain.model.ExecutionPath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class LiveServiceState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isScanning: Boolean = false,
    val hasMediaProjection: Boolean = false,
    val lastPath: ExecutionPath? = null,
    val lastModelLabel: String? = null,
    val lastAnswer: String? = null,
    val lastStatusMessage: String = "Sẵn sàng khởi động trợ lý nổi"
)

/**
 * Cầu nối StateFlow giữa ScreenAssistantService và MainViewModel.
 */
object ServiceStateHolder {
    private val _state = MutableStateFlow(LiveServiceState())
    val state: StateFlow<LiveServiceState> = _state.asStateFlow()

    fun update(transform: (LiveServiceState) -> LiveServiceState) {
        _state.update(transform)
    }

    fun reset() {
        _state.value = LiveServiceState()
    }
}
