package com.screenlens.ai.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.screenlens.ai.ScreenLensApp
import com.screenlens.ai.domain.model.AnswerMode
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.OcrLanguage
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.model.ThemePreference
import com.screenlens.ai.service.LiveServiceState
import com.screenlens.ai.service.ServiceStateHolder
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val usage: DailyUsageStats = DailyUsageStats(dateKey = ""),
    val history: List<ScanHistoryItem> = emptyList(),
    val liveService: LiveServiceState = LiveServiceState()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ScreenLensApp
    private val repository = app.container.settingsRepository

    val uiState: StateFlow<MainUiState> = combine(
        repository.settingsFlow,
        repository.usageFlow,
        repository.historyFlow,
        ServiceStateHolder.state
    ) { settings, usage, history, live ->
        MainUiState(
            settings = settings,
            usage = usage,
            history = history,
            liveService = live
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    fun setPreferOcrFirst(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(preferOcrFirst = enabled) }
        }
    }

    fun setAutoVisionOnWeakOcr(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoVisionOnWeakOcr = enabled) }
        }
    }

    fun setForceVisionAlways(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(forceVisionAlways = enabled) }
        }
    }

    fun setAnswerMode(mode: AnswerMode) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(answerMode = mode) }
        }
    }

    fun setOcrLanguage(language: OcrLanguage) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(ocrLanguage = language) }
        }
    }

    fun setMinOcrChars(chars: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(minOcrCharsThreshold = chars.coerceIn(5, 200)) }
        }
    }

    fun setDuplicateSimilarity(threshold: Double) {
        viewModelScope.launch {
            repository.updateSettings {
                it.copy(duplicateSimilarityThreshold = threshold.coerceIn(0.60, 0.99))
            }
        }
    }

    fun setAutoScanEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoScanEnabled = enabled) }
        }
    }

    fun setAutoScanInterval(seconds: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoScanIntervalSeconds = seconds.coerceIn(2, 20)) }
        }
    }

    fun setJpegQuality(quality: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(jpegQuality = quality.coerceIn(65, 75)) }
        }
    }

    fun setVisionMaxDimension(px: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(visionMaxDimensionPx = px.coerceIn(960, 1080)) }
        }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(themePreference = theme) }
        }
    }

    fun setAutoFillMode(mode: AutoFillMode) {
        viewModelScope.launch {
            repository.updateSettings { current ->
                current.copy(
                    autoFillMode = mode,
                    fullAutomationEnabled = if (mode == AutoFillMode.DISABLED) false else current.fullAutomationEnabled
                )
            }
        }
    }

    fun setFullAutomationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { current ->
                current.copy(
                    fullAutomationEnabled = enabled,
                    autoScanEnabled = if (enabled) true else current.autoScanEnabled,
                    autoFillMode = if (enabled && current.autoFillMode == AutoFillMode.DISABLED) {
                        AutoFillMode.AUTO_SELECT
                    } else {
                        current.autoFillMode
                    }
                )
            }
        }
    }

    fun setFullAutomationAutoNext(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(fullAutomationAutoNext = enabled) }
        }
    }

    fun setFullAutomationDelayMs(delayMs: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(fullAutomationDelayMs = delayMs.coerceIn(250, 2000)) }
        }
    }

    fun setAutoFillMinConfidence(confidence: Float) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoFillMinConfidence = confidence.coerceIn(0.60f, 0.95f)) }
        }
    }

    fun setFastModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(fastModeEnabled = enabled) }
        }
    }

    fun saveModel(model: ModelConfig) {
        viewModelScope.launch {
            repository.saveModel(model)
            app.container.fallbackExecutor.clearCooldowns()
        }
    }

    fun addModelFromTemplate(template: ModelConfig) {
        saveModel(
            template.copy(
                id = "custom-${UUID.randomUUID().toString().take(8)}",
                enabled = true
            )
        )
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            repository.deleteModel(modelId)
        }
    }

    fun moveModel(modelId: String, direction: Int) {
        viewModelScope.launch {
            repository.moveModel(modelId, direction)
        }
    }

    fun toggleModelEnabled(modelId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.toggleModelEnabled(modelId, enabled)
        }
    }

    fun resetTodayUsage() {
        viewModelScope.launch {
            repository.resetTodayUsage()
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
        }
    }
}
