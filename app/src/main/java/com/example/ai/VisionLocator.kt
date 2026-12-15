package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.data.repository.ApiKeyRepository
import com.example.system.JarvisSystemBridge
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

private const val TAG = "VisionLocator"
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

data class VisionTargetResult(
    val found: Boolean,
    val xPx: Int,
    val yPx: Int,
    val xNorm: Int,
    val yNorm: Int,
    val labelSeen: String,
    val errorMessage: String? = null
)

data class ScreenSuggestionOption(
    val number: Int,
    val label: String,
    val xPx: Int,
    val yPx: Int
)

data class SuggestedReplyOption(
    val tone: String,
    val text: String
)

class VisionLocator(private val context: Context) {

    private val aiManager = AiManager.getInstance(context.applicationContext)

    private val locateSchema = Schema.obj(
        properties = mapOf(
            "found" to Schema.boolean(description = "True if the requested UI button, icon, video, or element is visible on screen."),
            "xNorm" to Schema.integer(description = "Normalized horizontal center coordinate from 0 (left) to 1000 (right)."),
            "yNorm" to Schema.integer(description = "Normalized vertical center coordinate from 0 (top) to 1000 (bottom)."),
            "labelSeen" to Schema.string(description = "Short description of the icon or element located.")
        )
    )

