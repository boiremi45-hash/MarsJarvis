package com.example.voice

import java.util.Locale

data class SilentScreenNode(
    val label: String,
    val text: String = "",
    val contentDescription: String = "",
    val resourceId: String = "",
    val centerX: Int = 0,
    val centerY: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val isClickable: Boolean = false,
    val isEditable: Boolean = false
)

enum class ScreenActionVerb {
    DISMISS_AD,
    PLAY,
    PAUSE,
    SCROLL_DOWN,
    SCROLL_UP,
    BACK,
    CLOSE_DIALOG,
    TYPE,
    TAP
}

data class ScreenActionRequest(
    val rawCommand: String,
    val actionText: String,
    val targetText: String,
    val typeValue: String = "",
    val verb: ScreenActionVerb = ScreenActionVerb.TAP
)

object ScreenCommandHelper {

    private val screenSuffixRegex = Regex(
        """(?i)\s+(?:on|from|in|at)\s+(?:the\s+|this\s+)?(?:current\s+|active\s+)?screen\s*[.!?]*$"""
    )

    private val closeNowPhrases = setOf(
        "close now",
        "force stop",
        "force stop now",
        "force close",
        "force close now",
        "close mars now",
        "close mars jarvis now",
        "close jarvis now",
        "close yourself now",
        "close yourself",
        "shut down now",
        "shutdown now",
        "exit now",
        "quit now",
        "kill mars now",
        "stop everything and close",
        "close app now",
        "close the app now"
    )

    private val adDismissKeywords = listOf(
        "skip ad", "skip ads", "skip video", "skip in", "skip",
        "close ad", "close", "dismiss", "cancel", "no thanks", "not now",
        "got it", "maybe later", "decline", "continue to", "hide ad", "x"
    )

    private val playKeywords = listOf("play", "play video", "watch", "resume", "start")
    private val pauseKeywords = listOf("pause", "pause video", "stop video")
    private val closeDialogKeywords = listOf("close", "dismiss", "cancel", "not now", "no thanks", "ok", "got it", "x")

