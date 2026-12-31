package com.screenlens.ai.data.remote

import com.screenlens.ai.domain.model.AiFailureReason
import com.screenlens.ai.domain.model.AiProviderException
import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.AiRequest
import com.screenlens.ai.domain.model.ModelConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MultiProviderAiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: MultiProviderAiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = MultiProviderAiClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun geminiAdapter_sendsApiKeyHeaderAndParsesResponse() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "candidates": [{
                        "content": { "parts": [{ "text": "**A. Hà Nội**" }] }
                      }],
                      "usageMetadata": { "promptTokenCount": 42, "candidatesTokenCount": 8 }
                    }
                    """.trimIndent()
                )
        )

        val model = ModelConfig(
            id = "g1",
            label = "Gemini Test",
            providerType = AiProviderType.GEMINI,
            baseUrl = server.url("/").toString(),
            modelId = "gemini-3.5-flash-lite",
            apiKey = "secret-gem-key"
        )
        val res = client.generate(
            model,
            AiRequest(systemPrompt = "Ngắn gọn", userPrompt = "Thủ đô VN?")
        )

        assertEquals("**A. Hà Nội**", res.text)
        assertEquals(42, res.promptTokens)
        assertEquals(8, res.completionTokens)

        val recorded = server.takeRequest()
        assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", recorded.path)
        assertEquals("secret-gem-key", recorded.getHeader("x-goog-api-key"))
    }

    @Test
    fun openAiCompatibleAdapter_sendsVisionPayloadAndParses429RetryAfter() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .addHeader("Retry-After", "45")
                .setBody("""{"error":{"message":"Rate limit exceeded"}}""")
        )

        val model = ModelConfig(
            id = "o1",
            label = "OpenRouter Free",
            providerType = AiProviderType.OPENAI_COMPATIBLE,
            baseUrl = server.url("/api/v1/").toString(),
            modelId = "google/gemma-4-31b-it:free",
            apiKey = "or-key"
        )

        try {
            client.generate(
                model,
                AiRequest(
                    systemPrompt = "Ngắn gọn",
                    userPrompt = "Đọc đồ thị",
                    imageBase64Jpeg = "AAAA"
                )
            )
            throw AssertionError("Expected AiProviderException")
        } catch (ex: AiProviderException) {
            assertTrue(ex.reason is AiFailureReason.RateLimited)
            assertEquals(45L, (ex.reason as AiFailureReason.RateLimited).retryAfterSeconds)
        }

        val recorded = server.takeRequest()
        assertEquals("/api/v1/chat/completions", recorded.path)
        assertEquals("Bearer or-key", recorded.getHeader("Authorization"))
        assertTrue(recorded.body.readUtf8().contains("data:image/jpeg;base64,AAAA"))
    }
}
