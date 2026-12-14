package com.example.ai

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.repository.ApiKeyRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JarvisAiPlanner"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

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

    private val actionSchema = Schema.obj(
        properties = mapOf(
            "type" to Schema.enumeration(
                values = listOf(
                    "NONE",
                    "CREATE_NOTE",
                    "SEARCH_NOTES",
                    "DELETE_NOTE",
                    "ADD_TASK",
                    "COMPLETE_TASK",
                    "DELETE_TASK",
                    "ADD_RESEARCH",
                    "OPEN_APP",
                    "FLASHLIGHT",
                    "SET_VOLUME",
                    "MEDIA_CONTROL",
                    "SET_ALARM",
                    "SET_TIMER",
                    "CALENDAR_EVENT",
                    "DIAL_CALL",
                    "SEND_SMS",
                    "SEND_EMAIL",
                    "WEB_SEARCH",
                    "OPEN_URL",
                    "MAPS_NAVIGATE",
                    "OPEN_CAMERA",
                    "OPEN_SETTINGS",
                    "COPY_CLIPBOARD",
                    "ACCESSIBILITY_ACTION",
                    "NOTIFICATION_ACTION",
                    "NAVIGATE_TAB"
                ),
                description = "The action identifier to execute on the Android device or Jarvis memory."
            ),
            "stringArg1" to Schema.string(description = "Primary string argument (app name, note content, task title, query, recipient, phone number, url, panel, accessibility sub-action, or tab name)."),
            "stringArg2" to Schema.string(description = "Secondary string argument (task priority CRITICAL/HIGH/MEDIUM/LOW, SMS/email body, subject, flashlight on/off/toggle, volume stream media/ring/alarm, or accessibility target text)."),
            "stringArg3" to Schema.string(description = "Tertiary string argument (email body or volume direction up/down/mute/max)."),
            "intArg1" to Schema.integer(description = "Primary integer argument (alarm hour 0-23, timer seconds, or volume percent 0-100)."),
            "intArg2" to Schema.integer(description = "Secondary integer argument (alarm minute 0-59)."),
            "boolArg" to Schema.boolean(description = "Boolean flag (true for navigation in Maps or video mode in Camera).")
        ),
        optionalProperties = listOf(
            "stringArg1",
            "stringArg2",
            "stringArg3",
            "intArg1",
            "intArg2",
            "boolArg"
        )
    )

    private val planSchema = Schema.obj(
        properties = mapOf(
            "spokenResponse" to Schema.string(
                description = "Concise, helpful Jarvis response to speak aloud and display to the operator."
            ),
            "actions" to Schema.array(
                items = actionSchema,
                description = "Ordered list of actions to execute on the phone or in Jarvis memory."
            )
        )
    )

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
        - If the user asks a general knowledge question or chats without needing a device action, return actions = [{"type":"NONE"}] and answer clearly in spokenResponse.
    """.trimIndent()

    private val systemPrompt = content("system") {
        text(systemPromptText)
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = planSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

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
                maxTokens = 4096,
                firebaseBuiltInFallback = {
                    runWithFallback { model ->
                        val buffer = StringBuilder()
                        model.generateContentStream(contextPrompt).collect { chunk ->
                            val delta = chunk.text
                            if (!delta.isNullOrEmpty()) {
                                buffer.append(delta)
                            }
                        }
                        buffer.toString()
                    }
                }
            )
        } else {
            val key = ApiKeyRepository.normalizeBuiltInKey(BuildConfig.GEMINI_API_KEY)
            if (key != null) {
                DirectGeminiClient.generateContentWithKey(
                    apiKey = key,
                    systemInstruction = systemPromptText,
                    userText = contextPrompt,
                    responseMimeType = "application/json",
                    maxOutputTokens = 4096
                )
            } else {
                runWithFallback { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(contextPrompt).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            buffer.append(delta)
                        }
                    }
                    buffer.toString()
                }
            }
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

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }
}
