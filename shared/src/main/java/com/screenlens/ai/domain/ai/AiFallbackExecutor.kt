package com.screenlens.ai.domain.ai

import com.screenlens.ai.domain.model.AiFailureReason
import com.screenlens.ai.domain.model.AiProviderException
import com.screenlens.ai.domain.model.AiRequest
import com.screenlens.ai.domain.model.AiResponse
import com.screenlens.ai.domain.model.FallbackResult
import com.screenlens.ai.domain.model.ModelAttempt
import com.screenlens.ai.domain.model.ModelConfig
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

interface AiClient {
    suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse
}

/**
 * Thực thi chuỗi model ưu tiên (Fallback Chain):
 * - Thử lần lượt theo thứ tự ưu tiên do người dùng cấu hình.
 * - Gặp 429 Rate Limit / Timeout / 5xx / Lỗi API Key -> chuyển ngay sang model dự phòng.
 * - Đưa model vừa bị 429 vào cooldown ngắn để các lượt quét tiếp theo không lãng phí độ trễ.
 */
class AiFallbackExecutor(
    private val aiClient: AiClient,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val rateLimitCooldownMs: Long = 60_000L
) {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    fun clearCooldowns() {
        cooldownUntilMs.clear()
    }

    fun isInCooldown(modelId: String): Boolean {
        val until = cooldownUntilMs[modelId] ?: return false
        return clockMs() < until
    }

    suspend fun execute(
        configuredModels: List<ModelConfig>,
        request: AiRequest
    ): FallbackResult {
        val enabled = configuredModels.filter { it.enabled && it.apiKey.isNotBlank() }
        if (enabled.isEmpty()) {
            val hasAnyEnabled = configuredModels.any { it.enabled }
            val msg = if (hasAnyEnabled) {
                "Chưa có API Key cho các model đang bật. Hãy vào tab Models để nhập key."
            } else {
                "Chưa có model nào được bật trong Model Registry."
            }
            return FallbackResult.Failure(message = msg, attempts = emptyList())
        }

        val capable = if (request.requiresVision) {
            enabled.filter { it.supportsVision }
        } else {
            enabled
        }
        if (capable.isEmpty()) {
            return FallbackResult.Failure(
                message = "Không có model Vision nào đang bật và có API Key.",
                attempts = emptyList()
            )
        }

        // Ưu tiên model không bị cooldown trước, nhưng vẫn giữ model cooldown ở cuối phòng khi tất cả đều bị giới hạn
        val now = clockMs()
        val healthy = capable.filter { (cooldownUntilMs[it.id] ?: 0L) <= now }
        val cooling = capable.filter { (cooldownUntilMs[it.id] ?: 0L) > now }
        val orderedCandidates = healthy + cooling

        val attempts = mutableListOf<ModelAttempt>()
        var lastErrorMsg = "Tất cả model đều thất bại."

        for ((index, model) in orderedCandidates.withIndex()) {
            try {
                val response = aiClient.generate(model, request)
                if (response.text.isBlank()) {
                    throw AiProviderException(
                        reason = AiFailureReason.EmptyResponse(),
                        message = "Model ${model.label} trả về nội dung rỗng."
                    )
                }
                cooldownUntilMs.remove(model.id)
                attempts.add(
                    ModelAttempt(
                        modelId = model.id,
                        modelLabel = model.label,
                        providerType = model.providerType,
                        succeeded = true
                    )
                )
                return FallbackResult.Success(
                    response = response,
                    usedModel = model,
                    fallbackTriggered = index > 0 || model.id != capable.first().id,
                    attempts = attempts
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: AiProviderException) {
                if (ex.reason is AiFailureReason.RateLimited) {
                    val customWait = ex.reason.retryAfterSeconds?.times(1000L)
                    cooldownUntilMs[model.id] = clockMs() + (customWait ?: rateLimitCooldownMs)
                }
                attempts.add(
                    ModelAttempt(
                        modelId = model.id,
                        modelLabel = model.label,
                        providerType = model.providerType,
                        succeeded = false,
                        failureLabel = ex.reason.displayLabel,
                        detail = ex.message
                    )
                )
                lastErrorMsg = "${model.label}: ${ex.reason.displayLabel} — ${ex.message}"
                if (!ex.reason.retryable && orderedCandidates.size == 1) {
                    break
                }
            } catch (t: Throwable) {
                attempts.add(
                    ModelAttempt(
                        modelId = model.id,
                        modelLabel = model.label,
                        providerType = model.providerType,
                        succeeded = false,
                        failureLabel = "Lỗi không xác định",
                        detail = t.message
                    )
                )
                lastErrorMsg = "${model.label}: ${t.message ?: t.javaClass.simpleName}"
            }
        }

        val summary = attempts.joinToString(" → ") {
            "${it.modelLabel} (${it.failureLabel ?: "lỗi"})"
        }
        return FallbackResult.Failure(
            message = "Không gọi được AI nào. $summary\nChi tiết cuối: $lastErrorMsg",
            attempts = attempts
        )
    }
}
