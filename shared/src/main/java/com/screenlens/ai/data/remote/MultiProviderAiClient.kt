package com.screenlens.ai.data.remote

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.screenlens.ai.data.remote.dto.GeminiContent
import com.screenlens.ai.data.remote.dto.GeminiErrorBody
import com.screenlens.ai.data.remote.dto.GeminiGenerationConfig
import com.screenlens.ai.data.remote.dto.GeminiInlineData
import com.screenlens.ai.data.remote.dto.GeminiPart
import com.screenlens.ai.data.remote.dto.GeminiRequest
import com.screenlens.ai.data.remote.dto.OpenAiChatRequest
import com.screenlens.ai.data.remote.dto.OpenAiContentPart
import com.screenlens.ai.data.remote.dto.OpenAiImageUrl
import com.screenlens.ai.data.remote.dto.OpenAiMessage
import com.screenlens.ai.domain.ai.AiClient
import com.screenlens.ai.domain.model.AiFailureReason
import com.screenlens.ai.domain.model.AiProviderException
import com.screenlens.ai.domain.model.AiProviderType
import com.screenlens.ai.domain.model.AiRequest
import com.screenlens.ai.domain.model.AiResponse
import com.screenlens.ai.domain.model.ModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class MultiProviderAiClient(
    private val baseOkHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val gson: Gson = Gson()
) : AiClient {

    private data class ServiceBundle(
        val gemini: GeminiApiService,
        val openAi: OpenAiCompatibleApiService
    )

    private val converterFactory = GsonConverterFactory.create(gson)
    private val serviceCache = ConcurrentHashMap<Long, ServiceBundle>()

    private fun servicesForTimeout(timeoutSec: Long): ServiceBundle {
        return serviceCache.computeIfAbsent(timeoutSec) { sec ->
            val scopedClient = baseOkHttpClient.newBuilder()
                .connectTimeout(sec.coerceAtMost(12L), TimeUnit.SECONDS)
                .readTimeout(sec, TimeUnit.SECONDS)
                .writeTimeout(sec, TimeUnit.SECONDS)
                .callTimeout(sec + 5L, TimeUnit.SECONDS)
                .build()

            val retrofit = Retrofit.Builder()
                .baseUrl("https://placeholder.invalid/")
                .client(scopedClient)
                .addConverterFactory(converterFactory)
                .build()

            ServiceBundle(
                gemini = retrofit.create(GeminiApiService::class.java),
                openAi = retrofit.create(OpenAiCompatibleApiService::class.java)
            )
        }
    }

    override suspend fun generate(model: ModelConfig, request: AiRequest): AiResponse =
        withContext(Dispatchers.IO) {
            val timeoutSec = model.timeoutSeconds.coerceIn(5, 90).toLong()
            val services = servicesForTimeout(timeoutSec)

            val startedAt = System.currentTimeMillis()
            try {
                when (model.providerType) {
                    AiProviderType.GEMINI -> callGemini(
                        service = services.gemini,
                        model = model,
                        request = request,
                        startedAt = startedAt
                    )

                    AiProviderType.OPENAI_COMPATIBLE -> callOpenAiCompatible(
                        service = services.openAi,
                        model = model,
                        request = request,
                        startedAt = startedAt
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: AiProviderException) {
                throw ex
            } catch (ex: SocketTimeoutException) {
                throw AiProviderException(
                    reason = AiFailureReason.Timeout,
                    message = "Quá thời gian chờ (${timeoutSec}s)",
                    cause = ex
                )
            } catch (ex: IOException) {
                throw AiProviderException(
                    reason = AiFailureReason.NetworkError(ex.message ?: "Lỗi kết nối"),
                    message = ex.message ?: "Không thể kết nối máy chủ",
                    cause = ex
                )
            }
        }

    private suspend fun callGemini(
        service: GeminiApiService,
        model: ModelConfig,
        request: AiRequest,
        startedAt: Long
    ): AiResponse {
        val normalizedBase = model.baseUrl.trim().trimEnd('/')
        val cleanModelId = model.modelId.trim().removePrefix("models/")
        val endpoint = "$normalizedBase/v1beta/models/$cleanModelId:generateContent"

        val parts = buildList {
            add(GeminiPart(text = request.userPrompt))
            if (!request.imageBase64Jpeg.isNullOrBlank()) {
                add(
                    GeminiPart(
                        inlineData = GeminiInlineData(
                            mimeType = "image/jpeg",
                            data = request.imageBase64Jpeg
                        )
                    )
                )
            }
        }

        val payload = GeminiRequest(
            systemInstruction = if (request.systemPrompt.isNotBlank()) {
                GeminiContent(parts = listOf(GeminiPart(text = request.systemPrompt)))
            } else null,
            contents = listOf(GeminiContent(role = "user", parts = parts)),
            generationConfig = GeminiGenerationConfig(
                temperature = request.temperature,
                maxOutputTokens = request.maxOutputTokens
            )
        )

        val response = service.generateContent(
            fullUrl = endpoint,
            apiKey = model.apiKey.trim(),
            request = payload
        )

        if (!response.isSuccessful) {
            throw mapHttpFailure(
                code = response.code(),
                retryAfterHeader = response.headers()["Retry-After"],
                errorBody = response.errorBody()
            )
        }

        val body = response.body()
        val text = body?.candidates
            ?.firstOrNull()
            ?.content
            ?.parts
            ?.mapNotNull { it.text }
            ?.joinToString("\n")
            ?.trim()
            .orEmpty()

        if (text.isBlank()) {
            val detail = body?.error?.message
                ?: body?.candidates?.firstOrNull()?.finishReason
                ?: "Không có văn bản phản hồi"
            throw AiProviderException(AiFailureReason.EmptyResponse(detail), detail)
        }

        return AiResponse(
            text = text,
            promptTokens = body?.usageMetadata?.promptTokenCount,
            completionTokens = body?.usageMetadata?.candidatesTokenCount,
            latencyMs = System.currentTimeMillis() - startedAt
        )
    }

    private suspend fun callOpenAiCompatible(
        service: OpenAiCompatibleApiService,
        model: ModelConfig,
        request: AiRequest,
        startedAt: Long
    ): AiResponse {
        val normalizedBase = model.baseUrl.trim().trimEnd('/')
        val endpoint = if (normalizedBase.endsWith("/chat/completions")) {
            normalizedBase
        } else {
            "$normalizedBase/chat/completions"
        }

        val userContent: Any = if (!request.imageBase64Jpeg.isNullOrBlank()) {
            listOf(
                OpenAiContentPart(type = "text", text = request.userPrompt),
                OpenAiContentPart(
                    type = "image_url",
                    imageUrl = OpenAiImageUrl(
                        url = "data:image/jpeg;base64,${request.imageBase64Jpeg}"
                    )
                )
            )
        } else {
            request.userPrompt
        }

        val messages = buildList {
            if (request.systemPrompt.isNotBlank()) {
                add(OpenAiMessage(role = "system", content = request.systemPrompt))
            }
            add(OpenAiMessage(role = "user", content = userContent))
        }

        val payload = OpenAiChatRequest(
            model = model.modelId.trim(),
            messages = messages,
            temperature = request.temperature,
            maxTokens = request.maxOutputTokens
        )

        val response = service.createChatCompletion(
            fullUrl = endpoint,
            bearerToken = "Bearer ${model.apiKey.trim()}",
            request = payload
        )

        if (!response.isSuccessful) {
            throw mapHttpFailure(
                code = response.code(),
                retryAfterHeader = response.headers()["Retry-After"],
                errorBody = response.errorBody()
            )
        }

        val body = response.body()
        val text = extractOpenAiContent(body?.choices?.firstOrNull()?.message?.content)
        if (text.isBlank()) {
            val detail = body?.error?.message ?: "Phản hồi OpenAI-compatible rỗng"
            throw AiProviderException(AiFailureReason.EmptyResponse(detail), detail)
        }

        return AiResponse(
            text = text,
            promptTokens = body?.usage?.promptTokens,
            completionTokens = body?.usage?.completionTokens,
            latencyMs = System.currentTimeMillis() - startedAt
        )
    }

    private fun extractOpenAiContent(element: JsonElement?): String {
        if (element == null || element.isJsonNull) return ""
        if (element.isJsonPrimitive) return element.asString.trim()
        if (element.isJsonArray) {
            return element.asJsonArray
                .mapNotNull { item ->
                    if (item.isJsonObject) item.asJsonObject.get("text")?.asString else null
                }
                .joinToString("\n")
                .trim()
        }
        return element.toString().trim()
    }

    private fun mapHttpFailure(
        code: Int,
        retryAfterHeader: String?,
        errorBody: ResponseBody?
    ): AiProviderException {
        val rawError = runCatching { errorBody?.string().orEmpty() }.getOrDefault("")
        val parsedMessage = parseErrorMessage(rawError).ifBlank { "HTTP $code" }
        val reason = when {
            code == 429 -> AiFailureReason.RateLimited(retryAfterHeader?.toLongOrNull())
            code == 401 || code == 403 -> AiFailureReason.AuthError(code)
            code == 408 || code == 504 -> AiFailureReason.Timeout
            code in 500..599 -> AiFailureReason.ServerError(code)
            else -> AiFailureReason.ClientError(code, parsedMessage)
        }
        return AiProviderException(reason = reason, message = parsedMessage)
    }

    private fun parseErrorMessage(rawError: String): String {
        if (rawError.isBlank()) return ""
        return runCatching {
            val wrapper = gson.fromJson(rawError, ErrorWrapper::class.java)
            wrapper?.error?.message ?: rawError.take(180)
        }.getOrDefault(rawError.take(180))
    }

    private data class ErrorWrapper(val error: GeminiErrorBody?)

    companion object {
        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .build()
    }
}