    private val optionsSchema = Schema.obj(
        properties = mapOf(
            "options" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "label" to Schema.string(description = "Clear button or option name in plain English."),
                        "xNorm" to Schema.integer(description = "Horizontal center 0..1000."),
                        "yNorm" to Schema.integer(description = "Vertical center 0..1000.")
                    )
                ),
                description = "Up to 6 distinct clickable buttons, icons, tabs, or options visible on screen."
            )
        )
    )

    private val repliesSchema = Schema.obj(
        properties = mapOf(
            "shortReply" to Schema.string(description = "Concise, polite reply in clear professional English."),
            "funnyReply" to Schema.string(description = "Warm, clever, light-hearted reply in clear English with no slang or Pidgin."),
            "formalReply" to Schema.string(description = "Professional, courteous reply in formal English.")
        )
    )

    private fun buildConfig(level: ThinkingLevel, schema: Schema = locateSchema) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = 1024
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    suspend fun captureCurrentScreen(): Bitmap? {
        val projectionService = JarvisSystemBridge.getScreenCaptureService()
        val fromProjection = projectionService?.captureBitmap()
        if (fromProjection != null) {
            return fromProjection
        }
        val accService = JarvisSystemBridge.getAccessibilityService()
        return accService?.captureAccessibilityScreenshot()
    }

    suspend fun findElementOnScreen(
        targetDescription: String,
        actionVerb: String,
        executionTrace: String = ""
    ): VisionTargetResult {
        val bitmap = captureCurrentScreen()
            ?: return VisionTargetResult(
                found = false,
                xPx = 0,
                yPx = 0,
                xNorm = 0,
                yNorm = 0,
                labelSeen = "",
                errorMessage = "Screen capture is unavailable. Please enable Screen Vision or Accessibility."
            )

        val traceLine = if (executionTrace.isNotBlank()) {
            "\nRecent Execution Memory:\n$executionTrace"
        } else {
            ""
        }

        val promptText = """
            Look at this Android phone screenshot.
            I need to perform action "$actionVerb" on target: "$targetDescription".$traceLine
            Locate the center of the matching button, icon, text field, search bar, heart/like icon, profile icon, play button, video thumbnail, or list item.
            Return normalized coordinates xNorm (0..1000) and yNorm (0..1000).
            If the target is not visible on screen, set found = false and xNorm = 0, yNorm = 0.
            Use clear, professional English for labelSeen.
        """.trimIndent()

        return runVisionLocatePrompt(bitmap, promptText, targetDescription)
    }

    suspend fun findPositionalElementOnScreen(
        ordinal: Int,
        itemDescription: String,
        activePackage: String,
        executionTrace: String
    ): VisionTargetResult {
        val bitmap = captureCurrentScreen()
            ?: return VisionTargetResult(
                found = false,
                xPx = 0,
                yPx = 0,
                xNorm = 0,
                yNorm = 0,
                labelSeen = "",
                errorMessage = "Screen capture is unavailable. Please enable Screen Vision or Accessibility."
            )

        val ordinalLabel = when (ordinal) {
            1 -> "1st (first)"
            2 -> "2nd (second)"
            3 -> "3rd (third)"
            else -> "${ordinal}th"
        }

        val promptText = """
            Look at this Android phone screenshot inside app "${activePackage.ifBlank { "current app" }}".
            Execution Working Memory:
            ${executionTrace.ifBlank { "Navigating current screen." }}

            The user requested: "$itemDescription" (specifically the $ordinalLabel real content item in the list/feed).
            CRITICAL RULES:
            - Count ONLY real content/video/song/post cards inside the main scrollable area below the top search bar and filter chips (ignore top header icons, filter pills, Sponsored/Ad banners, and bottom navigation bar).
            - Return the center coordinates xNorm (0..1000) and yNorm (0..1000) of the $ordinalLabel real result item.
            - Put the item title or clear description in labelSeen.
            - If the screen is still blank/loading or fewer than $ordinal real items are visible, set found = false.
        """.trimIndent()

        return runVisionLocatePrompt(bitmap, promptText, itemDescription)
    }

    private suspend fun runVisionLocatePrompt(
        bitmap: Bitmap,
        promptText: String,
        fallbackLabel: String
    ): VisionTargetResult {
        val prompt = content {
            image(bitmap)
            text(promptText)
        }

        return try {
            val rawJson = aiManager.generateWithProviderRouting(
                systemPrompt = null,
                userMessage = promptText,
                imageBitmap = bitmap,
                responseMimeType = "application/json",
                responseSchemaJson = locateRestSchema,
                maxTokens = 1024,
                firebaseBuiltInFallback = {
                    runWithFallback { model ->
                        val buffer = StringBuilder()
                        model.generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let { buffer.append(it) }
                        }
                        buffer.toString()
                    }
                }
            )
            if (rawJson.isBlank()) {
                return VisionTargetResult(false, 0, 0, 0, 0, "", "Vision analysis returned an empty response.")
            }
            val obj = JSONObject(rawJson)
            val found = obj.optBoolean("found", false)
            val xNorm = obj.optInt("xNorm", 0).coerceIn(0, 1000)
            val yNorm = obj.optInt("yNorm", 0).coerceIn(0, 1000)
            val label = obj.optString("labelSeen", fallbackLabel)

            val dm = context.resources.displayMetrics
            val screenW = dm.widthPixels.coerceAtLeast(bitmap.width)
            val screenH = dm.heightPixels.coerceAtLeast(bitmap.height)
            val xPx = ((xNorm / 1000f) * screenW).toInt()
            val yPx = ((yNorm / 1000f) * screenH).toInt()

            if (found) {
                JarvisSystemBridge.updateLatestScreenshot(bitmap, xNorm to yNorm)
            }
            VisionTargetResult(
                found = found,
                xPx = xPx,
                yPx = yPx,
                xNorm = xNorm,
                yNorm = yNorm,
                labelSeen = label
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Vision lookup timed out", e)
            VisionTargetResult(false, 0, 0, 0, 0, "", "Vision lookup timed out.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Vision lookup failed", e)
            VisionTargetResult(false, 0, 0, 0, 0, "", e.localizedMessage ?: "Vision lookup failed.")
        }
    }

    suspend fun extractScreenOptions(maxItems: Int = 5): List<ScreenSuggestionOption> {
        val accOptions = JarvisSystemBridge.getAccessibilityService()
            ?.collectInteractiveOptions(maxItems)
            .orEmpty()
        if (accOptions.size >= 3) {
            return accOptions.take(maxItems).mapIndexed { index, node ->
                ScreenSuggestionOption(
                    number = index + 1,
                    label = node.label,
                    xPx = node.centerX,
                    yPx = node.centerY
                )
            }
        }

        val bitmap = captureCurrentScreen() ?: return accOptions.mapIndexed { index, node ->
            ScreenSuggestionOption(index + 1, node.label, node.centerX, node.centerY)
        }

        val promptText = """
            Look at this Android phone screenshot.
            List up to $maxItems prominent clickable buttons, tabs, or icons visible on screen (for example: Settings, Search, Profile, Like, Share, More).
            Use clear, concise English labels and return normalized center coordinates (0..1000).
        """.trimIndent()

        val visionOptions = runCatching {
            withTimeout(15_000L) {
                val rawJson = aiManager.generateWithProviderRouting(
                    systemPrompt = null,
                    userMessage = promptText,
                    imageBitmap = bitmap,
                    responseMimeType = "application/json",
                    responseSchemaJson = optionsRestSchema,
                    maxTokens = 1024,
                    firebaseBuiltInFallback = {
                        val visionModel = Firebase.ai.generativeModel(
                            modelName = "gemini-3.5-flash-lite",
                            generationConfig = buildConfig(ThinkingLevel.MINIMAL, optionsSchema)
                        )
                        val prompt = content {
                            image(bitmap)
                            text(promptText)
                        }
                        val buf = StringBuilder()
                        visionModel.generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let { buf.append(it) }
                        }
                        buf.toString()
                    }
                )
                val root = JSONObject(rawJson)
                val arr = root.optJSONArray("options")
                val dm = context.resources.displayMetrics
                val screenW = dm.widthPixels.coerceAtLeast(bitmap.width)
                val screenH = dm.heightPixels.coerceAtLeast(bitmap.height)
                buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length().coerceAtMost(maxItems)) {
                            val item = arr.optJSONObject(i) ?: continue
                            val label = item.optString("label").trim()
                            if (label.isNotBlank()) {
                                val xPx = ((item.optInt("xNorm", 500).coerceIn(0, 1000) / 1000f) * screenW).toInt()
                                val yPx = ((item.optInt("yNorm", 500).coerceIn(0, 1000) / 1000f) * screenH).toInt()
                                add(ScreenSuggestionOption(size + 1, label, xPx, yPx))
                            }
                        }
                    }
                }
            }
        }.getOrElse { emptyList() }

        if (visionOptions.isNotEmpty()) return visionOptions
        return accOptions.mapIndexed { index, node ->
            ScreenSuggestionOption(index + 1, node.label, node.centerX, node.centerY)
        }
    }

    suspend fun suggestMessageReplies(
        appLabel: String,
        senderName: String,
        messageText: String
    ): List<SuggestedReplyOption> {
        val prompt = """
            You are helping reply to a message in clear, professional English ONLY (strictly no slang and no Pidgin).
            App: $appLabel
            Sender: $senderName
            Message: "$messageText"
            Generate 3 natural reply options:
            1) shortReply: 3 to 8 words, polite and clear.
            2) funnyReply: friendly, light-hearted, proper English.
            3) formalReply: courteous and professional.
        """.trimIndent()

        val generated = runCatching {
            withTimeout(14_000L) {
                val rawJson = aiManager.generateWithProviderRouting(
                    systemPrompt = null,
                    userMessage = prompt,
                    responseMimeType = "application/json",
                    responseSchemaJson = repliesRestSchema,
                    maxTokens = 512,
                    firebaseBuiltInFallback = {
                        val model = Firebase.ai.generativeModel(
                            modelName = "gemini-3.5-flash-lite",
                            generationConfig = buildConfig(ThinkingLevel.MINIMAL, repliesSchema)
                        )
                        val buf = StringBuilder()
                        model.generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let { buf.append(it) }
                        }
                        buf.toString()
                    }
                )
                val root = JSONObject(rawJson)
                val shortText = root.optString("shortReply").trim()
                val funnyText = root.optString("funnyReply").trim()
                val formalText = root.optString("formalReply").trim()
                listOfNotNull(
                    shortText.takeIf { it.isNotBlank() }?.let { SuggestedReplyOption("Short", it) },
                    funnyText.takeIf { it.isNotBlank() }?.let { SuggestedReplyOption("Funny", it) },
                    formalText.takeIf { it.isNotBlank() }?.let { SuggestedReplyOption("Formal", it) }
                )
            }
        }.getOrElse { emptyList() }

        if (generated.size == 3) return generated
        return listOf(
            SuggestedReplyOption("Short", "Received, thank you. I will respond shortly."),
            SuggestedReplyOption("Funny", "Message received loud and clear! Give me just a moment."),
            SuggestedReplyOption("Formal", "Thank you for your message, $senderName. I will review it and reply shortly.")
        )
    }

    suspend fun describeLiveScreen(
        bitmap: Bitmap,
        activePackage: String,
        screenLines: List<String>,
        previousSummary: String
    ): String {
        val promptText = """
            You are Mars, a calm and intelligent screen assistant.
            Active package: ${activePackage.ifBlank { "Android screen" }}
            Visible labels: ${screenLines.take(10).joinToString(" | ").ifBlank { "none" }}
            Previous spoken observation: ${previousSummary.ifBlank { "none" }}
            Describe in ONE short sentence in clear, professional English (no slang, no Pidgin) what app and content the user is currently viewing, e.g., "I can see you are on YouTube searching for Davido." or "I can see your WhatsApp chat list is open."
            If the screen is still identical to the previous observation, return exactly: SAME_SCREEN
        """.trimIndent()
        return runCatching {
            withTimeout(12_000L) {
                aiManager.generateWithProviderRouting(
                    systemPrompt = null,
                    userMessage = promptText,
                    imageBitmap = bitmap,
                    maxTokens = 256,
                    firebaseBuiltInFallback = {
                        val model = Firebase.ai.generativeModel(
                            modelName = "gemini-3.5-flash-lite",
                            generationConfig = generationConfig {
                                maxOutputTokens = 256
                                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                            }
                        )
                        val prompt = content {
                            image(bitmap)
                            text(promptText)
                        }
                        val buf = StringBuilder()
                        model.generateContentStream(prompt).collect { chunk ->
                            chunk.text?.let { buf.append(it) }
                        }
                        buf.toString().trim()
                    }
                ).trim()
            }
        }.getOrElse { "" }
    }

    suspend fun analyzeNeuralLens(
        bitmap: Bitmap,
        question: String = "Identify the objects, readable text, and practical context clearly in professional English."
    ): String {
        val promptText = """
            You are Mars Jarvis Neural Lens.
            Analyze this image concisely in clear, professional English only (no slang):
            $question
        """.trimIndent()
        return try {
            val out = aiManager.generateWithProviderRouting(
                systemPrompt = null,
                userMessage = promptText,
                imageBitmap = bitmap,
                maxTokens = 1024,
                firebaseBuiltInFallback = {
                    val textModelPrimary = Firebase.ai.generativeModel(
                        modelName = "gemini-4-hydrogen",
                        generationConfig = generationConfig {
                            maxOutputTokens = 1024
                            thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                        }
                    )
                    val textModelFallback = Firebase.ai.generativeModel(
                        modelName = "gemini-3.5-flash-lite",
                        generationConfig = generationConfig {
                            maxOutputTokens = 1024
                            thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                        }
                    )
                    val prompt = content {
                        image(bitmap)
                        text(promptText)
                    }
                    try {
                        withTimeout(PRIMARY_TIMEOUT_MS) {
                            val buf = StringBuilder()
                            textModelPrimary.generateContentStream(prompt).collect { chunk ->
                                chunk.text?.let { buf.append(it) }
                            }
                            buf.toString()
                        }
                    } catch (e: TimeoutCancellationException) {
                        currentCoroutineContext().ensureActive()
                        withTimeout(FALLBACK_TIMEOUT_MS) {
                            val buf = StringBuilder()
                            textModelFallback.generateContentStream(prompt).collect { chunk ->
                                chunk.text?.let { buf.append(it) }
                            }
                            buf.toString()
                        }
                    } catch (e: Exception) {
                        if (!isTransientAiFailure(e)) throw e
                        withTimeout(FALLBACK_TIMEOUT_MS) {
                            val buf = StringBuilder()
                            textModelFallback.generateContentStream(prompt).collect { chunk ->
                                chunk.text?.let { buf.append(it) }
                            }
                            buf.toString()
                        }
                    }
                }
            )
            out.ifBlank { "Neural Lens could not extract details from this image." }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Neural Lens scan failed", e)
            "Neural Lens error: ${e.localizedMessage ?: "Unable to analyze image."}"
        }
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary vision model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary vision model transient error; falling back", e)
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

    private val locateRestSchema: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("found", JSONObject().put("type", "BOOLEAN"))
                    put("xNorm", JSONObject().put("type", "INTEGER"))
                    put("yNorm", JSONObject().put("type", "INTEGER"))
                    put("labelSeen", JSONObject().put("type", "STRING"))
                }
            )
            put("required", org.json.JSONArray(listOf("found", "xNorm", "yNorm", "labelSeen")))
        }
    }

    private val optionsRestSchema: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "options",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "OBJECT")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("label", JSONObject().put("type", "STRING"))
                                            put("xNorm", JSONObject().put("type", "INTEGER"))
                                            put("yNorm", JSONObject().put("type", "INTEGER"))
                                        }
                                    )
                                    put("required", org.json.JSONArray(listOf("label", "xNorm", "yNorm")))
                                }
                            )
                        }
                    )
                }
            )
            put("required", org.json.JSONArray(listOf("options")))
        }
    }

    private val repliesRestSchema: JSONObject by lazy {
        JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("shortReply", JSONObject().put("type", "STRING"))
                    put("funnyReply", JSONObject().put("type", "STRING"))
                    put("formalReply", JSONObject().put("type", "STRING"))
                }
            )
            put("required", org.json.JSONArray(listOf("shortReply", "funnyReply", "formalReply")))
        }
    }
}
