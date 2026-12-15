package com.example.ai

import android.content.Context
import android.util.Log
import com.example.data.model.ContextStepMemory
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
import java.util.UUID

private const val TAG = "UniversalCommandPlanner"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

enum class UniversalVerb {
    OPEN,
    CLOSE,
    GO_TO,
    TAP,
    CLICK,
    PRESS,
    SCROLL_UP,
    SCROLL_DOWN,
    SCROLL_LEFT,
    SCROLL_RIGHT,
    SWIPE,
    TYPE,
    SEARCH,
    SEND,
    LIKE,
    FOLLOW,
    PLAY,
    PAUSE,
    NEXT,
    PREVIOUS,
    BACK,
    HOME,
    LOCK,
    SCREENSHOT,
    TURN_ON,
    TURN_OFF,
    INCREASE,
    DECREASE,
    CALL,
    MESSAGE,
    POST,
    COMMENT,
    SHARE,
    SAVE,
    DELETE,
    PAY,
    CREATE_NOTE,
    ADD_TASK,
    SET_ALARM,
    SET_TIMER,
    WEB_SEARCH,
    NAVIGATE_MAPS
}

enum class PlanStepStatus {
    PENDING,
    RUNNING,
    AWAITING_CONFIRMATION,
    RECOVERY_NEEDED,
    DONE,
    SKIPPED,
    FAILED
}

data class UniversalPlanStep(
    val id: String = UUID.randomUUID().toString().take(8),
    val stepNumber: Int,
    val verb: UniversalVerb,
    val target: String,
    val value: String = "",
    val description: String,
    val isDangerous: Boolean = false,
    val status: PlanStepStatus = PlanStepStatus.PENDING,
    val statusNote: String = ""
)

data class UniversalExecutionPlan(
    val id: String = UUID.randomUUID().toString().take(8),
    val rawCommand: String,
    val summary: String,
    val steps: List<UniversalPlanStep>
)

class UniversalCommandPlanner(context: Context) {

    private val appContext = context.applicationContext
    private val aiManager = AiManager.getInstance(appContext)

    private val stepSchema = Schema.obj(
        properties = mapOf(
            "stepNumber" to Schema.integer(description = "1-based sequential order."),
            "verb" to Schema.enumeration(
                values = UniversalVerb.entries.map { it.name },
                description = "Canonical Universal Action Library verb."
            ),
            "target" to Schema.string(description = "Target app name, UI element, setting, recipient, phone number, search query, or media target."),
            "value" to Schema.string(description = "Optional value such as typed text, message body, volume amount, or timer seconds."),
            "description" to Schema.string(description = "Short human-readable checklist step label."),
            "isDangerous" to Schema.boolean(description = "True ONLY for Delete, Send Money/Pay, Post publicly/Send to group, or Factory Reset/Wipe data. False for 1-on-1 messages, calls, follow, open, search, play, etc.")
        ),
        optionalProperties = listOf("value")
    )

