package com.kbot.app.ai

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

data class ChatMessage(val role: String, val content: String)
data class ChatRequest(val model: String, val messages: List<ChatMessage>, val temperature: Double = 0.7, @SerializedName("max_tokens") val maxTokens: Int = 700)
data class ChatResponse(val choices: List<Choice> = emptyList()) { data class Choice(val message: ChatMessage) }
interface ChatApi { @POST("chat/completions") suspend fun complete(@Header("Authorization") authorization: String, @Body request: ChatRequest): ChatResponse }

class OpenAiCompatibleClient(private val config: ProviderConfigStore) {
    suspend fun reply(systemPrompt: String, history: List<ChatMessage>): String {
        require(config.configured()) { "Configure an AI API key and model in Settings first." }
        val base = config.baseUrl().trimEnd('/') + "/"
        val api = Retrofit.Builder().baseUrl(base).client(
            OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).build()
        ).addConverterFactory(GsonConverterFactory.create()).build().create(ChatApi::class.java)
        val response = api.complete("Bearer ${config.apiKey()}", ChatRequest(config.model(), listOf(ChatMessage("system", systemPrompt)) + history))
        return response.choices.firstOrNull()?.message?.content?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The provider returned an empty response.")
    }
}
