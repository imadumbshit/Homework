package com.screenlens.ai.service

import com.screenlens.ai.domain.ai.ParsedAnswer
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
    val isAccessibilityConnected: Boolean = false,
    val isFullAutomationActive: Boolean = false,
    val lastPath: ExecutionPath? = null,
    val lastModelLabel: String? = null,
    val lastAnswer: String? = null,
    val lastParsedAnswer: ParsedAnswer? = null,
    val lastFillMessage: String? = null,
    val lastOcrMs: Long = 0L,
    val lastAiMs: Long = 0L,
    val lastStatusMessage: String = "Sẵn sàng khởi động trợ lý nổi"
)

/**
 * Cầu nối StateFlow giữa ScreenAssistantService, AnswerFillAccessibilityService và MainViewModel.
 */
object ServiceStateHolder {
    private val _state = MutableStateFlow(LiveServiceState())
    val state: StateFlow<LiveServiceState> = _state.asStateFlow()

    fun update(transform: (LiveServiceState) -> LiveServiceState) {
        _state.update(transform)
    }

    fun resetServiceKeepAccessibility() {
        _state.update { current ->
            LiveServiceState(isAccessibilityConnected = current.isAccessibilityConnected)
        }
    }

    fun reset() {
        resetServiceKeepAccessibility()
    }
}