    private val planSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "Concise 1-sentence summary of the multi-step plan."),
            "steps" to Schema.array(
                items = stepSchema,
                description = "Ordered numbered steps to complete the user's request."
            )
        )
    )

    private val systemPromptText = """
        You are Mars Jarvis Universal Multi-Command Planner v2.
        ALL summaries and step descriptions MUST be written in clear, professional English ONLY (no Pidgin, no slang).
        Break ANY single or multi-step user command into a clean sequential checklist plan that works across ANY Android app (TikTok, WhatsApp, Instagram, YouTube, Facebook, Chrome, Settings, Gallery, Camera, Spotify, etc.).

        Rules:
        1. Use ONLY the UniversalVerb enum values.
        2. Map natural language dynamically to the closest app, screen target, or system toggle:
           - "open tiktok, go to profile, scroll, like first video, go home, lock phone" ->
             1: OPEN target="TikTok"
             2: GO_TO target="Profile"
             3: SCROLL_DOWN target="feed"
             4: LIKE target="first video heart"
             5: HOME target="home"
             6: LOCK target="phone"
           - "open whatsapp, search John, send 'hello', go home" ->
             1: OPEN target="WhatsApp"
             2: SEARCH target="John"
             3: TAP target="John"
             4: SEND target="Send" value="hello" (isDangerous=false)
             5: HOME target="home"
           - "turn on wifi, open youtube, search Davido, play second video, increase volume" ->
             1: TURN_ON target="wifi"
             2: OPEN target="YouTube"
             3: SEARCH target="YouTube" value="Davido"
             4: PLAY target="second video"
             5: INCREASE target="volume"
           - "call Mom" or "dial star 123 hash" ->
             1: CALL target="Mom" (or target="*123#" — convert spoken "star" -> "*", "hash"/"hashtag"/"pound" -> "#")
           - Always keep positional descriptors intact in PLAY/OPEN/TAP target (e.g. "first video", "second video", "third result") so the step executor waits for loading and selects the exact position!
           - If user is currently inside an active app (Active App Package) and says "leave this app, do X on WhatsApp, and come back" (or "come back"): finish the steps in WhatsApp, then add a final OPEN step targeting the Active App Package name so Mars returns the user seamlessly!
           - "uninstall whatsapp" -> 1: DELETE target="uninstall WhatsApp" value="uninstall" description="Uninstall WhatsApp"
           - "delete this message" -> 1: DELETE target="Delete" description="Delete this message"
        3. Resolve pronouns like "it", "that", "first one", "him", "her" using the provided recent 8 Working Memory steps!
        4. Mark isDangerous=true ONLY for these 4 dangerous actions: (1) DELETE data/files/notes/tasks or uninstall apps, (2) PAY / send money, (3) POST publicly / send to group/broadcast, (4) factory reset / wipe data. Mark isDangerous=false for ALL normal actions including 1-on-1 SEND, MESSAGE, CALL, FOLLOW, OPEN, GO_TO, TAP, CLICK, SCROLL_*, SWIPE, SEARCH, LIKE, PLAY, PAUSE, NEXT, PREVIOUS, BACK, HOME, SCREENSHOT, TURN_ON, TURN_OFF, INCREASE, DECREASE, CREATE_NOTE, ADD_TASK, SET_ALARM, SET_TIMER.
        5. For TURN_ON / TURN_OFF: target should be flashlight, wifi, bluetooth, location, battery, sound, or display.
        6. For SET_TIMER: put total seconds in value (e.g., "300" for 5 minutes) and label in target.
        7. For SET_ALARM: put "HH:MM" (24h) in value and label in target.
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

    suspend fun createPlan(
        command: String,
        installedApps: List<String>,
        recentContext: List<ContextStepMemory>,
        activePackage: String,
        screenLines: List<String>,
        contactsSummary: String = ""
    ): UniversalExecutionPlan {
        val contextBlock = if (recentContext.isEmpty()) {
            "None yet."
        } else {
            recentContext.takeLast(8).mapIndexed { idx, step ->
                "${idx + 1}. [${step.verb}] target='${step.target}' value='${step.value}' app='${step.activePackage}' -> ${step.outcome}"
            }.joinToString("\n")
        }

        val installedKnowledge = InstalledAppKnowledgeBase.buildInstalledAppsKnowledgePrompt(
            context = appContext,
            installedLabels = installedApps
        )

        val promptText = """
            User Command: $command
            Active App Package: ${activePackage.ifBlank { "unknown" }}
            Visible Screen Text Sample: ${screenLines.take(25).joinToString(" | ").ifBlank { "unavailable" }}
            Saved Contacts Sample: ${contactsSummary.ifBlank { "none loaded" }}
            $installedKnowledge
            Working Memory (Last 8 Steps):
            $contextBlock
        """.trimIndent()

        val rawJson = aiManager.generateWithProviderRouting(
            systemPrompt = systemPromptText,
            userMessage = promptText,
            responseMimeType = "application/json",
            responseSchemaJson = planRestSchema,
            maxTokens = 4096,
            firebaseBuiltInFallback = {
                runWithFallback { model ->
                    val buffer = StringBuilder()
                    model.generateContentStream(promptText).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            buffer.append(delta)
                        }
                    }
                    buffer.toString()
                }
            }
        )

        if (rawJson.isBlank()) {
            throw IllegalStateException("Universal planner returned an empty response.")
        }

        val root = JSONObject(rawJson)
        val summary = root.optString("summary").ifBlank { "Executing command plan." }
        val stepsArr = root.optJSONArray("steps")
        val steps = mutableListOf<UniversalPlanStep>()

        if (stepsArr != null) {
            for (i in 0 until stepsArr.length()) {
                val obj = stepsArr.optJSONObject(i) ?: continue
                val verbStr = obj.optString("verb", "TAP").uppercase()
                val verb = runCatching { UniversalVerb.valueOf(verbStr) }.getOrDefault(UniversalVerb.TAP)
                val target = obj.optString("target", "").trim()
                val value = obj.optString("value", "").trim()
                val desc = obj.optString("description", "${verb.name} $target").trim()
                val candidateStep = UniversalPlanStep(
                    stepNumber = obj.optInt("stepNumber", i + 1),
                    verb = verb,
                    target = target,
                    value = value,
                    description = desc,
                    isDangerous = false
                )
                steps.add(candidateStep.copy(isDangerous = AiManager.isStrictlyDangerousAction(candidateStep)))
            }
        }

        return UniversalExecutionPlan(
            rawCommand = command,
            summary = summary,
            steps = steps
        )
    }

    suspend fun answerOrPlanWithGeneralBrain(
        userMessage: String,
        installedApps: List<String>,
        recentContext: List<ContextStepMemory>,
        activePackage: String,
        screenTextLines: List<String>,
        operatorName: String,
        notesSummary: String,
        tasksSummary: String,
        contactsSummary: String = "",
        ownerMode: Boolean = true
    ): AssistantBrainResponse {
        return aiManager.askGeneralAssistant(
            userMessage = userMessage,
            installedApps = installedApps,
            recentContext = recentContext,
            activePackage = activePackage,
            screenTextLines = screenTextLines,
            operatorName = operatorName,
            notesSummary = notesSummary,
            tasksSummary = tasksSummary,
            contactsSummary = contactsSummary,
            ownerMode = ownerMode,
            firebaseBuiltInFallback = { sysPrompt, userPrompt ->
                val freeModel = Firebase.ai.generativeModel(
                    modelName = "gemini-3.5-flash-lite",
                    systemInstruction = content("system") { text(sysPrompt) },
                    generationConfig = generationConfig {
                        maxOutputTokens = 2048
                        thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                    }
                )
                val buf = StringBuilder()
                withTimeout(PRIMARY_TIMEOUT_MS) {
                    freeModel.generateContentStream(userPrompt).collect { chunk ->
                        chunk.text?.let { buf.append(it) }
                    }
                }
                buf.toString()
            }
        )
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary planner timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary planner transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private val planRestSchema: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("summary", JSONObject().put("type", "STRING"))
                    put(
                        "steps",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "OBJECT")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("stepNumber", JSONObject().put("type", "INTEGER"))
                                            put(
                                                "verb",
                                                JSONObject().apply {
                                                    put("type", "STRING")
                                                    put("enum", org.json.JSONArray(UniversalVerb.entries.map { it.name }))
                                                }
                                            )
                                            put("target", JSONObject().put("type", "STRING"))
                                            put("value", JSONObject().put("type", "STRING"))
                                            put("description", JSONObject().put("type", "STRING"))
                                            put("isDangerous", JSONObject().put("type", "BOOLEAN"))
                                        }
                                    )
                                    put(
                                        "required",
                                        org.json.JSONArray(listOf("stepNumber", "verb", "target", "description", "isDangerous"))
                                    )
                                }
                            )
                        }
                    )
                }
            )
            put("required", org.json.JSONArray(listOf("summary", "steps")))
        }
    }

    companion object {
        val DANGEROUS_VERBS = setOf(
            UniversalVerb.POST,
            UniversalVerb.DELETE,
            UniversalVerb.PAY
        )
    }
}
