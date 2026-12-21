package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.apiKeyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mars_jarvis_api_prefs"
)

enum class AiProviderPreference(val label: String) {
    AUTO("Auto (Recommended)"),
    GEMINI("Gemini"),
    OPENROUTER("OpenRouter");

    companion object {
        fun fromStored(value: String?): AiProviderPreference {
            return entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: AUTO
        }
    }
}

data class AiCredentialsSnapshot(
    val userGeminiKey: String? = null,
    val builtInGeminiKey: String? = null,
    val userOpenRouterKey: String? = null,
    val preferredProvider: AiProviderPreference = AiProviderPreference.AUTO,
    val openRouterModel: String = ApiKeyRepository.DEFAULT_OPENROUTER_MODEL,
    val customImageApiUrl: String = ""
) {
    val effectiveGeminiKey: String?
        get() = userGeminiKey?.takeIf { it.isNotBlank() } ?: builtInGeminiKey?.takeIf { it.isNotBlank() }

    val hasUserGeminiKey: Boolean
        get() = !userGeminiKey.isNullOrBlank()

    val hasOpenRouterKey: Boolean
        get() = !userOpenRouterKey.isNullOrBlank()
}

class ApiKeyRepository(private val context: Context) {

    val savedApiKeyFlow: Flow<String?> = context.apiKeyDataStore.data.map { prefs ->
        prefs[KEY_USER_GEMINI_API_KEY]?.trim()?.takeIf { it.isNotBlank() }
    }

    val savedOpenRouterKeyFlow: Flow<String?> = context.apiKeyDataStore.data.map { prefs ->
        prefs[KEY_USER_OPENROUTER_API_KEY]?.trim()?.takeIf { it.isNotBlank() }
    }

    val preferredProviderFlow: Flow<AiProviderPreference> = context.apiKeyDataStore.data.map { prefs ->
        AiProviderPreference.fromStored(prefs[KEY_PREFERRED_AI_PROVIDER])
    }

    val openRouterModelFlow: Flow<String> = context.apiKeyDataStore.data.map { prefs ->
        sanitizeFreeOpenRouterModel(prefs[KEY_OPENROUTER_MODEL])
    }

    val customImageApiUrlFlow: Flow<String> = context.apiKeyDataStore.data.map { prefs ->
        prefs[KEY_CUSTOM_IMAGE_API_URL]?.trim().orEmpty()
    }

    val credentialsFlow: Flow<AiCredentialsSnapshot> = context.apiKeyDataStore.data.map { prefs ->
        AiCredentialsSnapshot(
            userGeminiKey = prefs[KEY_USER_GEMINI_API_KEY]?.trim()?.takeIf { it.isNotBlank() },
            builtInGeminiKey = getBuiltInFallbackKey(),
            userOpenRouterKey = prefs[KEY_USER_OPENROUTER_API_KEY]?.trim()?.takeIf { it.isNotBlank() },
            preferredProvider = AiProviderPreference.fromStored(prefs[KEY_PREFERRED_AI_PROVIDER]),
            openRouterModel = sanitizeFreeOpenRouterModel(prefs[KEY_OPENROUTER_MODEL]),
            customImageApiUrl = prefs[KEY_CUSTOM_IMAGE_API_URL]?.trim().orEmpty()
        )
    }

    suspend fun getCredentialsSnapshot(): AiCredentialsSnapshot = credentialsFlow.first()

    suspend fun getSavedApiKey(): String? = savedApiKeyFlow.first()

    suspend fun hasSavedApiKey(): Boolean = !getSavedApiKey().isNullOrBlank()

    suspend fun getSavedOpenRouterKey(): String? = savedOpenRouterKeyFlow.first()

    suspend fun getPreferredProvider(): AiProviderPreference = preferredProviderFlow.first()

    suspend fun getOpenRouterModel(): String = openRouterModelFlow.first()

    suspend fun getCustomImageApiUrl(): String = customImageApiUrlFlow.first()

