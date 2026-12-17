package com.example.ai

import com.example.voice.TtsCleaner
import java.util.Locale

data class ExplainRequest(
    val searchQuery: String?,
    val explainCurrentScreen: Boolean
)

/**
 * Pure JVM-testable helpers for:
 * - Part 2: Lock screen unlock gating and biometric vs PIN/pattern prompt messages.
 * - Part 3: Search/Explain Mode trigger detection and explanation segmentation.
 */
object ExplainModeHelper {

    private val leadingWakeRegex = Regex(
        "^(?:hey\\s+|hi\\s+|ok\\s+|okay\\s+)?(?:mars\\s+|jarvis\\s+|luna\\s+|tony\\s+)?(?:please\\s+)?",
        RegexOption.IGNORE_CASE
    )

    private val searchAndExplainRegexes = listOf(
        Regex(
            "^(?:open\\s+(?:google|chrome|browser|the\\s+browser|search\\s+engine)\\s*(?:,|and|then)\\s*)?(?:search|google|look\\s+up)\\s+(?:for\\s+)?(.+?)\\s*(?:,|and|then|\\s+to)\\s*(?:explain|break\\s+down|describe)(?:\\s+(?:it|this|that|the\\s+details|details|everything|to\\s+me|for\\s+me))?\\s*[.?!]*$",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            "^search\\s+(?:on\\s+)?(?:google|the\\s+web|search\\s+engine)\\s+(?:for\\s+)?(.+?)\\s*(?:,|and|then)\\s*explain(?:\\s+(?:it|this|that|details|to\\s+me))?\\s*[.?!]*$",
            RegexOption.IGNORE_CASE
        )
    )

    private val explainCurrentScreenPhrases = setOf(
        "explain this",
        "explain this page",
        "explain this screen",
        "explain this article",
        "explain this result",
        "explain these results",
        "explain this to me",
        "explain the page",
        "explain the screen",
        "explain the article",
        "explain the details",
        "explain what is on screen",
        "explain what is on my screen",
        "explain what is on the screen",
        "explain whats on screen",
        "explain whats on my screen",
        "explain details on screen",
        "explain details on my screen",
        "explain that page",
        "explain that article"
    )

    /**
     * Triggers ONLY for:
     * 1) Explicit search + explain (e.g. "Search for photosynthesis and explain it")
     * 2) Explaining the currently displayed screen/page ("Explain this", "Explain this page")
     *
     * Returns null for plain questions ("What is photosynthesis?", "Explain photosynthesis"),
     * plain searches ("Search for Davido"), or normal app tasks ("Open TikTok and go to my profile").
     */
    fun parseExplainRequest(rawPrompt: String): ExplainRequest? {
        val trimmed = rawPrompt.trim()
        if (trimmed.isBlank()) return null

        val stripped = leadingWakeRegex.replace(trimmed, "").trim()
        val normalized = stripped
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        if (normalized in explainCurrentScreenPhrases) {
            return ExplainRequest(searchQuery = null, explainCurrentScreen = true)
        }

        for (regex in searchAndExplainRegexes) {
            val match = regex.matchEntire(stripped) ?: continue
            val query = match.groupValues.getOrNull(1)
                ?.trim()
                ?.removePrefix("\"")
                ?.removeSuffix("\"")
                ?.removePrefix("'")
                ?.removeSuffix("'")
                ?.trim()
                .orEmpty()
            if (query.length >= 2) {
                return ExplainRequest(searchQuery = query, explainCurrentScreen = false)
            }
        }

        return null
    }

    /**
     * Splits an explanation into concise 1-2 sentence segments so each segment pairs cleanly
     * with one light-blue drag highlight pass (and optional gentle auto-scroll).
     */
    fun splitExplainSegments(text: String, maxChars: Int = 220): List<String> {
        val cleaned = TtsCleaner.cleanForSpeech(text)
        if (cleaned.isBlank()) return emptyList()
        return TtsCleaner.splitIntoSpeechChunks(
            cleanedText = cleaned,
            maxChunkChars = maxChars,
            maxSentencesPerChunk = 2
        )
    }

    /**
     * Returns true when executing [steps] requires unlocking the Android device first.
     * Pure voice-only answers (empty steps), flashlight, and volume adjustments work locked.
     */
    fun planRequiresUnlock(steps: List<UniversalPlanStep>): Boolean {
        if (steps.isEmpty()) return false
        return steps.any { step ->
            when (step.verb) {
                UniversalVerb.INCREASE, UniversalVerb.DECREASE -> {
                    val t = step.target.lowercase(Locale.US)
                    t.isNotBlank() && !t.contains("volume") && !t.contains("sound")
                }
                UniversalVerb.TURN_ON, UniversalVerb.TURN_OFF -> {
                    val t = step.target.lowercase(Locale.US)
                    !t.contains("flash") && !t.contains("torch")
                }
                UniversalVerb.PAUSE, UniversalVerb.NEXT, UniversalVerb.PREVIOUS -> false
                UniversalVerb.LOCK -> false
                else -> true
            }
        }
    }

    /**
     * System-only unlock prompt wording. Never asks for or collects a user password/PIN.
     */
    fun unlockPromptMessage(hasBiometric: Boolean): String {
        return if (hasBiometric) {
            "This needs your phone unlocked first. Please use your fingerprint to unlock."
        } else {
            "This needs your phone unlocked first. Please enter your PIN or pattern."
        }
    }
}
