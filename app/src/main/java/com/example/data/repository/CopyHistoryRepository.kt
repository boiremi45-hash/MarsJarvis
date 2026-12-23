package com.example.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.copyHistoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mars_jarvis_copy_history"
)

data class CopyHistoryEntry(
    val id: String = UUID.randomUUID().toString().take(8),
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Local-only storage for the last 20 copied clipboard items.
 * Stored strictly on-device in DataStore Preferences (no Firebase, no cloud).
 */
class CopyHistoryRepository(private val context: Context) {

    val historyFlow: Flow<List<CopyHistoryEntry>> = context.copyHistoryDataStore.data.map { prefs ->
        decodeEntries(prefs[KEY_HISTORY_JSON].orEmpty())
    }

    suspend fun getHistory(): List<CopyHistoryEntry> = historyFlow.first()

    suspend fun addEntry(rawText: String) {
        val cleaned = rawText
        if (cleaned.isBlank()) return
        context.copyHistoryDataStore.edit { prefs ->
            val current = decodeEntries(prefs[KEY_HISTORY_JSON].orEmpty()).toMutableList()
            current.removeAll { it.text == cleaned }
            current.add(
                0,
                CopyHistoryEntry(
                    id = UUID.randomUUID().toString().take(8),
                    text = cleaned.take(MAX_ITEM_CHARS),
                    timestamp = System.currentTimeMillis()
                )
            )
            val trimmed = current.take(MAX_HISTORY_ITEMS)
            prefs[KEY_HISTORY_JSON] = encodeEntries(trimmed)
        }
    }

    suspend fun clearHistory() {
        context.copyHistoryDataStore.edit { prefs ->
            prefs.remove(KEY_HISTORY_JSON)
        }
    }

    private fun encodeEntries(items: List<CopyHistoryEntry>): String {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("text", item.text)
                    put("timestamp", item.timestamp)
                }
            )
        }
        return arr.toString()
    }

    private fun decodeEntries(rawJson: String): List<CopyHistoryEntry> {
        if (rawJson.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val text = obj.optString("text", "")
                    if (text.isNotEmpty()) {
                        add(
                            CopyHistoryEntry(
                                id = obj.optString("id", UUID.randomUUID().toString().take(8)),
                                text = text,
                                timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        const val MAX_HISTORY_ITEMS = 20
        private const val MAX_ITEM_CHARS = 8_000
        private val KEY_HISTORY_JSON = stringPreferencesKey("copy_history_json_v1")
    }
}
