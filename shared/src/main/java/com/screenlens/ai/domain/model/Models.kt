package com.screenlens.ai.domain.model

enum class AiProviderType(val displayName: String, val defaultBaseUrl: String) {
    GEMINI(
        displayName = "Gemini API",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/"
    ),
    OPENAI_COMPATIBLE(
        displayName = "OpenAI-Compatible",
        defaultBaseUrl = "https://openrouter.ai/api/v1/"
    )
}

enum class AnswerMode(val label: String, val description: String) {
    ANSWER_ONLY(
        label = "Chỉ đáp án",
        description = "Siêu ngắn gọn, tiết kiệm tối đa output token"
    ),
    ANSWER_WITH_EXPLANATION(
        label = "Đáp án + Giải thích ngắn",
        description = "Đáp án in đậm dòng đầu kèm 1 câu giải thích"
    )
}

enum class OcrLanguage(val label: String, val shortCode: String) {
    LATIN_VI("Latin / Tiếng Việt (Offline)", "VI/EN"),
    CHINESE("Trung Quốc (Cần Play Services)", "ZH"),
    JAPANESE("Nhật Bản (Cần Play Services)", "JA"),
    KOREAN("Hàn Quốc (Cần Play Services)", "KO"),
    DEVANAGARI("Devanagari / Hindi", "HI")
}

enum class ThemePreference(val label: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Sáng"),
    DARK("Tối")
}

enum class ExecutionPath(val badgeLabel: String) {
    OCR_TEXT("OCR + Text"),
    VISION("Vision"),
    CACHE("Cache OCR")
}

enum class AutoFillMode(val label: String, val description: String) {
    DISABLED(
        label = "Tắt",
        description = "Chỉ hiển thị đáp án, không chạm màn hình"
    ),
    MANUAL_CONFIRM(
        label = "Xác nhận tay",
        description = "Hiển thị nút 'Điền đáp án' trên thẻ nổi"
    ),
    AUTO_SELECT(
        label = "Tự chọn",
        description = "Tự chạm đáp án ABCD / Đúng-Sai sau khi quét"
    )
}

data class ModelConfig(
    val id: String,
    val label: String,
    val providerType: AiProviderType,
    val baseUrl: String,
    val modelId: String,
    val apiKey: String = "",
    val supportsVision: Boolean = true,
    val enabled: Boolean = true,
    val isFreeTier: Boolean = true,
    val dailyQuotaLimit: Int = 500,
    val timeoutSeconds: Int = 20,
    val costHint: String = "Miễn phí / Siêu rẻ"
)

data class AppSettings(
    val settingsSchemaVersion: Int = CURRENT_SETTINGS_SCHEMA_VERSION,
    val preferOcrFirst: Boolean = true,
    val autoVisionOnWeakOcr: Boolean = true,
    val forceVisionAlways: Boolean = false,
    val answerMode: AnswerMode = AnswerMode.ANSWER_WITH_EXPLANATION,
    val ocrLanguage: OcrLanguage = OcrLanguage.LATIN_VI,
    val minOcrCharsThreshold: Int = 25,
    val minOcrConfidence: Float = 0.45f,
    val duplicateSimilarityThreshold: Double = 0.90,
    val autoScanEnabled: Boolean = false,
    val autoScanIntervalSeconds: Int = 4,
    val thumbnailDiffThreshold: Double = 0.04,
    val jpegQuality: Int = 72,
    val visionMaxDimensionPx: Int = 1024,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val autoFillMode: AutoFillMode = AutoFillMode.MANUAL_CONFIRM,
    val fullAutomationEnabled: Boolean = false,
    val fullAutomationAutoNext: Boolean = false,
    val fullAutomationDelayMs: Int = 550,
    val autoFillMinConfidence: Float = 0.75f,
    val fastModeEnabled: Boolean = true,
    val models: List<ModelConfig> = DefaultModelPresets.initialRegistry()
) {
    companion object {
        const val CURRENT_SETTINGS_SCHEMA_VERSION = 2
    }
}

object DefaultModelPresets {
    fun initialRegistry(): List<ModelConfig> = listOf(
        ModelConfig(
            id = "preset-gemini-35-flash-lite",
            label = "Gemini 3.5 Flash-Lite",
            providerType = AiProviderType.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/",
            modelId = "gemini-3.5-flash-lite",
            supportsVision = true,
            enabled = true,
            isFreeTier = true,
            dailyQuotaLimit = 1000,
            timeoutSeconds = 18,
            costHint = "Free tier · Nhanh nhất, rẻ nhất"
        ),
        ModelConfig(
            id = "preset-gemini-38-flash",
            label = "Gemini 3.8 Flash",
            providerType = AiProviderType.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/",
            modelId = "gemini-3.8-flash",
            supportsVision = true,
            enabled = true,
            isFreeTier = true,
            dailyQuotaLimit = 500,
            timeoutSeconds = 22,
            costHint = "Free tier · Cân bằng độ chính xác"
        ),
        ModelConfig(
            id = "preset-gemini-4-hydrogen",
            label = "Gemini 4 Hydrogen",
            providerType = AiProviderType.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/",
            modelId = "gemini-4-hydrogen",
            supportsVision = true,
            enabled = false,
            isFreeTier = true,
            dailyQuotaLimit = 250,
            timeoutSeconds = 28,
            costHint = "Free/Paid · Suy luận mạnh"
        ),
        ModelConfig(
            id = "preset-openrouter-gemma4-free",
            label = "OpenRouter Gemma 4 31B (Free)",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1/",
            modelId = "google/gemma-4-31b-it:free",
            supportsVision = true,
            enabled = true,
            isFreeTier = true,
            dailyQuotaLimit = 50,
            timeoutSeconds = 25,
            costHint = "Free · Vision + Text dự phòng"
        ),
        ModelConfig(
            id = "preset-groq-qwen3-32b",
            label = "Groq Qwen3 32B (LPU)",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1/",
            modelId = "qwen/qwen3-32b",
            supportsVision = false,
            enabled = true,
            isFreeTier = true,
            dailyQuotaLimit = 1000,
            timeoutSeconds = 15,
            costHint = "Free tier · Text siêu tốc"
        )
    )

    fun quickTemplates(): List<ModelConfig> = initialRegistry() + listOf(
        ModelConfig(
            id = "tpl-openrouter-auto-free",
            label = "OpenRouter Free Auto",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://openrouter.ai/api/v1/",
            modelId = "openrouter/free",
            supportsVision = true,
            enabled = true,
            isFreeTier = true,
            dailyQuotaLimit = 50,
            timeoutSeconds = 25,
            costHint = "Free router tự chọn model"
        ),
        ModelConfig(
            id = "tpl-groq-qwen38-vision",
            label = "Groq Qwen3.8 27B Vision",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.groq.com/openai/v1/",
            modelId = "qwen/qwen3.8-27b",
            supportsVision = true,
            enabled = true,
            isFreeTier = false,
            dailyQuotaLimit = 500,
            timeoutSeconds = 25,
            costHint = "Rẻ · Vision + Text đa phương thức"
        )
    )
}
