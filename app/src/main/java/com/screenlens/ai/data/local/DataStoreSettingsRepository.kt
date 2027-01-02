package com.screenlens.ai.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.screenlens.ai.domain.model.AnswerMode
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.AutoFillMode
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.ai.domain.model.DefaultModelPresets
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.OcrLanguage
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.model.ThemePreference
import com.screenlens.ai.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val Context.screenLensDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "screenlens_preferences"
)

class DataStoreSettingsRepository(
    private val context: Context,
    private val gson: Gson = Gson()
) : SettingsRepository {

    private object Keys {
        val SETTINGS_SCHEMA_VERSION = intPreferencesKey("settings_schema_version")
        val PREFER_OCR_FIRST = booleanPreferencesKey("prefer_ocr_first")
        val AUTO_VISION_ON_WEAK_OCR = booleanPreferencesKey("auto_vision_on_weak_ocr")
        val FORCE_VISION_ALWAYS = booleanPreferencesKey("force_vision_always")
        val ANSWER_MODE = stringPreferencesKey("answer_mode")
        val OCR_LANGUAGE = stringPreferencesKey("ocr_language")
        val MIN_OCR_CHARS = intPreferencesKey("min_ocr_chars")
        val MIN_OCR_CONFIDENCE = floatPreferencesKey("min_ocr_confidence")
        val DUP_SIMILARITY_THRESHOLD = doublePreferencesKey("dup_similarity_threshold")
        val AUTO_SCAN_ENABLED = booleanPreferencesKey("auto_scan_enabled")
        val AUTO_SCAN_INTERVAL_SEC = intPreferencesKey("auto_scan_interval_sec")
        val THUMBNAIL_DIFF_THRESHOLD = doublePreferencesKey("thumbnail_diff_threshold")
        val JPEG_QUALITY = intPreferencesKey("jpeg_quality")
        val VISION_MAX_DIM = intPreferencesKey("vision_max_dim")
        val THEME_PREF = stringPreferencesKey("theme_pref")
        val AUTO_FILL_MODE = stringPreferencesKey("auto_fill_mode")
        val FULL_AUTOMATION_ENABLED = booleanPreferencesKey("full_automation_enabled")
        val FULL_AUTOMATION_AUTO_NEXT = booleanPreferencesKey("full_automation_auto_next")
        val FULL_AUTOMATION_DELAY_MS = intPreferencesKey("full_automation_delay_ms")
        val AUTO_FILL_MIN_CONFIDENCE = floatPreferencesKey("auto_fill_min_confidence")
        val FAST_MODE_ENABLED = booleanPreferencesKey("fast_mode_enabled")
        val MODELS_JSON = stringPreferencesKey("models_json")

        val USAGE_DATE = stringPreferencesKey("usage_date")
        val USAGE_OCR_TEXT = intPreferencesKey("usage_ocr_text")
        val USAGE_VISION = intPreferencesKey("usage_vision")
        val USAGE_BLOCKED_DUP = intPreferencesKey("usage_blocked_dup")
        val USAGE_FALLBACKS = intPreferencesKey("usage_fallbacks")

        val HISTORY_JSON = stringPreferencesKey("history_json")
    }

    private val modelsType = object : TypeToken<List<ModelConfig>>() {}.type
    private val historyType = object : TypeToken<List<ScanHistoryItem>>() {}.type

    override val settingsFlow: Flow<AppSettings> = context.screenLensDataStore.data.map { prefs ->
        parseSettings(prefs)
    }

    override val usageFlow: Flow<DailyUsageStats> = context.screenLensDataStore.data.map { prefs ->
        val today = currentDateKey()
        val settings = parseSettings(prefs)
        val quotaEstimate = computeQuotaEstimate(settings.models)
        val savedDate = prefs[Keys.USAGE_DATE]
        if (savedDate != today) {
            DailyUsageStats(
                dateKey = today,
                dailyTotalQuotaEstimate = quotaEstimate
            )
        } else {
            DailyUsageStats(
                dateKey = today,
                ocrTextCalls = prefs[Keys.USAGE_OCR_TEXT] ?: 0,
                visionCalls = prefs[Keys.USAGE_VISION] ?: 0,
                blockedDuplicateCalls = prefs[Keys.USAGE_BLOCKED_DUP] ?: 0,
                fallbackTriggers = prefs[Keys.USAGE_FALLBACKS] ?: 0,
                dailyTotalQuotaEstimate = quotaEstimate
            )
        }
    }

    override val historyFlow: Flow<List<ScanHistoryItem>> = context.screenLensDataStore.data.map { prefs ->
        val raw = prefs[Keys.HISTORY_JSON]
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                gson.fromJson<List<ScanHistoryItem>>(raw, historyType) ?: emptyList()
            }.getOrDefault(emptyList())
        }
    }

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.screenLensDataStore.edit { prefs ->
            val updated = transform(parseSettings(prefs))
            writeSettings(prefs, updated)
        }
    }

    override suspend fun saveModel(model: ModelConfig) {
        updateSettings { current ->
            val index = current.models.indexOfFirst { it.id == model.id }
            val updatedModels = if (index >= 0) {
                current.models.toMutableList().apply { set(index, model) }
            } else {
                current.models + model
            }
            current.copy(models = updatedModels)
        }
    }

    override suspend fun deleteModel(modelId: String) {
        updateSettings { current ->
            current.copy(models = current.models.filterNot { it.id == modelId })
        }
    }

    override suspend fun moveModel(modelId: String, direction: Int) {
        updateSettings { current ->
            val list = current.models.toMutableList()
            val idx = list.indexOfFirst { it.id == modelId }
            val target = idx + direction
            if (idx >= 0 && target in list.indices) {
                val item = list.removeAt(idx)
                list.add(target, item)
            }
            current.copy(models = list)
        }
    }

    override suspend fun toggleModelEnabled(modelId: String, enabled: Boolean) {
        updateSettings { current ->
            current.copy(
                models = current.models.map {
                    if (it.id == modelId) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    override suspend fun recordApiCall(path: ExecutionPath, fallbackTriggered: Boolean) {
        val today = currentDateKey()
        context.screenLensDataStore.edit { prefs ->
            ensureUsageDate(prefs, today)
            when (path) {
                ExecutionPath.OCR_TEXT -> {
                    prefs[Keys.USAGE_OCR_TEXT] = (prefs[Keys.USAGE_OCR_TEXT] ?: 0) + 1
                }
                ExecutionPath.VISION -> {
                    prefs[Keys.USAGE_VISION] = (prefs[Keys.USAGE_VISION] ?: 0) + 1
                }
                ExecutionPath.CACHE -> {
                    prefs[Keys.USAGE_BLOCKED_DUP] = (prefs[Keys.USAGE_BLOCKED_DUP] ?: 0) + 1
                }
            }
            if (fallbackTriggered) {
                prefs[Keys.USAGE_FALLBACKS] = (prefs[Keys.USAGE_FALLBACKS] ?: 0) + 1
            }
        }
    }

    override suspend fun recordBlockedDuplicate() {
        val today = currentDateKey()
        context.screenLensDataStore.edit { prefs ->
            ensureUsageDate(prefs, today)
            prefs[Keys.USAGE_BLOCKED_DUP] = (prefs[Keys.USAGE_BLOCKED_DUP] ?: 0) + 1
        }
    }

    override suspend fun resetTodayUsage() {
        val today = currentDateKey()
        context.screenLensDataStore.edit { prefs ->
            prefs[Keys.USAGE_DATE] = today
            prefs[Keys.USAGE_OCR_TEXT] = 0
            prefs[Keys.USAGE_VISION] = 0
            prefs[Keys.USAGE_BLOCKED_DUP] = 0
            prefs[Keys.USAGE_FALLBACKS] = 0
        }
    }

    override suspend fun addHistoryItem(item: ScanHistoryItem) {
        context.screenLensDataStore.edit { prefs ->
            val raw = prefs[Keys.HISTORY_JSON]
            val existing = if (raw.isNullOrBlank()) {
                emptyList()
            } else {
                runCatching {
                    gson.fromJson<List<ScanHistoryItem>>(raw, historyType) ?: emptyList()
                }.getOrDefault(emptyList())
            }
            val updated = (listOf(item) + existing).take(MAX_HISTORY_ITEMS)
            prefs[Keys.HISTORY_JSON] = gson.toJson(updated)
        }
    }

    override suspend fun clearHistory() {
        context.screenLensDataStore.edit { prefs ->
            prefs.remove(Keys.HISTORY_JSON)
        }
    }

    private fun parseSettings(prefs: Preferences): AppSettings {
        val modelsRaw = prefs[Keys.MODELS_JSON]
        val models = if (modelsRaw.isNullOrBlank()) {
            DefaultModelPresets.initialRegistry()
        } else {
            runCatching {
                gson.fromJson<List<ModelConfig>>(modelsRaw, modelsType)
                    ?.takeIf { it.isNotEmpty() }
                    ?: DefaultModelPresets.initialRegistry()
            }.getOrDefault(DefaultModelPresets.initialRegistry())
        }

        val answerMode = prefs[Keys.ANSWER_MODE]
            ?.let { runCatching { AnswerMode.valueOf(it) }.getOrNull() }
            ?: AnswerMode.ANSWER_WITH_EXPLANATION

        val ocrLanguage = prefs[Keys.OCR_LANGUAGE]
            ?.let { runCatching { OcrLanguage.valueOf(it) }.getOrNull() }
            ?: OcrLanguage.LATIN_VI

        val themePref = prefs[Keys.THEME_PREF]
            ?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
            ?: ThemePreference.SYSTEM

        val autoFillMode = prefs[Keys.AUTO_FILL_MODE]
            ?.let { runCatching { AutoFillMode.valueOf(it) }.getOrNull() }
            ?: AutoFillMode.MANUAL_CONFIRM

        val savedSchema = prefs[Keys.SETTINGS_SCHEMA_VERSION] ?: 1
        val migratedSchema = savedSchema.coerceAtLeast(AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION)

        return AppSettings(
            settingsSchemaVersion = migratedSchema,
            preferOcrFirst = prefs[Keys.PREFER_OCR_FIRST] ?: true,
            autoVisionOnWeakOcr = prefs[Keys.AUTO_VISION_ON_WEAK_OCR] ?: true,
            forceVisionAlways = prefs[Keys.FORCE_VISION_ALWAYS] ?: false,
            answerMode = answerMode,
            ocrLanguage = ocrLanguage,
            minOcrCharsThreshold = (prefs[Keys.MIN_OCR_CHARS] ?: 25).coerceIn(5, 300),
            minOcrConfidence = (prefs[Keys.MIN_OCR_CONFIDENCE] ?: 0.45f).coerceIn(0.1f, 0.95f),
            duplicateSimilarityThreshold = (prefs[Keys.DUP_SIMILARITY_THRESHOLD] ?: 0.90)
                .coerceIn(0.5, 0.99),
            autoScanEnabled = prefs[Keys.AUTO_SCAN_ENABLED] ?: false,
            autoScanIntervalSeconds = (prefs[Keys.AUTO_SCAN_INTERVAL_SEC] ?: 4).coerceIn(2, 30),
            thumbnailDiffThreshold = (prefs[Keys.THUMBNAIL_DIFF_THRESHOLD] ?: 0.04)
                .coerceIn(0.01, 0.30),
            jpegQuality = (prefs[Keys.JPEG_QUALITY] ?: 72).coerceIn(65, 75),
            visionMaxDimensionPx = (prefs[Keys.VISION_MAX_DIM] ?: 1024).coerceIn(960, 1080),
            themePreference = themePref,
            autoFillMode = autoFillMode,
            fullAutomationEnabled = prefs[Keys.FULL_AUTOMATION_ENABLED] ?: false,
            fullAutomationAutoNext = prefs[Keys.FULL_AUTOMATION_AUTO_NEXT] ?: false,
            fullAutomationDelayMs = (prefs[Keys.FULL_AUTOMATION_DELAY_MS] ?: 550).coerceIn(250, 2000),
            autoFillMinConfidence = (prefs[Keys.AUTO_FILL_MIN_CONFIDENCE] ?: 0.75f).coerceIn(0.60f, 0.95f),
            fastModeEnabled = prefs[Keys.FAST_MODE_ENABLED] ?: true,
            models = models
        )
    }

    private fun writeSettings(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        settings: AppSettings
    ) {
        prefs[Keys.SETTINGS_SCHEMA_VERSION] = AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION
        prefs[Keys.PREFER_OCR_FIRST] = settings.preferOcrFirst
        prefs[Keys.AUTO_VISION_ON_WEAK_OCR] = settings.autoVisionOnWeakOcr
        prefs[Keys.FORCE_VISION_ALWAYS] = settings.forceVisionAlways
        prefs[Keys.ANSWER_MODE] = settings.answerMode.name
        prefs[Keys.OCR_LANGUAGE] = settings.ocrLanguage.name
        prefs[Keys.MIN_OCR_CHARS] = settings.minOcrCharsThreshold
        prefs[Keys.MIN_OCR_CONFIDENCE] = settings.minOcrConfidence
        prefs[Keys.DUP_SIMILARITY_THRESHOLD] = settings.duplicateSimilarityThreshold
        prefs[Keys.AUTO_SCAN_ENABLED] = settings.autoScanEnabled
        prefs[Keys.AUTO_SCAN_INTERVAL_SEC] = settings.autoScanIntervalSeconds
        prefs[Keys.THUMBNAIL_DIFF_THRESHOLD] = settings.thumbnailDiffThreshold
        prefs[Keys.JPEG_QUALITY] = settings.jpegQuality
        prefs[Keys.VISION_MAX_DIM] = settings.visionMaxDimensionPx
        prefs[Keys.THEME_PREF] = settings.themePreference.name
        prefs[Keys.AUTO_FILL_MODE] = settings.autoFillMode.name
        prefs[Keys.FULL_AUTOMATION_ENABLED] = settings.fullAutomationEnabled
        prefs[Keys.FULL_AUTOMATION_AUTO_NEXT] = settings.fullAutomationAutoNext
        prefs[Keys.FULL_AUTOMATION_DELAY_MS] = settings.fullAutomationDelayMs
        prefs[Keys.AUTO_FILL_MIN_CONFIDENCE] = settings.autoFillMinConfidence
        prefs[Keys.FAST_MODE_ENABLED] = settings.fastModeEnabled
        prefs[Keys.MODELS_JSON] = gson.toJson(settings.models)
    }

    private fun ensureUsageDate(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        today: String
    ) {
        if (prefs[Keys.USAGE_DATE] != today) {
            prefs[Keys.USAGE_DATE] = today
            prefs[Keys.USAGE_OCR_TEXT] = 0
            prefs[Keys.USAGE_VISION] = 0
            prefs[Keys.USAGE_BLOCKED_DUP] = 0
            prefs[Keys.USAGE_FALLBACKS] = 0
        }
    }

    private fun computeQuotaEstimate(models: List<ModelConfig>): Int {
        val withKeys = models.filter { it.enabled && it.apiKey.isNotBlank() }
        val target = withKeys.ifEmpty { models.filter { it.enabled } }
        val total = target.sumOf { it.dailyQuotaLimit.coerceAtLeast(1) }
        return if (total > 0) total else 500
    }

    private fun currentDateKey(): String = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)

    companion object {
        private const val MAX_HISTORY_ITEMS = 50
    }
}
