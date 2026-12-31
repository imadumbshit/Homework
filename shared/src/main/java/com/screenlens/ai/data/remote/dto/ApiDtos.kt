package com.screenlens.ai.data.remote.dto

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

// ---------- Gemini API (v1beta generateContent) ----------

data class GeminiRequest(
    @SerializedName("system_instruction") val systemInstruction: GeminiContent? = null,
    val contents: List<GeminiContent>,
    val generationConfig: GeminiGenerationConfig? = null
)

data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart>
)

data class GeminiPart(
    val text: String? = null,
    @SerializedName("inline_data") val inlineData: GeminiInlineData? = null
)

data class GeminiInlineData(
    @SerializedName("mime_type") val mimeType: String,
    val data: String
)

data class GeminiGenerationConfig(
    val temperature: Double = 0.1,
    val maxOutputTokens: Int = 200
)

data class GeminiResponse(
    val candidates: List<GeminiCandidate>? = null,
    val usageMetadata: GeminiUsageMetadata? = null,
    val error: GeminiErrorBody? = null
)

data class GeminiCandidate(
    val content: GeminiContent? = null,
    val finishReason: String? = null
)

data class GeminiUsageMetadata(
    val promptTokenCount: Int? = null,
    val candidatesTokenCount: Int? = null
)

data class GeminiErrorBody(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null
)

// ---------- OpenAI-Compatible API (OpenRouter, Groq, Qwen, GPT, etc.) ----------

data class OpenAiChatRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val temperature: Double = 0.1,
    @SerializedName("max_tokens") val maxTokens: Int = 200
)

data class OpenAiMessage(
    val role: String,
    /** String cho text thuần, hoặc List<OpenAiContentPart> cho Vision multimodal */
    val content: Any
)

data class OpenAiContentPart(
    val type: String,
    val text: String? = null,
    @SerializedName("image_url") val imageUrl: OpenAiImageUrl? = null
)

data class OpenAiImageUrl(
    val url: String
)

data class OpenAiChatResponse(
    val choices: List<OpenAiChoice>? = null,
    val usage: OpenAiUsage? = null,
    val error: OpenAiErrorBody? = null
)

data class OpenAiChoice(
    val message: OpenAiResponseMessage? = null,
    @SerializedName("finish_reason") val finishReason: String? = null
)

data class OpenAiResponseMessage(
    val role: String? = null,
    val content: JsonElement? = null
)

data class OpenAiUsage(
    @SerializedName("prompt_tokens") val promptTokens: Int? = null,
    @SerializedName("completion_tokens") val completionTokens: Int? = null
)

data class OpenAiErrorBody(
    val message: String? = null,
    val type: String? = null,
    val code: JsonElement? = null
)
