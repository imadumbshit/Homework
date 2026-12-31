package com.screenlens.ai.data.remote

import com.screenlens.ai.data.remote.dto.GeminiRequest
import com.screenlens.ai.data.remote.dto.GeminiResponse
import com.screenlens.ai.data.remote.dto.OpenAiChatRequest
import com.screenlens.ai.data.remote.dto.OpenAiChatResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

interface GeminiApiService {
    @POST
    suspend fun generateContent(
        @Url fullUrl: String,
        @Header("x-goog-api-key") apiKey: String,
        @Body request: GeminiRequest
    ): Response<GeminiResponse>
}

interface OpenAiCompatibleApiService {
    @POST
    suspend fun createChatCompletion(
        @Url fullUrl: String,
        @Header("Authorization") bearerToken: String,
        @Header("HTTP-Referer") referer: String = "https://screenlens.local",
        @Header("X-Title") appTitle: String = "ScreenLens AI",
        @Body request: OpenAiChatRequest
    ): Response<OpenAiChatResponse>
}
