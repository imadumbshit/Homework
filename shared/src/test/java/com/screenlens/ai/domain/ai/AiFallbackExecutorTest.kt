package com.screenlens.ai.domain.ai

import com.screenlens.ai.domain.model.AiFailureReason
import com.screenlens.ai.domain.model.AiProviderException
import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.AiRequest
import com.screenlens.ai.domain.model.AiResponse
import com.screenlens.ai.domain.model.FallbackResult
import com.screenlens.ai.domain.model.ModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiFallbackExecutorTest {

    private fun model(
        id: String,
        provider: AiProviderType = AiProviderType.GEMINI,
        apiKey: String = "test-key",
        supportsVision: Boolean = true,
        enabled: Boolean = true
    ) = ModelConfig(
        id = id,
        label = "Model $id",
        providerType = provider,
        baseUrl = provider.defaultBaseUrl,
        modelId = id,
        apiKey = apiKey,
        supportsVision = supportsVision,
        enabled = enabled
    )

    private val textRequest = AiRequest(
        systemPrompt = "sys",
        userPrompt = "Câu hỏi mẫu"
    )

    private val visionRequest = AiRequest(
        systemPrompt = "sys",
        userPrompt = "Ảnh câu hỏi",
        imageBase64Jpeg = "base64data"
    )

    @Test
    fun primarySucceeds_noFallbackTriggered() = runTest {
        val calls = mutableListOf<String>()
        val executor = AiFallbackExecutor(
            aiClient = object : AiClient {
                override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse {
                    calls += model.id
                    return AiResponse(text = "**A. Đúng**", latencyMs = 120)
                }
            }
        )

        val models = listOf(model("primary"), model("backup", AiProviderType.OPENAI_COMPATIBLE))
        val result = executor.execute(models, textRequest)

        assertTrue(result is FallbackResult.Success)
        val success = result as FallbackResult.Success
        assertEquals("primary", success.usedModel.id)
        assertFalse(success.fallbackTriggered)
        assertEquals(listOf("primary"), calls)
    }

    @Test
    fun primaryGets429_fallsBackToSecondaryProviderAndSetsCooldown() = runTest {
        var now = 10_000L
        val calls = mutableListOf<String>()
        val executor = AiFallbackExecutor(
            aiClient = object : AiClient {
                override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse {
                    calls += model.id
                    if (model.id == "gemini-free") {
                        throw AiProviderException(
                            AiFailureReason.RateLimited(retryAfterSeconds = 60),
                            "Quota exceeded"
                        )
                    }
                    return AiResponse(text = "**B. TCP**", latencyMs = 240)
                }
            },
            clockMs = { now }
        )

        val models = listOf(
            model("gemini-free", AiProviderType.GEMINI),
            model("openrouter-free", AiProviderType.OPENAI_COMPATIBLE)
        )

        val first = executor.execute(models, textRequest) as FallbackResult.Success
        assertEquals("openrouter-free", first.usedModel.id)
        assertTrue(first.fallbackTriggered)
        assertEquals(listOf("gemini-free", "openrouter-free"), calls)
        assertTrue(executor.isInCooldown("gemini-free"))

        // Lượt gọi thứ 2 trong thời gian cooldown -> ưu tiên thẳng model khỏe
        calls.clear()
        now += 5_000L
        val second = executor.execute(models, textRequest) as FallbackResult.Success
        assertEquals("openrouter-free", second.usedModel.id)
        assertEquals(listOf("openrouter-free"), calls)

        // Hết cooldown -> thử lại model chính
        calls.clear()
        now += 61_000L
        assertFalse(executor.isInCooldown("gemini-free"))
        executor.execute(models, textRequest)
        assertEquals("gemini-free", calls.first())
    }

    @Test
    fun primaryTimeout_fallsBackToSecondApiKey() = runTest {
        val calls = mutableListOf<String>()
        val executor = AiFallbackExecutor(
            aiClient = object : AiClient {
                override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse {
                    calls += model.apiKey
                    if (model.apiKey == "key-1") {
                        throw AiProviderException(AiFailureReason.Timeout, "Read timeout")
                    }
                    return AiResponse(text = "**C. 42**")
                }
            }
        )

        val models = listOf(
            model("gemini-k1", apiKey = "key-1"),
            model("gemini-k2", apiKey = "key-2")
        )
        val result = executor.execute(models, textRequest) as FallbackResult.Success
        assertEquals("gemini-k2", result.usedModel.id)
        assertTrue(result.fallbackTriggered)
        assertEquals(listOf("key-1", "key-2"), calls)
    }

    @Test
    fun visionRequest_skipsTextOnlyModelAndBlankKeys() = runTest {
        val calls = mutableListOf<String>()
        val executor = AiFallbackExecutor(
            aiClient = object : AiClient {
                override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse {
                    calls += model.id
                    return AiResponse(text = "**D. 9**")
                }
            }
        )

        val models = listOf(
            model("no-key-vision", apiKey = "", supportsVision = true),
            model("groq-text-only", provider = AiProviderType.OPENAI_COMPATIBLE, supportsVision = false),
            model("gemma-vision", provider = AiProviderType.OPENAI_COMPATIBLE, supportsVision = true)
        )

        val result = executor.execute(models, visionRequest) as FallbackResult.Success
        assertEquals("gemma-vision", result.usedModel.id)
        assertEquals(listOf("gemma-vision"), calls)
    }

    @Test
    fun allModelsFail_returnsStructuredAttemptSummary() = runTest {
        val executor = AiFallbackExecutor(
            aiClient = object : AiClient {
                override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse {
                    val reason = if (model.id == "m1") {
                        AiFailureReason.RateLimited()
                    } else {
                        AiFailureReason.ServerError(503)
                    }
                    throw AiProviderException(reason, "Failed")
                }
            }
        )

        val result = executor.execute(listOf(model("m1"), model("m2")), textRequest)

        assertTrue(result is FallbackResult.Failure)
        val failure = result as FallbackResult.Failure
        assertEquals(2, failure.attempts.size)
        assertTrue(failure.message.contains("429 Rate Limit"))
        assertTrue(failure.message.contains("503"))
    }

    @Test(expected = CancellationException::class)
    fun cancellationException_isRethrown() = runTest {
        val executor = AiFallbackExecutor(
            aiClient = object : AiClient {
                override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse {
                    throw CancellationException("Cancelled")
                }
            }
        )
        executor.execute(listOf(model("m1"), model("m2")), textRequest)
    }
}
