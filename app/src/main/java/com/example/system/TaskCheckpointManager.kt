package com.example.system

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicReference

private val Context.taskCheckpointDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mars_jarvis_task_checkpoints"
)

@JsonClass(generateAdapter = true)
data class TaskCheckpoint(
    val planId: String,
    val rawCommand: String,
    val lastCompletedStepIndex: Int,
    val nextStepIndex: Int,
    val totalSteps: Int,
    val targetAppName: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Pure JVM-testable checkpoint & loading-retry policy for multi-step app automation.
 * Checkpoints are always silent (never announced aloud).
 */
object TaskCheckpointHelper {
    const val LOAD_POLL_INTERVAL_MS = 500L
    const val LOAD_POLL_TIMEOUT_MS = 10_000L
    const val MAX_STEP_RETRIES = 5
    const val RETRY_DELAY_MS = 1_000L
    const val FALLBACK_EXTRA_WAIT_MS = 2_000L
    const val BACKGROUND_WAIT_INTERVAL_MS = 2_500L

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(TaskCheckpoint::class.java)

    fun serialize(checkpoint: TaskCheckpoint): String = adapter.toJson(checkpoint)

    fun deserialize(rawJson: String?): TaskCheckpoint? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching { adapter.fromJson(rawJson) }.getOrNull()
    }

    fun advanceCheckpoint(
        planId: String,
        rawCommand: String,
        completedStepIndex: Int,
        totalSteps: Int,
        targetAppName: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): TaskCheckpoint {
        val safeCompleted = completedStepIndex.coerceAtLeast(0)
        val safeTotal = totalSteps.coerceAtLeast(safeCompleted + 1)
        val next = (safeCompleted + 1).coerceAtMost(safeTotal)
        return TaskCheckpoint(
            planId = planId,
            rawCommand = rawCommand,
            lastCompletedStepIndex = safeCompleted,
            nextStepIndex = next,
            totalSteps = safeTotal,
            targetAppName = targetAppName.trim(),
            updatedAtMs = nowMs
        )
    }

    /**
     * Always resumes strictly at the next uncompleted step — never restarts from Step 1 (index 0)
     * when earlier steps have already succeeded.
     */
    fun resumeIndexFor(checkpoint: TaskCheckpoint?): Int {
        if (checkpoint == null) return 0
        return checkpoint.nextStepIndex.coerceIn(0, checkpoint.totalSteps.coerceAtLeast(0))
    }

    fun shouldSpeakCalmWaitingMessage(alreadySpokenForStep: Boolean): Boolean = !alreadySpokenForStep

    fun calmWaitingMessage(appName: String): String {
        val label = appName.trim().ifBlank { "The app" }
        return "$label is still loading, I will wait a moment and try again."
    }
}

/**
 * Persists the current multi-step automation checkpoint silently using DataStore Preferences,
 * backed by an in-memory reference for zero-latency step transitions.
 */
class TaskCheckpointManager(private val context: Context) {

    private val keyActiveCheckpoint = stringPreferencesKey("active_task_checkpoint_json")
    private val inMemoryCache = AtomicReference<TaskCheckpoint?>(null)

    suspend fun saveSilent(checkpoint: TaskCheckpoint) {
        inMemoryCache.set(checkpoint)
        val encoded = TaskCheckpointHelper.serialize(checkpoint)
        runCatching {
            context.taskCheckpointDataStore.edit { prefs ->
                prefs[keyActiveCheckpoint] = encoded
            }
        }
    }

    suspend fun load(): TaskCheckpoint? {
        inMemoryCache.get()?.let { return it }
        val loaded = runCatching {
            context.taskCheckpointDataStore.data
                .map { prefs -> TaskCheckpointHelper.deserialize(prefs[keyActiveCheckpoint]) }
                .first()
        }.getOrNull()
        inMemoryCache.set(loaded)
        return loaded
    }

    suspend fun clearSilent() {
        inMemoryCache.set(null)
        runCatching {
            context.taskCheckpointDataStore.edit { prefs ->
                prefs.remove(keyActiveCheckpoint)
            }
        }
    }
}