    fun getBuiltInFallbackKey(): String? = normalizeBuiltInKey(BuildConfig.GEMINI_API_KEY)

    suspend fun getEffectiveApiKey(): String? {
        val userSaved = getSavedApiKey()
        if (!userSaved.isNullOrBlank()) {
            return userSaved
        }
        return getBuiltInFallbackKey()
    }

    suspend fun saveApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        context.apiKeyDataStore.edit { prefs ->
            if (cleaned.isBlank()) {
                prefs.remove(KEY_USER_GEMINI_API_KEY)
            } else {
                prefs[KEY_USER_GEMINI_API_KEY] = cleaned
            }
        }
    }

    suspend fun clearApiKey() {
        context.apiKeyDataStore.edit { prefs ->
            prefs.remove(KEY_USER_GEMINI_API_KEY)
        }
    }

    suspend fun saveOpenRouterKey(rawKey: String) {
        val cleaned = rawKey.trim()
        context.apiKeyDataStore.edit { prefs ->
            if (cleaned.isBlank()) {
                prefs.remove(KEY_USER_OPENROUTER_API_KEY)
            } else {
                prefs[KEY_USER_OPENROUTER_API_KEY] = cleaned
            }
        }
    }

    suspend fun clearOpenRouterKey() {
        context.apiKeyDataStore.edit { prefs ->
            prefs.remove(KEY_USER_OPENROUTER_API_KEY)
        }
    }

    suspend fun savePreferredProvider(provider: AiProviderPreference) {
        context.apiKeyDataStore.edit { prefs ->
            prefs[KEY_PREFERRED_AI_PROVIDER] = provider.name
        }
    }

    suspend fun saveOpenRouterModel(modelName: String) {
        val sanitized = sanitizeFreeOpenRouterModel(modelName)
        context.apiKeyDataStore.edit { prefs ->
            prefs[KEY_OPENROUTER_MODEL] = sanitized
        }
    }

    suspend fun saveCustomImageApiUrl(rawUrl: String) {
        val cleaned = rawUrl.trim()
        context.apiKeyDataStore.edit { prefs ->
            if (cleaned.isBlank()) {
                prefs.remove(KEY_CUSTOM_IMAGE_API_URL)
            } else {
                prefs[KEY_CUSTOM_IMAGE_API_URL] = cleaned
            }
        }
    }

    companion object {
        val KEY_USER_GEMINI_API_KEY = stringPreferencesKey("user_gemini_api_key")
        val KEY_USER_OPENROUTER_API_KEY = stringPreferencesKey("user_openrouter_api_key")
        val KEY_PREFERRED_AI_PROVIDER = stringPreferencesKey("preferred_ai_provider")
        val KEY_OPENROUTER_MODEL = stringPreferencesKey("openrouter_model")
        val KEY_CUSTOM_IMAGE_API_URL = stringPreferencesKey("custom_image_api_url")

        const val DEFAULT_OPENROUTER_MODEL = "openrouter/free"
        private const val PLACEHOLDER_DEFAULT_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"

        val RECOMMENDED_OPENROUTER_FREE_MODELS = listOf(
            "openrouter/free",
            "google/gemma-4-31b-it:free",
            "google/gemma-4-26b-a4b-it:free",
            "meta/muse-ember-1.1:free",
            "nvidia/nemotron-3.5-lightning:free"
        )

        fun normalizeBuiltInKey(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank() || trimmed == PLACEHOLDER_DEFAULT_KEY) return null
            return trimmed
        }

        fun sanitizeFreeOpenRouterModel(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank()) return DEFAULT_OPENROUTER_MODEL
            // Block removed/paid llama-3.1-8b-instruct:free
            if (trimmed.equals("meta-llama/llama-3.1-8b-instruct:free", ignoreCase = true)) {
                return DEFAULT_OPENROUTER_MODEL
            }
            if (trimmed == DEFAULT_OPENROUTER_MODEL || trimmed.endsWith(":free")) {
                return trimmed
            }
            return "$trimmed:free"
        }
    }
}
