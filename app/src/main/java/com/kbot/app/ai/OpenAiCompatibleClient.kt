package com.kbot.app.ai

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

data class ChatMessage(val role: String, val content: String)
data class ChatRequest(val model: String, val messages: List<ChatMessage>, val temperature: Double = 0.7, @SerializedName("max_tokens") val maxTokens: Int = 4096)
data class ChatResponse(val choices: List<Choice>? = emptyList()) { data class Choice(val message: ChatMessage? = null) }
data class ModelsResponse(val data: List<ModelInfo>? = emptyList()) { data class ModelInfo(val id: String = "") }
interface ChatApi {
    @POST("chat/completions") suspend fun complete(@Header("Authorization") authorization: String, @Body request: ChatRequest): ChatResponse
    @GET("models") suspend fun listModels(@Header("Authorization") authorization: String): ModelsResponse
}

class OpenAiCompatibleClient(private val config: ProviderConfigStore) {
    private fun api(): ChatApi {
        val base = config.baseUrl().trimEnd('/') + "/"
        return Retrofit.Builder().baseUrl(base).client(
            OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).build()
        ).addConverterFactory(GsonConverterFactory.create()).build().create(ChatApi::class.java)
    }

    suspend fun reply(systemPrompt: String, history: List<ChatMessage>): String {
        require(config.configured()) { "Configure an AI API key and model in Settings first." }
        val response = api().complete("Bearer ${config.apiKey()}", ChatRequest(config.model(), listOf(ChatMessage("system", systemPrompt)) + history))
        return response.choices?.firstOrNull()?.message?.content?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The provider returned an empty response.")
    }

    /** Best-effort model listing for OpenAI-compatible `GET /models`; providers differ, failure is non-fatal in the UI. */
    suspend fun listModels(): List<String> {
        require(config.configured() || config.apiKey().isNotBlank()) { "Configure an AI API key in Settings first." }
        return api().listModels("Bearer ${config.apiKey()}").data?.mapNotNull { it.id.takeIf { id -> id.isNotBlank() } }.orEmpty()
    }
}
