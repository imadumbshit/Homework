package com.screenlens.desktop.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.screenlens.ai.domain.model.AppSettings
import com.screenlens.ai.domain.model.DailyUsageStats
import com.screenlens.ai.domain.model.DefaultModelPresets
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.ScanHistoryItem
import com.screenlens.ai.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class DesktopPreferences(
    val selectedScreenIndex: Int = 0,
    val tesseractPath: String = "",
    val enableGlobalHotkeys: Boolean = true,
    val minimizeToTrayOnClose: Boolean = true,
    val bubbleVisibleOnLaunch: Boolean = false,
    val bubbleX: Int? = null,
    val bubbleY: Int? = null,
    val hideBubbleDuringCapture: Boolean = true
)

private data class DesktopStorageSnapshot(
    val settings: AppSettings = AppSettings(),
    val desktopPrefs: DesktopPreferences = DesktopPreferences(),
    val usageDate: String = currentDateKey(),
    val ocrTextCalls: Int = 0,
    val visionCalls: Int = 0,
    val blockedDuplicateCalls: Int = 0,
    val fallbackTriggers: Int = 0,
    val history: List<ScanHistoryItem> = emptyList()
)

private fun currentDateKey(): String =
    LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)

/**
 * Lưu trữ cấu hình, API Key, quota trong ngày và lịch sử quét cục bộ dạng JSON trên PC:
 * - Windows: %APPDATA%\ScreenLensAI\config.json
 * - macOS:   ~/Library/Application Support/ScreenLensAI/config.json
 * - Linux:   $XDG_CONFIG_HOME/screenlens-ai/config.json (mặc định ~/.config/screenlens-ai/config.json)
 */
