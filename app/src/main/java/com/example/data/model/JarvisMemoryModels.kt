package com.example.data.model

import com.squareup.moshi.JsonClass
import java.util.UUID

@JsonClass(generateAdapter = true)
data class JarvisMemoryData(
    val schemaVersion: String = "2.0.0",
    val lastUpdated: Long = System.currentTimeMillis(),
    val notes: List<JarvisNote> = emptyList(),
    val tasks: List<JarvisTask> = emptyList(),
    val research: List<ResearchItem> = emptyList(),
    val settings: JarvisSettings = JarvisSettings(),
    val conversations: List<ConversationEntry> = emptyList(),
    val universalHistory: List<UniversalCommandRun> = emptyList(),
    val contextSteps: List<ContextStepMemory> = emptyList(),
    val learnedCommands: List<LearnedCommandSkill> = emptyList()
)

@JsonClass(generateAdapter = true)
data class JarvisNote(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val content: String,
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

enum class TaskPriority(val label: String, val sortRank: Int) {
    CRITICAL("Critical", 0),
    HIGH("High", 1),
    MEDIUM("Medium", 2),
    LOW("Low", 3)
}

@JsonClass(generateAdapter = true)
data class JarvisTask(
    val id: String = UUID.randomUUID().toString().take(8),
    val title: String,
    val priority: TaskPriority = TaskPriority.MEDIUM,
    val completed: Boolean = false,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@JsonClass(generateAdapter = true)
data class ResearchItem(
    val id: String = UUID.randomUUID().toString().take(8),
    val topic: String,
    val summary: String,
    val sourceTag: String = "Phase 2",
    val createdAt: Long = System.currentTimeMillis()
)

enum class AssistantVoicePersona(val label: String) {
    MARS("Mars - Deep Male"),
    LUNA("Luna - Soft Female");

    companion object {
        fun fromStored(value: String?): AssistantVoicePersona {
            return entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: MARS
        }
    }
}

enum class AutoChatAppScope(val label: String) {
    WHATSAPP("WhatsApp"),
    TELEGRAM("Telegram"),
    INSTAGRAM("Instagram"),
    ALL_APPS("All Apps");

    companion object {
        fun fromStored(value: String?): AutoChatAppScope {
            val clean = value?.trim().orEmpty()
            return entries.firstOrNull {
                it.name.equals(clean, ignoreCase = true) || it.label.equals(clean, ignoreCase = true)
            } ?: ALL_APPS
        }
    }
}

@JsonClass(generateAdapter = true)
data class JarvisSettings(
    val operatorName: String = "Tony",
    val wakeWord: String = "tony",
    val continuousListening: Boolean = true,
    val voiceMuted: Boolean = false,
    val speechRate: Float = 0.95f,
    val speechPitch: Float = 1.0f,
    val activeVoicePersona: String = AssistantVoicePersona.MARS.name,
    val marsVoiceName: String = "",
    val lunaVoiceName: String = "",
    val autoConfirmSafeActions: Boolean = true,
    val ownerMode: Boolean = true,
    val floatingOrbEnabled: Boolean = true,
    val hasPromptedOverlayPermission: Boolean = false,
    val autoMessageAlert: Boolean = true,
    val autoStorageScan: Boolean = false,
    val showMousePointer: Boolean = true,
    val showExplainHighlight: Boolean = true,
    val explainAutoScroll: Boolean = true,
    val autoChatAppScope: String = AutoChatAppScope.ALL_APPS.name,
    val autoChatReplyToAllInGroup: Boolean = false
)

@JsonClass(generateAdapter = true)
data class ConversationEntry(
    val id: String = UUID.randomUUID().toString().take(8),
    val command: String,
    val response: String,
    val intent: String,
    val source: String = "VOICE",
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class ContextStepMemory(
    val stepDescription: String,
    val verb: String,
    val target: String,
    val value: String = "",
    val activePackage: String = "",
    val outcome: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class UniversalCommandRun(
    val id: String = UUID.randomUUID().toString().take(8),
    val command: String,
    val stepDescriptions: List<String> = emptyList(),
    val completedSteps: Int = 0,
    val totalSteps: Int = 0,
    val status: String = "COMPLETED",
    val timestamp: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class LearnedActionStep(
    val stepNumber: Int,
    val verb: String,
    val target: String,
    val value: String = "",
    val description: String
)

@JsonClass(generateAdapter = true)
data class LearnedCommandSkill(
    val id: String = UUID.randomUUID().toString().take(8),
    val triggerCommand: String,
    val summary: String,
    val steps: List<LearnedActionStep> = emptyList(),
    val sourceVideoName: String = "",
    val videoDurationMs: Long = 0L,
    val framesAnalyzed: Int = 0,
    val timesExecuted: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
