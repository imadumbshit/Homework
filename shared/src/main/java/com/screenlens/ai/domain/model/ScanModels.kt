package com.screenlens.ai.domain.model

data class OcrTextLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val confidence: Float = 0f
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

data class OcrResult(
    val rawText: String,
    val cleanedText: String,
    val normalizedHash: String,
    val charCount: Int,
    val averageConfidence: Float,
    val textDensity: Float,
    val blockCount: Int,
    val durationMs: Long,
    val lines: List<OcrTextLine> = emptyList()
) {
    val isEmpty: Boolean get() = cleanedText.isBlank()
}

data class CachedOcrEntry(
    val normalizedText: String,
    val hash: String,
    val answerText: String,
    val modelLabel: String,
    val path: ExecutionPath,
    val timestampMs: Long
)

sealed class RoutingDecision {
    data class UseCache(
        val similarity: Double,
        val cachedEntry: CachedOcrEntry
    ) : RoutingDecision()

    data class UseOcrText(
        val cleanedText: String,
        val reason: String
    ) : RoutingDecision()

    data class UseVision(
        val reason: String,
        val supplementalOcrText: String,
        val forcedByUser: Boolean
    ) : RoutingDecision()

    data class SkipInsufficientOcr(
        val reason: String
    ) : RoutingDecision()
}

data class AiRequest(
    val systemPrompt: String,
    val userPrompt: String,
    val imageBase64Jpeg: String? = null,
    val maxOutputTokens: Int = 220,
    val temperature: Double = 0.1
) {
    val requiresVision: Boolean get() = !imageBase64Jpeg.isNullOrBlank()
}

data class AiResponse(
    val text: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val latencyMs: Long = 0L
)

sealed class AiFailureReason(val retryable: Boolean, val displayLabel: String) {
    data class RateLimited(val retryAfterSeconds: Long? = null) :
        AiFailureReason(retryable = true, displayLabel = "429 Rate Limit")

    data object Timeout :
        AiFailureReason(retryable = true, displayLabel = "Timeout")

    data class ServerError(val httpCode: Int) :
        AiFailureReason(retryable = true, displayLabel = "Lỗi máy chủ HTTP $httpCode")

    data class AuthError(val httpCode: Int) :
        AiFailureReason(retryable = true, displayLabel = "Lỗi API Key (HTTP $httpCode)")

    data class NetworkError(val detail: String) :
        AiFailureReason(retryable = true, displayLabel = "Lỗi mạng")

    data class ClientError(val httpCode: Int, val detail: String) :
        AiFailureReason(retryable = false, displayLabel = "Lỗi yêu cầu HTTP $httpCode")

    data class EmptyResponse(val detail: String = "Phản hồi rỗng") :
        AiFailureReason(retryable = true, displayLabel = "Phản hồi rỗng")

    data class Unknown(val detail: String) :
        AiFailureReason(retryable = true, displayLabel = "Lỗi không xác định")
}

class AiProviderException(
    val reason: AiFailureReason,
    override val message: String,
    cause: Throwable? = null
) : Exception(message, cause)

data class ModelAttempt(
    val modelId: String,
    val modelLabel: String,
    val providerType: AiProviderType,
    val succeeded: Boolean,
    val failureLabel: String? = null,
    val detail: String? = null
)

sealed class FallbackResult {
    data class Success(
        val response: AiResponse,
        val usedModel: ModelConfig,
        val fallbackTriggered: Boolean,
        val attempts: List<ModelAttempt>
    ) : FallbackResult()

    data class Failure(
        val message: String,
        val attempts: List<ModelAttempt>
    ) : FallbackResult()
}

data class DailyUsageStats(
    val dateKey: String,
    val ocrTextCalls: Int = 0,
    val visionCalls: Int = 0,
    val blockedDuplicateCalls: Int = 0,
    val fallbackTriggers: Int = 0,
    val dailyTotalQuotaEstimate: Int = 500
) {
    val totalApiCalls: Int get() = ocrTextCalls + visionCalls
    val estimatedQuotaPercent: Int
        get() {
            if (dailyTotalQuotaEstimate <= 0) return 0
            return ((totalApiCalls.toDouble() / dailyTotalQuotaEstimate) * 100.0)
                .toInt()
                .coerceIn(0, 100)
        }
}

data class ScanHistoryItem(
    val id: String,
    val timestampMs: Long,
    val path: ExecutionPath,
    val answerText: String,
    val ocrPreview: String,
    val modelLabel: String,
    val latencyMs: Long,
    val fallbackTriggered: Boolean = false,
    val questionTypeLabel: String? = null
)
