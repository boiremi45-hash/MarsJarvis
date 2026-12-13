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

class ApiKeyRepository(private val context: Context) {

    val savedApiKeyFlow: Flow<String?> = context.apiKeyDataStore.data.map { prefs ->
        prefs[KEY_USER_GEMINI_API_KEY]?.trim()?.takeIf { it.isNotBlank() }
    }

    suspend fun getSavedApiKey(): String? {
        return savedApiKeyFlow.first()
    }

    suspend fun hasSavedApiKey(): Boolean {
        return !getSavedApiKey().isNullOrBlank()
    }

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

    companion object {
        val KEY_USER_GEMINI_API_KEY = stringPreferencesKey("user_gemini_api_key")
        private const val PLACEHOLDER_DEFAULT_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"

        fun normalizeBuiltInKey(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isBlank() || trimmed == PLACEHOLDER_DEFAULT_KEY) return null
            return trimmed
        }
    }
}