    fun isCloseNowCommand(rawInput: String, wakeWord: String = "tony"): Boolean {
        var clean = rawInput.trim().lowercase(Locale.US)
        if (JarvisCommandProcessor.containsAnyWakeTrigger(clean, wakeWord)) {
            clean = JarvisCommandProcessor.stripAnyWakeTrigger(clean, wakeWord).lowercase(Locale.US)
        }
        clean = clean
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isBlank()) return false
        return clean in closeNowPhrases
    }

    fun extractScreenAction(rawInput: String, wakeWord: String = "tony"): ScreenActionRequest? {
        var trimmed = rawInput.trim()
        if (JarvisCommandProcessor.containsAnyWakeTrigger(trimmed, wakeWord)) {
            trimmed = JarvisCommandProcessor.stripAnyWakeTrigger(trimmed, wakeWord).trim()
        }
        if (trimmed.isBlank()) return null

        val suffixMatch = screenSuffixRegex.find(trimmed) ?: return null
        val actionPart = trimmed.substring(0, suffixMatch.range.first)
            .replace(Regex("^(?i)(?:please\\s+|can\\s+you\\s+|could\\s+you\\s+|kindly\\s+)+"), "")
            .trim()
            .trimEnd(',', '.', '!', '?')
        if (actionPart.isBlank()) return null

        val lower = actionPart.lowercase(Locale.US)

        // Do not hijack Explain Mode requests ("explain what is on the screen")
        if (lower.startsWith("explain ") ||
            lower.startsWith("what is") ||
            lower.startsWith("what's") ||
            lower.startsWith("describe ") ||
            lower.startsWith("read ") ||
            lower.startsWith("summarize ") ||
            lower.startsWith("tell me what")
        ) {
            return null
        }

        // Scroll / Back gestures
        if (Regex("^(?:scroll|swipe)\\s+down$").matches(lower)) {
            return ScreenActionRequest(rawInput, actionPart, "down", verb = ScreenActionVerb.SCROLL_DOWN)
        }
        if (Regex("^(?:scroll|swipe)\\s+up$").matches(lower)) {
            return ScreenActionRequest(rawInput, actionPart, "up", verb = ScreenActionVerb.SCROLL_UP)
        }
        if (lower in setOf("go back", "back", "press back", "navigate back")) {
            return ScreenActionRequest(rawInput, actionPart, "back", verb = ScreenActionVerb.BACK)
        }

        // Type into focused/visible field: "type hello world on the screen"
        val typeMatch = Regex("""(?i)^(?:type|enter|write|input)\s+(.+)$""").find(actionPart)
        if (typeMatch != null) {
            val value = typeMatch.groupValues[1].trim().trim('"', '\'')
            if (value.isNotBlank()) {
                return ScreenActionRequest(
                    rawCommand = rawInput,
                    actionText = actionPart,
                    targetText = "input field",
                    typeValue = value,
                    verb = ScreenActionVerb.TYPE
                )
            }
        }

        // Ad dismissal: "cancel the ad", "skip ad", "close the ad", "remove ad", "dismiss ad"
        if (Regex("""\b(?:ad|ads|advert|advertisement|commercial|sponsored|promo)\b""").containsMatchIn(lower) &&
            Regex("""\b(?:cancel|skip|close|dismiss|remove|stop|hide|exit|x|block|mute)\b""").containsMatchIn(lower)
        ) {
            return ScreenActionRequest(
                rawCommand = rawInput,
                actionText = actionPart,
                targetText = "Skip Ad / Close Ad",
                verb = ScreenActionVerb.DISMISS_AD
            )
        }

        // Play / Pause
        if (lower == "play" || lower == "tap play" || lower == "press play" || lower == "click play" || lower == "hit play" || lower == "play video" || lower == "resume") {
            return ScreenActionRequest(rawInput, actionPart, "play", verb = ScreenActionVerb.PLAY)
        }
        if (lower == "pause" || lower == "tap pause" || lower == "press pause" || lower == "click pause" || lower == "pause video") {
            return ScreenActionRequest(rawInput, actionPart, "pause", verb = ScreenActionVerb.PAUSE)
        }

        // Generic popup / dialog close
        if (Regex("""^(?:close|dismiss|cancel)\s+(?:the\s+|this\s+)?(?:popup|pop\s*up|dialog|modal|banner|overlay|prompt|notice|sheet)$""").matches(lower)) {
            return ScreenActionRequest(rawInput, actionPart, "close", verb = ScreenActionVerb.CLOSE_DIALOG)
        }

        // General tap/click/press/open/cancel/skip/select action
        val target = actionPart
            .replace(
                Regex("""^(?i)(?:tap|click|press|hit|push|select|choose|open|activate|toggle|turn\s+on|turn\s+off|enable|disable|cancel|close|skip|dismiss)\s+(?:on\s+)?(?:the\s+|this\s+)?"""),
                ""
            )
            .replace(Regex("""(?i)\s+(?:button|icon|link|tab|option|switch|toggle)$"""), "")
            .trim()
            .ifBlank { actionPart }

        return ScreenActionRequest(
            rawCommand = rawInput,
            actionText = actionPart,
            targetText = target,
            verb = ScreenActionVerb.TAP
        )
    }

    /**
     * Scores cached silent-screen nodes and returns the best index, or null when no confident match exists
     * so the caller can fall back immediately to Vision coordinate lookup.
     */
    fun findBestMatchingNodeIndex(
        request: ScreenActionRequest,
        nodes: List<SilentScreenNode>
    ): Int? {
        if (nodes.isEmpty()) return null

        var bestIdx = -1
        var bestScore = 0

        val targetNorm = normalize(request.targetText)
        val targetTokens = targetNorm.split(' ').filter { it.length >= 2 }.toSet()

        nodes.forEachIndexed { idx, node ->
            val fields = listOf(node.text, node.contentDescription, node.label, node.resourceId)
                .map { normalize(it) }
                .filter { it.isNotBlank() }
            if (fields.isEmpty()) return@forEachIndexed

            val clickableBonus = if (node.isClickable) 15 else 0
            var score = 0

            when (request.verb) {
                ScreenActionVerb.DISMISS_AD -> {
                    for (field in fields) {
                        score = maxOf(score, scoreKeywordList(field, adDismissKeywords, base = 90))
                    }
                    // Prefer "skip_ad" / "close_button" resource ids
                    val res = normalize(node.resourceId)
                    if (res.contains("skip") || res.contains("close") || res.contains("dismiss") || res.contains("cancel")) {
                        score = maxOf(score, 88)
                    }
                    // Avoid matching the whole giant ad banner text itself
                    if (node.text.length > 48 && !fields.any { it.contains("skip") || it.contains("close") }) {
                        score = 0
                    }
                }

                ScreenActionVerb.PLAY -> {
                    for (field in fields) {
                        score = maxOf(score, scoreKeywordList(field, playKeywords, base = 85))
                    }
                }

                ScreenActionVerb.PAUSE -> {
                    for (field in fields) {
                        score = maxOf(score, scoreKeywordList(field, pauseKeywords, base = 85))
                    }
                }

                ScreenActionVerb.CLOSE_DIALOG -> {
                    for (field in fields) {
                        score = maxOf(score, scoreKeywordList(field, closeDialogKeywords, base = 82))
                    }
                }

                else -> {
                    if (targetNorm.isBlank()) return@forEachIndexed
                    for (field in fields) {
                        val candidateScore = when {
                            field == targetNorm -> 100
                            field.contains(targetNorm) && targetNorm.length >= 3 -> 82
                            targetNorm.contains(field) && field.length >= 4 -> 72
                            targetTokens.isNotEmpty() -> {
                                val fTokens = field.split(' ').filter { it.length >= 2 }.toSet()
                                val overlap = targetTokens.intersect(fTokens).size
                                if (overlap > 0) {
                                    val ratio = overlap.toFloat() / targetTokens.size.toFloat()
                                    if (ratio >= 0.6f) (55 + (ratio * 25f).toInt()) else 0
                                } else {
                                    0
                                }
                            }
                            else -> 0
                        }
                        score = maxOf(score, candidateScore)
                    }
                }
            }

            if (score > 0) {
                val total = score + clickableBonus
                if (total > bestScore) {
                    bestScore = total
                    bestIdx = idx
                }
            }
        }

        return if (bestIdx >= 0 && bestScore >= 70) bestIdx else null
    }

    private fun scoreKeywordList(field: String, keywords: List<String>, base: Int): Int {
        var best = 0
        keywords.forEachIndexed { idx, kw ->
            val priorityAdjust = (keywords.size - idx).coerceAtMost(20)
            val hit = when {
                field == kw -> base + priorityAdjust
                kw.length >= 3 && Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(field) -> (base - 10) + priorityAdjust
                kw.length >= 4 && field.contains(kw) -> (base - 18) + priorityAdjust
                else -> 0
            }
            if (hit > best) best = hit
        }
        return best
    }

    fun formatSilentContextForPrompt(nodes: List<SilentScreenNode>, maxNodes: Int = 24): String {
        if (nodes.isEmpty()) return ""
        return nodes.take(maxNodes).mapIndexed { idx, n ->
            val label = n.label.ifBlank { n.text.ifBlank { n.contentDescription } }.take(60)
            val tag = if (n.isClickable) "[clickable]" else if (n.isEditable) "[input]" else ""
            "${idx + 1}. $label $tag @(${n.centerX},${n.centerY})".trim()
        }.joinToString("\n")
    }

    private fun normalize(value: String): String {
        return value.trim()
            .lowercase(Locale.US)
            .replace(Regex("[_/\\-]"), " ")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
