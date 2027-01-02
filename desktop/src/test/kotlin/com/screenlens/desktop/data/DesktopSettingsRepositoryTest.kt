package com.screenlens.desktop.data

import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.ExecutionPath
import com.screenlens.ai.domain.model.ModelConfig
import com.screenlens.ai.domain.model.ScanHistoryItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopSettingsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun persistsModelsAndDesktopPrefsAcrossReload() = runTest {
        val file = tempFolder.newFile("config.json").apply { delete() }
        val repo1 = DesktopSettingsRepository(storageFile = file, dateProvider = { "2026-12-31" })

        val custom = ModelConfig(
            id = "custom-1",
            label = "My PC Model",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1/",
            modelId = "openrouter/free",
            apiKey = "sk-test-key",
            supportsVision = true
        )
        repo1.saveModel(custom)
        repo1.moveModel("custom-1", -1)
        repo1.updateDesktopPrefs {
            it.copy(
                selectedScreenIndex = 1,
                tesseractPath = "/usr/bin/tesseract",
                bubbleX = 240,
                bubbleY = 180
            )
        }

        // Reload fresh repository pointing at the same JSON file
        val repo2 = DesktopSettingsRepository(storageFile = file, dateProvider = { "2026-12-31" })
        val settings = repo2.settingsFlow.first()
        val prefs = repo2.desktopPrefsFlow.first()

        assertTrue(settings.models.any { it.id == "custom-1" && it.apiKey == "sk-test-key" })
        assertEquals(1, prefs.selectedScreenIndex)
        assertEquals("/usr/bin/tesseract", prefs.tesseractPath)
        assertEquals(240, prefs.bubbleX)
        assertEquals(180, prefs.bubbleY)
    }

    @Test
    fun tracksUsageAndResetsWhenDateChanges() = runTest {
        val file = tempFolder.newFile("usage.json").apply { delete() }
        var today = "2026-12-31"
        val repo = DesktopSettingsRepository(storageFile = file, dateProvider = { today })

        repo.recordApiCall(ExecutionPath.OCR_TEXT, fallbackTriggered = false)
        repo.recordApiCall(ExecutionPath.VISION, fallbackTriggered = true)
        repo.recordBlockedDuplicate()

        val day1 = repo.usageFlow.first()
        assertEquals(1, day1.ocrTextCalls)
        assertEquals(1, day1.visionCalls)
        assertEquals(1, day1.blockedDuplicateCalls)
        assertEquals(1, day1.fallbackTriggers)
        assertEquals(2, day1.totalApiCalls)

        // Advance day -> usageFlow resets automatically
        today = "2027-01-01"
        repo.addHistoryItem(
            ScanHistoryItem(
                id = "h1",
                timestampMs = 123L,
                path = ExecutionPath.OCR_TEXT,
                answerText = "**A. Hà Nội**",
                ocrPreview = "Thủ đô Việt Nam",
                modelLabel = "Gemini",
                latencyMs = 420L
            )
        )
        val day2 = repo.usageFlow.first()
        assertEquals("2027-01-01", day2.dateKey)
        assertEquals(0, day2.totalApiCalls)
        assertEquals(1, repo.historyFlow.first().size)
    }

    @Test
    fun migratesLegacyV1ConfigSafelyToV2Schema() = runTest {
        val file = tempFolder.newFile("legacy_v1.json")
        file.writeText(
            """
            {
              "settings": {
                "preferOcrFirst": true,
                "answerMode": "ANSWER_ONLY",
                "models": [
                  {
                    "id": "my-key-1",
                    "label": "Gemini Saved",
                    "providerType": "GEMINI",
                    "baseUrl": "https://generativelanguage.googleapis.com/",
                    "modelId": "gemini-3.5-flash-lite",
                    "apiKey": "AIza-keep-me",
                    "supportsVision": true,
                    "enabled": true,
                    "isFreeTier": true,
                    "dailyQuotaLimit": 1000,
                    "timeoutSeconds": 18,
                    "costHint": "Free"
                  }
                ]
              },
              "usageDate": "2026-12-31"
            }
            """.trimIndent()
        )

        val repo = DesktopSettingsRepository(storageFile = file, dateProvider = { "2027-01-02" })
        val migrated = repo.settingsFlow.first()

        assertEquals(com.screenlens.ai.domain.model.AppSettings.CURRENT_SETTINGS_SCHEMA_VERSION, migrated.settingsSchemaVersion)
        assertEquals(com.screenlens.ai.domain.model.AutoFillMode.MANUAL_CONFIRM, migrated.autoFillMode)
        assertEquals(550, migrated.fullAutomationDelayMs)
        assertEquals(0.75f, migrated.autoFillMinConfidence, 0.001f)
        assertTrue(migrated.fastModeEnabled)
        assertTrue(migrated.models.any { it.id == "my-key-1" && it.apiKey == "AIza-keep-me" })
    }
}
