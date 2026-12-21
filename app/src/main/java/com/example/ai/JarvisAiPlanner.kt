package com.example.ai

import android.content.Context
import com.example.BuildConfig
import com.example.data.repository.ApiKeyRepository
import org.json.JSONObject

data class PlannedAction(
    val type: String,
    val stringArg1: String = "",
    val stringArg2: String = "",
    val stringArg3: String = "",
    val intArg1: Int = 0,
    val intArg2: Int = 0,
    val boolArg: Boolean = false
)

data class JarvisAiPlan(
    val spokenResponse: String,
    val actions: List<PlannedAction>
)

class JarvisAiPlanner(context: Context? = null) {

    private val aiManager = context?.applicationContext?.let { AiManager.getInstance(it) }

    private val systemPromptText = """
        You are Mars Jarvis, an intelligent personal Android AI OS.
        Translate the operator's natural-language request into concrete actions using the JSON schema.
        Action parameter rules:
        - CREATE_NOTE: stringArg1 = note text
        - SEARCH_NOTES: stringArg1 = search query
        - DELETE_NOTE: stringArg1 = matching title/content or "last"
        - ADD_TASK: stringArg1 = task title, stringArg2 = CRITICAL | HIGH | MEDIUM | LOW
        - COMPLETE_TASK: stringArg1 = matching task title
        - DELETE_TASK: stringArg1 = matching task title
        - ADD_RESEARCH: stringArg1 = topic/summary
        - OPEN_APP: stringArg1 = installed app name (pick closest match from installed apps list)
        - FLASHLIGHT: stringArg2 = "on" | "off" | "toggle"
        - SET_VOLUME: stringArg2 = "media" | "ring" | "alarm", intArg1 = 0..100 (if percentage given) or stringArg3 = "up"|"down"|"mute"|"max"
        - MEDIA_CONTROL: stringArg1 = "play_pause"|"play"|"pause"|"next"|"previous"|"stop"
        - SET_ALARM: intArg1 = hour (0-23), intArg2 = minute (0-59), stringArg1 = label
        - SET_TIMER: intArg1 = total seconds, stringArg1 = label
        - CALENDAR_EVENT: stringArg1 = title, stringArg2 = description
        - DIAL_CALL: stringArg1 = phone number
        - SEND_SMS: stringArg1 = phone/recipient, stringArg2 = message body
        - SEND_EMAIL: stringArg1 = email, stringArg2 = subject, stringArg3 = body
        - WEB_SEARCH: stringArg1 = search query
        - OPEN_URL: stringArg1 = url
        - MAPS_NAVIGATE: stringArg1 = destination/place, boolArg = true for turn-by-turn navigation, false to view on map
        - OPEN_CAMERA: boolArg = true for video, false for photo
        - OPEN_SETTINGS: stringArg1 = wifi|internet|bluetooth|display|sound|battery|location|accessibility|notifications|assistant|main
        - COPY_CLIPBOARD: stringArg1 = text to copy
        - ACCESSIBILITY_ACTION: stringArg1 = read_screen|click_text|scroll_down|scroll_up|type_text|back|home|recents|notifications|quick_settings|lock_screen, stringArg2 = target text or text to type
        - NOTIFICATION_ACTION: stringArg1 = read|dismiss_all
        - NAVIGATE_TAB: stringArg1 = HOME|DEVICE|MEMORY|TASKS|VOICE|SETTINGS
        - Return JSON: {"spokenResponse": "...", "actions": [{"type": "...", "stringArg1": "", "stringArg2": "", "stringArg3": "", "intArg1": 0, "intArg2": 0, "boolArg": false}]}.
        - If the user asks a general knowledge question or chats without needing a device action, return actions = [{"type":"NONE"}] and answer clearly in spokenResponse.
    """.trimIndent()

    suspend fun planCommand(
        userPrompt: String,
        installedAppsSample: List<String>,
        accessibilityEnabled: Boolean,
        notificationAccessEnabled: Boolean,
        notesCount: Int,
        pendingTasksCount: Int
    ): JarvisAiPlan {
        val contextPrompt = """
            Operator Request: $userPrompt
            Device Context:
            - Accessibility Automation Enabled: $accessibilityEnabled
            - Notification Listener Enabled: $notificationAccessEnabled
            - Saved Notes: $notesCount, Pending Tasks: $pendingTasksCount
            - Installed Apps (sample): ${installedAppsSample.take(40).joinToString(", ")}
        """.trimIndent()

        val rawJson = if (aiManager != null) {
            aiManager.generateWithProviderRouting(
                systemPrompt = systemPromptText,
                userMessage = contextPrompt,
                responseMimeType = "application/json",
                maxTokens = 4096
            )
        } else {
            val key = ApiKeyRepository.normalizeBuiltInKey(BuildConfig.GEMINI_API_KEY)
                ?: throw IllegalStateException("No Gemini API key configured. Add your Gemini or OpenRouter key in System Settings.")
            DirectGeminiClient.generateContentWithKey(
                apiKey = key,
                systemInstruction = systemPromptText,
                userText = contextPrompt,
                responseMimeType = "application/json",
                maxOutputTokens = 4096
            )
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("AI planner returned an empty response.")
        }

        val root = JSONObject(rawJson)
        val spoken = root.optString("spokenResponse").ifBlank { "Executing request." }
        val actionsArray = root.optJSONArray("actions")
        val actions = mutableListOf<PlannedAction>()
        if (actionsArray != null) {
            for (i in 0 until actionsArray.length()) {
                val obj = actionsArray.optJSONObject(i) ?: continue
                val type = obj.optString("type", "NONE")
                if (type == "NONE") continue
                actions.add(
                    PlannedAction(
                        type = type,
                        stringArg1 = obj.optString("stringArg1", ""),
                        stringArg2 = obj.optString("stringArg2", ""),
                        stringArg3 = obj.optString("stringArg3", ""),
                        intArg1 = obj.optInt("intArg1", 0),
                        intArg2 = obj.optInt("intArg2", 0),
                        boolArg = obj.optBoolean("boolArg", false)
                    )
                )
            }
        }
        return JarvisAiPlan(spokenResponse = spoken, actions = actions)
    }
}
