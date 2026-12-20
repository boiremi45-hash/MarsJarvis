package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.ContextStepMemory
import com.example.data.model.ConversationEntry
import com.example.data.repository.AiProviderPreference
import com.example.data.repository.ApiKeyRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AiManager"
private const val FIRST_ATTEMPT_TIMEOUT_MS = 4_000L
private const val RETRY_STREAM_FIRST_TOKEN_TIMEOUT_MS = 12_000L
private const val RETRY_NON_STREAM_TIMEOUT_MS = 16_000L

private class FirstTokenTimeoutException : Exception("AI did not respond within 4 seconds.")

data class AssistantBrainResponse(
    val spokenReply: String,
    val steps: List<UniversalPlanStep> = emptyList(),
    val providerUsed: String = "Gemini",
    val fromCache: Boolean = false
)

class AiManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    val apiKeyRepository = ApiKeyRepository(appContext)
    val responseCache = AiResponseCache()

    private val _activeProviderStatus = MutableStateFlow("Using Gemini")
    val activeProviderStatus: StateFlow<String> = _activeProviderStatus.asStateFlow()

    suspend fun tryGetCachedResponse(
        userMessage: String,
        isScreenQuestion: Boolean = false,
        hasPronounReference: Boolean = false,
        hasScreenBitmap: Boolean = false
    ): AssistantBrainResponse? {
        if (AiResponseCacheHelper.shouldBypassCache(
                rawPrompt = userMessage,
                isScreenQuestion = isScreenQuestion || hasScreenBitmap,
                hasPronounReference = hasPronounReference
            )
        ) {
            return null
        }
        return withContext(Dispatchers.Default) {
            withTimeoutOrNull(AiResponseCacheHelper.CACHE_LOOKUP_TIMEOUT_MS) {
                val cached = responseCache.get(userMessage) ?: return@withTimeoutOrNull null
                AssistantBrainResponse(
                    spokenReply = cached.answer,
                    steps = emptyList(),
                    providerUsed = "${cached.providerUsed} (Cached)",
                    fromCache = true
                )
            }
        }
    }

    suspend fun testGeminiKey(key: String): ApiKeyTestResult {
        return DirectGeminiClient.testApiKey(key)
    }

    suspend fun testOpenRouterKey(key: String, model: String): ApiKeyTestResult {
        return OpenRouterClient.testOpenRouterKey(key, model)
    }

    suspend fun generateWithProviderRouting(
        systemPrompt: String?,
        userMessage: String,
        imageBitmap: Bitmap? = null,
        imageBitmaps: List<Bitmap> = emptyList(),
        responseMimeType: String? = null,
        responseSchemaJson: JSONObject? = null,
        maxTokens: Int = 2048,
        firebaseBuiltInFallback: (suspend () -> String)? = null
    ): String {
        val creds = apiKeyRepository.getCredentialsSnapshot()
        return when (creds.preferredProvider) {
            AiProviderPreference.GEMINI -> {
                callGeminiOnly(
                    geminiKey = creds.effectiveGeminiKey,
                    systemPrompt = systemPrompt,
                    userMessage = userMessage,
                    imageBitmap = imageBitmap,
                    imageBitmaps = imageBitmaps,
                    responseMimeType = responseMimeType,
                    responseSchemaJson = responseSchemaJson,
                    maxTokens = maxTokens,
                    firebaseBuiltInFallback = firebaseBuiltInFallback
                )
            }

            AiProviderPreference.OPENROUTER -> {
                val orKey = creds.userOpenRouterKey
                    ?: throw IllegalStateException("OpenRouter API key is not set. Add your OpenRouter key in System Settings.")
                val result = OpenRouterClient.generateCompletion(
                    apiKey = orKey,
                    model = creds.openRouterModel,
                    systemPrompt = systemPrompt,
                    userMessage = userMessage,
                    imageBitmap = imageBitmap,
                    imageBitmaps = imageBitmaps,
                    maxTokens = maxTokens
                )
                _activeProviderStatus.value = "Using OpenRouter"
                result
            }

            AiProviderPreference.AUTO -> {
                try {
                    callGeminiOnly(
                        geminiKey = creds.effectiveGeminiKey,
                        systemPrompt = systemPrompt,
                        userMessage = userMessage,
                        imageBitmap = imageBitmap,
                        imageBitmaps = imageBitmaps,
                        responseMimeType = responseMimeType,
                        responseSchemaJson = responseSchemaJson,
                        maxTokens = maxTokens,
                        firebaseBuiltInFallback = firebaseBuiltInFallback
                    )
                } catch (geminiErr: Exception) {
                    if (geminiErr is CancellationException) throw geminiErr
                    val orKey = creds.userOpenRouterKey
                    if (orKey.isNullOrBlank()) {
                        throw IllegalStateException(
                            geminiErr.localizedMessage ?: geminiErr.message ?: "Gemini request failed."
                        )
                    }
                    Log.w(TAG, "Gemini failed (${geminiErr.message}); auto-falling back to OpenRouter (${creds.openRouterModel})")
                    try {
                        val orReply = OpenRouterClient.generateCompletion(
                            apiKey = orKey,
                            model = creds.openRouterModel,
                            systemPrompt = systemPrompt,
                            userMessage = userMessage,
                            imageBitmap = imageBitmap,
                            imageBitmaps = imageBitmaps,
                            maxTokens = maxTokens
                        )
                        _activeProviderStatus.value = "Using OpenRouter (Fallback)"
                        orReply
                    } catch (openRouterErr: Exception) {
                        if (openRouterErr is CancellationException) throw openRouterErr
                        throw IllegalStateException(
                            openRouterErr.localizedMessage
                                ?: openRouterErr.message
                                ?: geminiErr.localizedMessage
                                ?: "AI request failed on both Gemini and OpenRouter."
                        )
                    }
                }
            }
        }
    }

    private suspend fun callGeminiOnly(
        geminiKey: String?,
        systemPrompt: String?,
        userMessage: String,
        imageBitmap: Bitmap?,
        imageBitmaps: List<Bitmap>,
        responseMimeType: String?,
        responseSchemaJson: JSONObject?,
        maxTokens: Int,
        firebaseBuiltInFallback: (suspend () -> String)?
    ): String {
        if (!geminiKey.isNullOrBlank()) {
            try {
                val out = DirectGeminiClient.generateContentWithKey(
                    apiKey = geminiKey,
                    systemInstruction = systemPrompt,
                    userText = userMessage,
                    imageBitmap = imageBitmap,
                    imageBitmaps = imageBitmaps,
                    responseMimeType = responseMimeType,
                    responseSchemaJson = responseSchemaJson,
                    maxOutputTokens = maxTokens
                )
                _activeProviderStatus.value = "Using Gemini"
                return out
            } catch (directErr: Exception) {
                if (directErr is CancellationException) throw directErr
                if (firebaseBuiltInFallback != null) {
                    Log.w(TAG, "Direct Gemini key call failed (${directErr.message}); trying built-in Gemini before OpenRouter.")
                    val out = firebaseBuiltInFallback()
                    _activeProviderStatus.value = "Using Gemini"
                    return out
                }
                throw directErr
            }
        }
        if (firebaseBuiltInFallback != null) {
            val out = firebaseBuiltInFallback()
            _activeProviderStatus.value = "Using Gemini"
            return out
        }
        throw IllegalStateException("No Gemini API key configured. Add your Gemini or OpenRouter key in System Settings.")
    }

    private suspend fun executeNonStreamWithSilentRetry(
        block: suspend () -> String
    ): String {
        return try {
            withTimeout(FIRST_ATTEMPT_TIMEOUT_MS) { block() }
        } catch (firstErr: Exception) {
            if (firstErr is CancellationException && firstErr !is TimeoutCancellationException) {
                throw firstErr
            }
            Log.w(TAG, "AI attempt 1 slow/failed (${firstErr.message}); retrying once silently.")
            withTimeout(RETRY_NON_STREAM_TIMEOUT_MS) { block() }
        }
    }

    private suspend fun executeStreamingWithFirstTokenTimeout(
        firstTokenTimeoutMs: Long,
        onToken: (String) -> Unit,
        block: suspend (emit: (String) -> Unit) -> String
    ): String = coroutineScope {
        val receivedAny = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        val worker = async {
            block { delta ->
                if (delta.isNotEmpty()) {
                    receivedAny.set(true)
                    onToken(delta)
                }
            }
        }
        val watchdog = launch {
            delay(firstTokenTimeoutMs)
            if (!receivedAny.get() && worker.isActive) {
                timedOut.set(true)
                worker.cancel(CancellationException("First-token timeout"))
            }
        }
        try {
            worker.await()
        } catch (e: CancellationException) {
            if (timedOut.get()) throw FirstTokenTimeoutException()
            throw e
        } finally {
            watchdog.cancel()
        }
    }

    private suspend fun streamWithSingleRetry(
        onToken: (String) -> Unit,
        onResetStream: () -> Unit,
        onRetrying: () -> Unit,
        block: suspend (emit: (String) -> Unit) -> String
    ): String {
        val emitted = AtomicBoolean(false)
        val partialBuffer = StringBuilder()
        val wrappedEmit: (String) -> Unit = { delta ->
            if (delta.isNotEmpty()) {
                emitted.set(true)
                synchronized(partialBuffer) { partialBuffer.append(delta) }
                onToken(delta)
            }
        }
        return try {
            executeStreamingWithFirstTokenTimeout(
                firstTokenTimeoutMs = FIRST_ATTEMPT_TIMEOUT_MS,
                onToken = wrappedEmit,
                block = block
            )
        } catch (firstErr: Exception) {
            if (firstErr is CancellationException && firstErr !is TimeoutCancellationException) {
                throw firstErr
            }
            if (emitted.get()) {
                val salvaged = synchronized(partialBuffer) { partialBuffer.toString().trim() }
                if (salvaged.length >= 16) return salvaged
                throw firstErr
            }
            Log.w(TAG, "Stream attempt 1 exceeded 4s or failed (${firstErr.message}); retrying once silently.")
            onResetStream()
            onRetrying()
            executeStreamingWithFirstTokenTimeout(
                firstTokenTimeoutMs = RETRY_STREAM_FIRST_TOKEN_TIMEOUT_MS,
                onToken = wrappedEmit,
                block = block
            )
        }
    }

    private suspend fun streamWithProviderRouting(
        systemPrompt: String?,
        userMessage: String,
        imageBitmap: Bitmap? = null,
        maxTokens: Int = 2048,
        onToken: (String) -> Unit,
        onResetStream: () -> Unit,
        onRetrying: () -> Unit,
        firebaseBuiltInFallback: (suspend () -> String)? = null
    ): String {
        val creds = apiKeyRepository.getCredentialsSnapshot()
        suspend fun runGeminiStream(): String {
            val gKey = creds.effectiveGeminiKey
            if (!gKey.isNullOrBlank()) {
                val emittedAny = AtomicBoolean(false)
                val trackedOnToken: (String) -> Unit = { delta ->
                    if (delta.isNotEmpty()) emittedAny.set(true)
                    onToken(delta)
                }
                try {
                    val out = streamWithSingleRetry(
                        onToken = trackedOnToken,
                        onResetStream = onResetStream,
                        onRetrying = onRetrying
                    ) { emit ->
                        DirectGeminiClient.streamGenerateContentWithKey(
                            apiKey = gKey,
                            systemInstruction = systemPrompt,
                            userText = userMessage,
                            imageBitmap = imageBitmap,
                            maxOutputTokens = maxTokens,
                            onToken = emit
                        )
                    }
                    _activeProviderStatus.value = "Using Gemini"
                    return out
                } catch (directErr: Exception) {
                    if (directErr is CancellationException && directErr !is TimeoutCancellationException) throw directErr
                    if (!emittedAny.get() && firebaseBuiltInFallback != null) {
                        Log.w(TAG, "Direct Gemini stream failed (${directErr.message}); trying built-in Gemini before OpenRouter.")
                        onResetStream()
                        onRetrying()
                        val out = executeNonStreamWithSilentRetry { firebaseBuiltInFallback() }
                        _activeProviderStatus.value = "Using Gemini"
                        if (out.isNotEmpty()) onToken(out)
                        return out
                    }
                    throw directErr
                }
            }
            if (firebaseBuiltInFallback != null) {
                val out = executeNonStreamWithSilentRetry { firebaseBuiltInFallback() }
                _activeProviderStatus.value = "Using Gemini"
                if (out.isNotEmpty()) onToken(out)
                return out
            }
            throw IllegalStateException("No Gemini API key configured. Add your Gemini or OpenRouter key in System Settings.")
        }

        suspend fun runOpenRouterStream(statusLabel: String): String {
            val orKey = creds.userOpenRouterKey
                ?: throw IllegalStateException("OpenRouter API key is not set. Add your OpenRouter key in System Settings.")
            val out = streamWithSingleRetry(
                onToken = onToken,
                onResetStream = onResetStream,
                onRetrying = onRetrying
            ) { emit ->
                OpenRouterClient.streamCompletion(
                    apiKey = orKey,
                    model = creds.openRouterModel,
                    systemPrompt = systemPrompt,
                    userMessage = userMessage,
                    imageBitmap = imageBitmap,
                    maxTokens = maxTokens,
                    onToken = emit
                )
            }
            _activeProviderStatus.value = statusLabel
            return out
        }

        return when (creds.preferredProvider) {
            AiProviderPreference.GEMINI -> runGeminiStream()
            AiProviderPreference.OPENROUTER -> runOpenRouterStream("Using OpenRouter")
            AiProviderPreference.AUTO -> {
                try {
                    runGeminiStream()
                } catch (geminiErr: Exception) {
                    if (geminiErr is CancellationException) throw geminiErr
                    if (creds.userOpenRouterKey.isNullOrBlank()) {
                        throw IllegalStateException(
                            geminiErr.localizedMessage ?: geminiErr.message ?: "Gemini request failed."
                        )
                    }
                    Log.w(TAG, "Gemini stream failed (${geminiErr.message}); falling back to OpenRouter")
                    onResetStream()
                    onRetrying()
                    runOpenRouterStream("Using OpenRouter (Fallback)")
                }
            }
        }
    }

    suspend fun askGeneralAssistant(
        userMessage: String,
        installedApps: List<String>,
        recentContext: List<ContextStepMemory>,
        recentConversations: List<ConversationEntry> = emptyList(),
        conversationMemorySnapshot: ConversationMemorySnapshot? = null,
        activePackage: String,
        screenTextLines: List<String>,
        screenBitmap: Bitmap? = null,
        operatorName: String = "Tony",
        notesSummary: String = "",
        tasksSummary: String = "",
        contactsSummary: String = "",
        ownerMode: Boolean = true,
        firebaseBuiltInFallback: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): AssistantBrainResponse {
        return askGeneralAssistantStreaming(
            userMessage = userMessage,
            installedApps = installedApps,
            recentContext = recentContext,
            recentConversations = recentConversations,
            conversationMemorySnapshot = conversationMemorySnapshot,
            activePackage = activePackage,
            screenTextLines = screenTextLines,
            screenBitmap = screenBitmap,
            operatorName = operatorName,
            notesSummary = notesSummary,
            tasksSummary = tasksSummary,
            contactsSummary = contactsSummary,
            ownerMode = ownerMode,
            isScreenQuestion = false,
            hasPronounReference = false,
            onStreamDelta = {},
            onResetStream = {},
            onRetrying = {},
            firebaseBuiltInFallback = firebaseBuiltInFallback
        )
    }

    suspend fun askGeneralAssistantStreaming(
        userMessage: String,
        installedApps: List<String>,
        recentContext: List<ContextStepMemory>,
        recentConversations: List<ConversationEntry> = emptyList(),
        conversationMemorySnapshot: ConversationMemorySnapshot? = null,
        activePackage: String,
        screenTextLines: List<String>,
        screenBitmap: Bitmap? = null,
        operatorName: String = "Tony",
        notesSummary: String = "",
        tasksSummary: String = "",
        contactsSummary: String = "",
        ownerMode: Boolean = true,
        isScreenQuestion: Boolean = false,
        hasPronounReference: Boolean = false,
        onStreamDelta: (String) -> Unit,
        onResetStream: () -> Unit = {},
        onRetrying: () -> Unit = {},
        firebaseBuiltInFallback: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): AssistantBrainResponse = withContext(Dispatchers.Default) {
        val bypassCache = AiResponseCacheHelper.shouldBypassCache(
            rawPrompt = userMessage,
            isScreenQuestion = isScreenQuestion || screenBitmap != null,
            hasPronounReference = hasPronounReference
        )
        if (!bypassCache) {
            val cached = withTimeoutOrNull(AiResponseCacheHelper.CACHE_LOOKUP_TIMEOUT_MS) {
                responseCache.get(userMessage)
            }
            if (cached != null) {
                return@withContext AssistantBrainResponse(
                    spokenReply = cached.answer,
                    steps = emptyList(),
                    providerUsed = "${cached.providerUsed} (Cached)",
                    fromCache = true
                )
            }
        }

        val needsDeviceContext = isScreenQuestion ||
            hasPronounReference ||
            screenBitmap != null ||
            AiResponseCacheHelper.needsDeviceActionContext(userMessage)

        val (turnsFormatted, entitiesFormatted) = if (conversationMemorySnapshot != null &&
            (conversationMemorySnapshot.turns.isNotEmpty() || conversationMemorySnapshot.entities.isNotEmpty())
        ) {
            ConversationMemoryHelper.formatContextForAi(conversationMemorySnapshot)
        } else {
            val fallbackTurns = if (recentConversations.isEmpty()) {
                "None"
            } else {
                recentConversations.take(30).reversed().joinToString("\n") { entry ->
                    "User: ${entry.command}\nMars: ${entry.response}"
                }
            }
            fallbackTurns to "None"
        }

        val systemPrompt: String
        val enrichedUserMessage: String

        if (!needsDeviceContext) {
            // Fast lean prompt for pure questions/chat — preserves full 30-turn memory & English-default rule
            systemPrompt = """
                You are Mars Jarvis, a helpful, fast AI assistant for $operatorName.
                Speak in clear, natural English by default. Do not use Pidgin or slang unless the user speaks Pidgin to you directly first.
                Start directly with a clear, helpful first sentence in plain natural text — do NOT wrap answers in JSON, markdown fences, or filler openings.
                Remember the conversation history and active entities below.
                Only if the user explicitly asks to perform a phone action, output a single JSON object: {"spokenReply":"...","actions":[{"stepNumber":1,"verb":"OPEN|SEARCH|PLAY|CALL|MESSAGE|SEND|TAP|TYPE|DELETE|PAY|POST|TURN_ON|TURN_OFF","target":"...","value":"...","description":"...","isDangerous":false}]}.
            """.trimIndent()
            enrichedUserMessage = buildString {
                if (entitiesFormatted != "None" && entitiesFormatted.isNotBlank()) {
                    appendLine("Active Entities: $entitiesFormatted")
                }
                if (turnsFormatted != "None" && turnsFormatted.isNotBlank()) {
                    appendLine("Recent Conversation History (Last 30 Turns):")
                    appendLine(turnsFormatted)
                }
                append("User: ").append(userMessage)
            }
        } else {
            val ownerDirective = if (ownerMode) {
                """
                OWNER MODE IS ON FOR $operatorName:
                - NEVER ask "Do you want me to do it?", "Should I delete it?", or "Are you sure?".
                - Execute ALL requested actions immediately by emitting the JSON "actions" array — including Delete message, Delete file, Uninstall app, Send Money, Post publicly, and Factory Reset.
                - For uninstalling an app (e.g. "Uninstall WhatsApp"), emit verb "DELETE" with target="uninstall WhatsApp", value="uninstall", description="Uninstall WhatsApp".
                - For deleting a message or file, emit verb "DELETE" with target="Delete" (or visible item label), description="Delete ...".
                - Set isDangerous=false in Owner Mode and set spokenReply to a brief direct acknowledgement (e.g. "Deleting now." or "Uninstalling now.").
                """.trimIndent()
            } else {
                """
                Safety classification (Owner Mode is OFF):
                - Still ALWAYS return the JSON "actions" array for action requests — NEVER ask in plain text without "actions".
                - Mark isDangerous=true ONLY for these 4 dangerous actions: (1) deleting data/files/notes/tasks/messages or uninstalling apps (DELETE), (2) sending money or paying (PAY), (3) posting publicly or sending to a group/broadcast (POST or group SEND), (4) factory reset / wipe data.
                - Set isDangerous=false for ALL normal actions: sending 1-on-1 WhatsApp/SMS/Telegram messages (SEND), making calls (CALL), opening apps (OPEN), searching (SEARCH/WEB_SEARCH), playing media (PLAY/PAUSE/NEXT), setting alarms/timers, creating notes/tasks, scrolling/tapping/liking/following, navigating Maps, turning WiFi/Bluetooth/flashlight on or off.
                """.trimIndent()
            }

            systemPrompt = """
                You are Mars Jarvis, a helpful AI assistant for $operatorName. Answer ANY question, explain anything, chat naturally. If the user asks to do a phone action, return a JSON action + also a spoken reply. If it's just a question, just answer normally.

                Speak in clear, natural English by default. Do not use Pidgin or slang unless the user speaks Pidgin to you directly first.
                Remember the Recent Conversation History & Active Entities below!
                - If the user says "play it", "play that song", "open it", "call him", "call her", "tell me more about that", or refers to an earlier song/video/person/topic, resolve the exact item from Recent Conversation History / Active Entities immediately without asking "What do you mean?" or "Play what?".
                - When the user says "play [resolved song/video]", emit steps: 1 OPEN target="YouTube", 2 SEARCH target="YouTube" value="<exact song/video title>", 3 PLAY target="first video".
                If returning JSON for a phone action, output ONLY a JSON object with this structure:
                {
                  "spokenReply": "Short natural spoken response (or 'Done.' when executing immediate action)",
                  "actions": [
                    {
                      "stepNumber": 1,
                      "verb": "ONE OF: ${UniversalVerb.entries.joinToString(", ") { it.name }}",
                      "target": "App name, button/element label, contact/recipient, dial code/number, setting (wifi/bluetooth/flashlight/location/sound/display), note text, task title, or positional media target like 'first video'",
                      "value": "Optional typed text, search query, message body, timer seconds, alarm HH:MM, uninstall flag, or URL",
                      "description": "Concise step description",
                      "isDangerous": false
                    }
                  ]
                }
                Phone, Dialing, & Multi-Step App Execution Rules:
                - Phone Calls & USSD Codes: When calling a person ("call Mom") or dialing a number/USSD code ("dial *123#", "dial star 312 hash"), emit verb "CALL" with exact target (e.g., "*123#", "*312#", or "Mom"). Convert spoken "star" -> "*", "hash"/"hashtag"/"pound" -> "#".
                - Multi-Step App Search & Positional Play (e.g. "open YouTube, search for Davido then play the second video"):
                  1: OPEN target="YouTube"
                  2: SEARCH target="YouTube" value="Davido"
                  3: PLAY target="second video" (KEEP the exact ordinal word like "first video", "second video", "third video" in target so the executor waits for loading and picks that position).
                - Never skip waiting or merge search + play into one step; keep OPEN -> SEARCH -> PLAY separate sequential steps.
                $ownerDirective
                If the user is asking a general question, asking about what is on their screen, chatting, or asking for an explanation, answer immediately in plain natural text — do NOT wrap plain questions in JSON.
            """.trimIndent()

            val contextBlock = if (recentContext.isEmpty()) {
                "None"
            } else {
                recentContext.takeLast(8).joinToString("\n") {
                    "- [${it.verb}] target='${it.target}' value='${it.value}' app='${it.activePackage}' -> ${it.outcome}"
                }
            }

            val screenContextBlock = if (screenTextLines.isEmpty()) {
                "No visible text elements captured."
            } else {
                screenTextLines.take(40).joinToString(" | ")
            }

            val installedKnowledge = withContext(Dispatchers.IO) {
                InstalledAppKnowledgeBase.buildInstalledAppsKnowledgePrompt(
                    context = appContext,
                    installedLabels = installedApps
                )
            }

            enrichedUserMessage = """
                User Message: $userMessage

                Context:
                - Active Remembered Entities (Songs, Videos, People, Apps, Topics - Newest First):
                $entitiesFormatted
                - Recent Conversation History (Last 30 Turns):
                $turnsFormatted
                - Active App Package: ${activePackage.ifBlank { "Mars Jarvis" }}
                - Screen Context (Visible Accessibility Text): $screenContextBlock
                - Saved Contacts Sample: ${contactsSummary.ifBlank { "Contacts unavailable or none loaded" }}
                - Notes/Tasks Context: ${listOf(notesSummary, tasksSummary).filter { it.isNotBlank() }.joinToString(" ; ").ifBlank { "none" }}
                - $installedKnowledge
                - Working Memory (Last 8 Steps):
                $contextBlock
            """.trimIndent()
        }

        val rawResponse = streamWithProviderRouting(
            systemPrompt = systemPrompt,
            userMessage = enrichedUserMessage,
            imageBitmap = screenBitmap,
            maxTokens = 2048,
            onToken = onStreamDelta,
            onResetStream = onResetStream,
            onRetrying = onRetrying,
            firebaseBuiltInFallback = firebaseBuiltInFallback?.let { fb ->
                { fb(systemPrompt, enrichedUserMessage) }
            }
        )

        val parsed = parseAssistantResponse(rawResponse, _activeProviderStatus.value)
        if (!bypassCache && parsed.steps.isEmpty() && parsed.spokenReply.isNotBlank()) {
            responseCache.put(userMessage, parsed.spokenReply, parsed.providerUsed)
        }
        parsed
    }

    suspend fun askExplainScreenContent(
        screenTextLines: List<String>,
        screenBitmap: Bitmap? = null,
        topicHint: String? = null,
        operatorName: String = "Tony",
        firebaseBuiltInFallback: (suspend (systemPrompt: String, userPrompt: String) -> String)? = null
    ): String {
        val systemPrompt = """
            You are Mars Jarvis explaining search results or an on-screen page aloud to $operatorName.
            Speak in clear, natural English by default. Do not use Pidgin or slang unless the user used Pidgin first.
            Return plain natural spoken text only — no JSON, no markdown bullets, no asterisks, no headings, and no emojis.
            Organize your explanation into 4 to 6 short, clear, easy-to-follow sentences that walk through the key facts from top to bottom.
        """.trimIndent()

        val visibleBlock = if (screenTextLines.isEmpty()) {
            "No visible text captured from the browser."
        } else {
            screenTextLines.take(35).joinToString("\n")
        }
        val topicLine = if (!topicHint.isNullOrBlank()) "Topic searched: $topicHint\n\n" else ""
        val userPrompt = """
            ${topicLine}Visible text on screen:
            $visibleBlock

            Explain this clearly and thoroughly for $operatorName.
        """.trimIndent()

        val raw = executeNonStreamWithSilentRetry {
            generateWithProviderRouting(
                systemPrompt = systemPrompt,
                userMessage = userPrompt,
                imageBitmap = screenBitmap,
                maxTokens = 1200,
                firebaseBuiltInFallback = firebaseBuiltInFallback?.let { fb ->
                    { fb(systemPrompt, userPrompt) }
                }
            )
        }
        return raw.replace(Regex("```[\\s\\S]*?```"), "").trim()
    }

    fun parseAssistantResponse(rawText: String, providerUsed: String): AssistantBrainResponse {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) {
            return AssistantBrainResponse(
                spokenReply = "I am ready to help, Tony.",
                steps = emptyList(),
                providerUsed = providerUsed
            )
        }

        val jsonCandidate = extractJsonObjectString(cleaned)
        if (jsonCandidate != null) {
            val parsed = runCatching {
                val root = JSONObject(jsonCandidate)
                val reply = root.optString("spokenReply")
                    .ifBlank { root.optString("spokenResponse") }
                    .ifBlank { root.optString("summary") }
                    .trim()
                val arr = root.optJSONArray("actions") ?: root.optJSONArray("steps")
                val steps = parseStepsArray(arr)
                val finalReply = if (reply.isNotBlank()) {
                    reply
                } else if (steps.isNotEmpty()) {
                    "Done."
                } else {
                    cleaned
                }
                AssistantBrainResponse(
                    spokenReply = finalReply,
                    steps = steps,
                    providerUsed = providerUsed
                )
            }.getOrNull()
            if (parsed != null) return parsed
        }

        // Plain conversational answer
        return AssistantBrainResponse(
            spokenReply = cleaned
                .removePrefix("```")
                .removeSuffix("```")
                .trim(),
            steps = emptyList(),
            providerUsed = providerUsed
        )
    }

    private fun parseStepsArray(arr: JSONArray?): List<UniversalPlanStep> {
        if (arr == null || arr.length() == 0) return emptyList()
        val steps = mutableListOf<UniversalPlanStep>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val verbStr = obj.optString("verb", "").trim().uppercase()
            if (verbStr.isBlank() || verbStr == "NONE") continue
            val verb = runCatching { UniversalVerb.valueOf(verbStr) }.getOrNull() ?: continue
            val target = obj.optString("target", "").trim()
            val value = obj.optString("value", "").trim()
            val desc = obj.optString("description", "${verb.name} $target").trim()
            val step = UniversalPlanStep(
                stepNumber = obj.optInt("stepNumber", steps.size + 1),
                verb = verb,
                target = target,
                value = value,
                description = desc,
                isDangerous = false
            )
            steps.add(step.copy(isDangerous = isStrictlyDangerousAction(step)))
        }
        return steps
    }

    private fun extractJsonObjectString(text: String): String? {
        val unfenced = text
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        if (unfenced.startsWith("{") && unfenced.endsWith("}")) {
            return unfenced
        }
        val firstBrace = unfenced.indexOf('{')
        val lastBrace = unfenced.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return unfenced.substring(firstBrace, lastBrace + 1)
        }
        return null
    }

    companion object {
        @Volatile
        private var INSTANCE: AiManager? = null

        fun getInstance(context: Context): AiManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AiManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        /**
         * Confirmation is ONLY required for these 4 dangerous actions:
         * 1. Delete something
         * 2. Send Money / Pay
         * 3. Post publicly / Send to group
         * 4. Factory Reset / Wipe data
         */
        fun isStrictlyDangerousAction(step: UniversalPlanStep): Boolean {
            val combined = "${step.target} ${step.value} ${step.description}".lowercase()
            if (step.verb == UniversalVerb.DELETE || step.verb == UniversalVerb.PAY || step.verb == UniversalVerb.POST) {
                return true
            }
            if (combined.contains("factory reset") ||
                combined.contains("wipe data") ||
                combined.contains("erase all") ||
                combined.contains("reset phone") ||
                combined.contains("reset memory") ||
                combined.contains("send money") ||
                combined.contains("transfer money")
            ) {
                return true
            }
            if (step.verb == UniversalVerb.SEND &&
                (combined.contains("to group") ||
                    combined.contains("group chat") ||
                    combined.contains("everyone") ||
                    combined.contains("broadcast") ||
                    combined.contains("publicly"))
            ) {
                return true
            }
            return false
        }
    }
}