class DesktopSettingsRepository(
    private val storageFile: File = defaultStorageFile(),
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create(),
    private val dateProvider: () -> String = ::currentDateKey
) : SettingsRepository {

    private val mutex = Mutex()
    private val snapshotFlow = MutableStateFlow(loadFromDisk())

    override val settingsFlow: Flow<AppSettings> = snapshotFlow.map { it.settings }

    val desktopPrefsFlow: Flow<DesktopPreferences> = snapshotFlow.map { it.desktopPrefs }

    override val usageFlow: Flow<DailyUsageStats> = snapshotFlow.map { snap ->
        val today = dateProvider()
        val quotaEstimate = computeQuotaEstimate(snap.settings.models)
        if (snap.usageDate != today) {
            DailyUsageStats(dateKey = today, dailyTotalQuotaEstimate = quotaEstimate)
        } else {
            DailyUsageStats(
                dateKey = today,
                ocrTextCalls = snap.ocrTextCalls,
                visionCalls = snap.visionCalls,
                blockedDuplicateCalls = snap.blockedDuplicateCalls,
                fallbackTriggers = snap.fallbackTriggers,
                dailyTotalQuotaEstimate = quotaEstimate
            )
        }
    }

    override val historyFlow: Flow<List<ScanHistoryItem>> = snapshotFlow.map { it.history }

    val currentSnapshot: AppSettings
        get() = snapshotFlow.value.settings

    val currentDesktopPrefs: DesktopPreferences
        get() = snapshotFlow.value.desktopPrefs

    override suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        mutate { snap -> snap.copy(settings = transform(snap.settings)) }
    }

    suspend fun updateDesktopPrefs(transform: (DesktopPreferences) -> DesktopPreferences) {
        mutate { snap -> snap.copy(desktopPrefs = transform(snap.desktopPrefs)) }
    }

    override suspend fun saveModel(model: ModelConfig) {
        updateSettings { settings ->
            val current = settings.models.toMutableList()
            val idx = current.indexOfFirst { it.id == model.id }
            if (idx >= 0) {
                current[idx] = model
            } else {
                current.add(model)
            }
            settings.copy(models = current)
        }
    }

    override suspend fun deleteModel(modelId: String) {
        updateSettings { settings ->
            settings.copy(models = settings.models.filterNot { it.id == modelId })
        }
    }

    override suspend fun moveModel(modelId: String, direction: Int) {
        updateSettings { settings ->
            val list = settings.models.toMutableList()
            val idx = list.indexOfFirst { it.id == modelId }
            if (idx < 0) return@updateSettings settings
            val target = (idx + direction).coerceIn(0, list.lastIndex)
            if (target == idx) return@updateSettings settings
            val item = list.removeAt(idx)
            list.add(target, item)
            settings.copy(models = list)
        }
    }

    override suspend fun toggleModelEnabled(modelId: String, enabled: Boolean) {
        updateSettings { settings ->
            settings.copy(
                models = settings.models.map {
                    if (it.id == modelId) it.copy(enabled = enabled) else it
                }
            )
        }
    }

    override suspend fun recordApiCall(path: ExecutionPath, fallbackTriggered: Boolean) {
        mutate { snap ->
            val today = dateProvider()
            val base = if (snap.usageDate != today) {
                snap.copy(
                    usageDate = today,
                    ocrTextCalls = 0,
                    visionCalls = 0,
                    blockedDuplicateCalls = 0,
                    fallbackTriggers = 0
                )
            } else {
                snap
            }
            val incremented = when (path) {
                ExecutionPath.OCR_TEXT -> base.copy(ocrTextCalls = base.ocrTextCalls + 1)
                ExecutionPath.VISION -> base.copy(visionCalls = base.visionCalls + 1)
                ExecutionPath.CACHE -> base.copy(blockedDuplicateCalls = base.blockedDuplicateCalls + 1)
            }
            if (fallbackTriggered) {
                incremented.copy(fallbackTriggers = incremented.fallbackTriggers + 1)
            } else {
                incremented
            }
        }
    }

    override suspend fun recordBlockedDuplicate() {
        mutate { snap ->
            val today = dateProvider()
            val base = if (snap.usageDate != today) {
                snap.copy(
                    usageDate = today,
                    ocrTextCalls = 0,
                    visionCalls = 0,
                    blockedDuplicateCalls = 0,
                    fallbackTriggers = 0
                )
            } else {
                snap
            }
            base.copy(blockedDuplicateCalls = base.blockedDuplicateCalls + 1)
        }
    }

    override suspend fun resetTodayUsage() {
        mutate { snap ->
            snap.copy(
                usageDate = dateProvider(),
                ocrTextCalls = 0,
                visionCalls = 0,
                blockedDuplicateCalls = 0,
                fallbackTriggers = 0
            )
        }
    }

    override suspend fun addHistoryItem(item: ScanHistoryItem) {
        mutate { snap ->
            val updated = (listOf(item) + snap.history).take(MAX_HISTORY_ITEMS)
            snap.copy(history = updated)
        }
    }

    override suspend fun clearHistory() {
        mutate { snap -> snap.copy(history = emptyList()) }
    }

    private suspend fun mutate(transform: (DesktopStorageSnapshot) -> DesktopStorageSnapshot) {
        mutex.withLock {
            val next = transform(snapshotFlow.value)
            snapshotFlow.value = next
            saveToDisk(next)
        }
    }

    private fun loadFromDisk(): DesktopStorageSnapshot {
        if (!storageFile.exists()) {
            return DesktopStorageSnapshot(usageDate = dateProvider())
        }
        return runCatching {
            val raw = storageFile.readText(Charsets.UTF_8)
            val loaded = gson.fromJson(raw, DesktopStorageSnapshot::class.java)
                ?: return DesktopStorageSnapshot(usageDate = dateProvider())
            // Guard against null/zero fields when Gson deserializes older v1 JSON schemas
            val rawSettings = loaded.settings ?: AppSettings()
            val safeModels = rawSettings.models.ifEmpty { DefaultModelPresets.initialRegistry() }
            @Suppress("USELESS_ELVIS")
            val safeAutoFillMode = rawSettings.autoFillMode ?: com.screenlens.ai.domain.model.AutoFillMode.MANUAL_CONFIRM
            @Suppress("USELESS_ELVIS")
            val safeAnswerMode = rawSettings.answerMode ?: com.screenlens.ai.domain.model.AnswerMode.ANSWER_WITH_EXPLANATION
            @Suppress("USELESS_ELVIS")
            val safeOcrLang = rawSettings.ocrLanguage ?: com.screenlens.ai.domain.model.OcrLanguage.LATIN_VI
            @Suppress("USELESS_ELVIS")
            val safeTheme = rawSettings.themePreference ?: com.screenlens.ai.domain.model.ThemePreference.SYSTEM
            val isLegacyV1 = rawSettings.settingsSchemaVersion < AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION

            val safeSettings = rawSettings.copy(
                settingsSchemaVersion = AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION,
                answerMode = safeAnswerMode,
                ocrLanguage = safeOcrLang,
                themePreference = safeTheme,
                autoFillMode = safeAutoFillMode,
                fullAutomationDelayMs = if (isLegacyV1 && rawSettings.fullAutomationDelayMs == 0) {
                    550
                } else {
                    rawSettings.fullAutomationDelayMs.coerceIn(250, 2000)
                },
                autoFillMinConfidence = if (isLegacyV1 && rawSettings.autoFillMinConfidence <= 0f) {
                    0.75f
                } else {
                    rawSettings.autoFillMinConfidence.coerceIn(0.60f, 0.95f)
                },
                fastModeEnabled = if (isLegacyV1) true else rawSettings.fastModeEnabled,
                models = safeModels,
                minOcrCharsThreshold = rawSettings.minOcrCharsThreshold.coerceIn(5, 200),
                minOcrConfidence = rawSettings.minOcrConfidence.coerceIn(0.1f, 0.95f),
                duplicateSimilarityThreshold = rawSettings.duplicateSimilarityThreshold.coerceIn(0.6, 0.99),
                autoScanIntervalSeconds = rawSettings.autoScanIntervalSeconds.coerceIn(2, 30),
                jpegQuality = rawSettings.jpegQuality.coerceIn(30, 95),
                visionMaxDimensionPx = rawSettings.visionMaxDimensionPx.coerceIn(480, 1920)
            )
            loaded.copy(
                settings = safeSettings,
                desktopPrefs = loaded.desktopPrefs ?: DesktopPreferences(),
                usageDate = loaded.usageDate ?: dateProvider(),
                history = loaded.history ?: emptyList()
            )
        }.getOrElse {
            DesktopStorageSnapshot(usageDate = dateProvider())
        }
    }

    private fun saveToDisk(snapshot: DesktopStorageSnapshot) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val tmpFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmpFile.writeText(gson.toJson(snapshot), Charsets.UTF_8)
            try {
                Files.move(
                    tmpFile.toPath(),
                    storageFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmpFile.toPath(),
                    storageFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        }
    }

    private fun computeQuotaEstimate(models: List<ModelConfig>): Int {
        val activeWithKey = models.filter { it.enabled && it.apiKey.isNotBlank() }
        val pool = activeWithKey.ifEmpty { models.filter { it.enabled } }
        return pool.sumOf { it.dailyQuotaLimit.coerceAtLeast(1) }.coerceAtLeast(100)
    }

    companion object {
        private const val MAX_HISTORY_ITEMS = 200

        fun defaultStorageFile(): File {
            val os = System.getProperty("os.name").lowercase()
            val userHome = System.getProperty("user.home")
            val dir = when {
                os.contains("win") -> {
                    val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                        ?: "$userHome\\AppData\\Roaming"
                    File(appData, "ScreenLensAI")
                }
                os.contains("mac") -> File(userHome, "Library/Application Support/ScreenLensAI")
                else -> {
                    val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                        ?: "$userHome/.config"
                    File(xdg, "screenlens-ai")
                }
            }
            return File(dir, "config.json")
        }
    }
}
