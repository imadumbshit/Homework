package com.screenlens.ai.domain.repository

import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.ScanHistoryItem
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settingsFlow: Flow<AppSettings>
    val usageFlow: Flow<DailyUsageStats>
    val historyFlow: Flow<List<ScanHistoryItem>>

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings)
    suspend fun saveModel(model: ModelConfig)
    suspend fun deleteModel(modelId: String)
    suspend fun moveModel(modelId: String, direction: Int)
    suspend fun toggleModelEnabled(modelId: String, enabled: Boolean)

    suspend fun recordApiCall(path: ExecutionPath, fallbackTriggered: Boolean)
    suspend fun recordBlockedDuplicate()
    suspend fun resetTodayUsage()

    suspend fun addHistoryItem(item: ScanHistoryItem)
    suspend fun clearHistory()
}
