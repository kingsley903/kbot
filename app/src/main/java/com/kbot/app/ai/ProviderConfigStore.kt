package com.kbot.app.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** API credentials are stored in Android Keystore-backed encrypted preferences. */
class ProviderConfigStore(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "kbot_secure_provider_config",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun save(baseUrl: String, model: String, apiKey: String) {
        prefs.edit().putString("base_url", baseUrl.trim()).putString("model", model.trim())
            .putString("api_key", apiKey).apply()
    }
    fun baseUrl(): String = prefs.getString("base_url", "https://api.openai.com/v1") ?: "https://api.openai.com/v1"
    fun model(): String = prefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini"
    fun apiKey(): String = prefs.getString("api_key", "") ?: ""
    fun configured(): Boolean = apiKey().isNotBlank() && model().isNotBlank()
    fun clear() { prefs.edit().clear().apply() }
}
