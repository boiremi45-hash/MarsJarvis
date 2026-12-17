package com.example.ai

import java.util.Locale

data class CachedAiAnswer(
    val normalizedKey: String,
    val tokens: Set<String>,
    val answer: String,
    val providerUsed: String,
    val cachedAtMs: Long
)

object AiResponseCacheHelper {
    const val DEFAULT_TTL_MS: Long = 60L * 60L * 1000L // 1 hour
    const val SIMILARITY_THRESHOLD: Double = 0.85

    private val leadingFillerRegex = Regex(
        "^(?:hey\\s+|hi\\s+|hello\\s+|ok\\s+|okay\\s+)?(?:mars\\s+|jarvis\\s+|luna\\s+|tony\\s+)?(?:please\\s+)?(?:can you\\s+|could you\\s+|would you\\s+)?(?:please\\s+)?(?:tell me\\s+|explain to me\\s+|explain\\s+)?",
        RegexOption.IGNORE_CASE
    )
    private val nonWordRegex = Regex("[^a-z0-9\\s]+")
    private val whitespaceRegex = Regex("\\s+")

    private val stopWords = setOf(
        "a", "an", "the", "is", "are", "was", "were", "be", "been", "to", "of",
        "in", "on", "at", "for", "with", "about", "by", "me", "my", "please", "do", "does"
    )

    private val dynamicOrLiveKeywords = listOf(
        "what time", "current time", "time is it", "today", "tomorrow", "yesterday",
        "weather", "forecast", "temperature", "right now", "latest", "recent", "news",
        "price", "stock", "bitcoin", "crypto", "exchange rate", "score", "match",
        "battery", "date", "what day", "who won", "this week", "this month", "live"
    )

    private val actionPrefixes = listOf(
        "open ", "launch ", "start ", "close ", "call ", "dial ", "text ", "message ",
        "send ", "whatsapp ", "search ", "google ", "play ", "pause ", "stop ", "turn on ",
        "turn off ", "toggle ", "enable ", "disable ", "set alarm", "set a timer",
        "set timer", "remind me", "add task", "create note", "take a note", "delete ",
        "uninstall ", "remove ", "tap ", "click ", "press ", "scroll ", "swipe ",
        "navigate ", "directions ", "screenshot", "take a screenshot", "increase ",
        "decrease ", "volume ", "brightness ", "explain this", "explain the screen",
        "explain what is on", "go to ", "post ", "comment ", "reply ", "pay ", "transfer "
    )

    private val pronounRegex = Regex(
        "\\b(?:it|its|it's|that|that's|this|these|those|him|her|his|them|they|their|he|she)\\b",
        RegexOption.IGNORE_CASE
    )

    fun normalizeQuestion(raw: String): String {
        val lower = raw.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return ""
        val withoutPunctuation = nonWordRegex.replace(lower, " ")
        val collapsed = whitespaceRegex.replace(withoutPunctuation, " ").trim()
        val stripped = leadingFillerRegex.replace(collapsed, "").trim()
        return stripped.ifEmpty { collapsed }
    }

    fun tokenize(normalized: String): Set<String> {
        if (normalized.isBlank()) return emptySet()
        val all = normalized.split(' ').filter { it.length >= 2 }
        val meaningful = all.filterNot { it in stopWords }.toSet()
        return if (meaningful.size >= 2) meaningful else all.toSet()
    }

    fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val intersection = a.count { it in b }
        val union = a.size + b.size - intersection
        return if (union == 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    fun shouldBypassCache(
        rawPrompt: String,
        isScreenQuestion: Boolean = false,
        hasPronounReference: Boolean = false
    ): Boolean {
        if (isScreenQuestion || hasPronounReference) return true
        val lower = rawPrompt.trim().lowercase(Locale.US)
        if (lower.length < 4) return true
        if (dynamicOrLiveKeywords.any { lower.contains(it) }) return true
        if (actionPrefixes.any { lower.startsWith(it) }) return true
        if (pronounRegex.containsMatchIn(lower)) return true
        return false
    }
}

class AiResponseCache(
    private val ttlMs: Long = AiResponseCacheHelper.DEFAULT_TTL_MS,
    private val maxEntries: Int = 60
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, CachedAiAnswer>(maxEntries + 1, 0.75f, true)

    fun get(rawPrompt: String, nowMs: Long = System.currentTimeMillis()): CachedAiAnswer? {
        val key = AiResponseCacheHelper.normalizeQuestion(rawPrompt)
        if (key.isEmpty()) return null
        val queryTokens = AiResponseCacheHelper.tokenize(key)

        synchronized(lock) {
            pruneExpiredLocked(nowMs)

            val exact = entries[key]
            if (exact != null) return exact

            if (queryTokens.size < 3) return null

            var bestMatch: CachedAiAnswer? = null
            var bestScore = 0.0
            for (candidate in entries.values) {
                if (candidate.tokens.size < 3) continue
                val score = AiResponseCacheHelper.jaccardSimilarity(queryTokens, candidate.tokens)
                if (score >= AiResponseCacheHelper.SIMILARITY_THRESHOLD && score > bestScore) {
                    bestScore = score
                    bestMatch = candidate
                }
            }
            if (bestMatch != null) {
                // Touch in access-order map
                entries[bestMatch.normalizedKey]
            }
            return bestMatch
        }
    }

    fun put(
        rawPrompt: String,
        answer: String,
        providerUsed: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val trimmedAnswer = answer.trim()
        if (trimmedAnswer.isEmpty()) return
        val key = AiResponseCacheHelper.normalizeQuestion(rawPrompt)
        if (key.isEmpty()) return
        val tokens = AiResponseCacheHelper.tokenize(key)

        synchronized(lock) {
            pruneExpiredLocked(nowMs)
            entries[key] = CachedAiAnswer(
                normalizedKey = key,
                tokens = tokens,
                answer = trimmedAnswer,
                providerUsed = providerUsed,
                cachedAtMs = nowMs
            )
            while (entries.size > maxEntries) {
                val eldestKey = entries.entries.firstOrNull()?.key ?: break
                entries.remove(eldestKey)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    private fun pruneExpiredLocked(nowMs: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val item = iterator.next().value
            if (nowMs - item.cachedAtMs > ttlMs) {
                iterator.remove()
            }
        }
    }
}

/**
 * Buffers streamed AI tokens so plain-text answers begin speaking within the first
 * natural clause/sentence (< 1s from first token), while JSON action plans starting
 * with '{' or '```' are held quietly until complete and never read aloud as raw JSON.
 */
class StreamSpeechBuffer(
    private val minFirstClauseChars: Int = 32,
    private val minSentenceChars: Int = 18,
    private val maxUnpunctuatedChars: Int = 140
) {
    enum class Mode { UNDECIDED, PLAIN_STREAM, JSON_HOLD }

    private var currentMode: Mode = Mode.UNDECIDED
    private val pending = StringBuilder()
    private var emittedCount: Int = 0

    val mode: Mode get() = currentMode
    val hasEmittedAny: Boolean get() = emittedCount > 0

    fun append(delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        if (currentMode == Mode.JSON_HOLD) return emptyList()

        pending.append(delta)

        if (currentMode == Mode.UNDECIDED) {
            val trimmed = pending.toString().trimStart()
            if (trimmed.isEmpty()) return emptyList()
            val firstChar = trimmed[0]
            if (firstChar == '{' || firstChar == '`' || firstChar == '[') {
                currentMode = Mode.JSON_HOLD
                pending.clear()
                return emptyList()
            }
            if (trimmed.length >= 12 || firstChar.isLetterOrDigit() || firstChar == '"' || firstChar == '\'') {
                currentMode = Mode.PLAIN_STREAM
            } else {
                return emptyList()
            }
        }

        return drainReadyChunks()
    }

    fun flushRemaining(): List<String> {
        if (currentMode != Mode.PLAIN_STREAM) {
            pending.clear()
            return emptyList()
        }
        val tail = pending.toString().trim()
        pending.clear()
        if (tail.isEmpty()) return emptyList()
        emittedCount++
        return listOf(tail)
    }

    fun reset() {
        currentMode = Mode.UNDECIDED
        pending.clear()
        emittedCount = 0
    }

    private fun drainReadyChunks(): List<String> {
        val output = mutableListOf<String>()
        while (pending.isNotEmpty()) {
            val text = pending.toString()
            val splitIndex = findSplitIndex(text, isFirstChunk = emittedCount == 0)
            if (splitIndex <= 0) break
            val chunk = text.substring(0, splitIndex).trim()
            pending.delete(0, splitIndex)
            if (chunk.isNotEmpty()) {
                output.add(chunk)
                emittedCount++
            }
        }
        return output
    }

    private fun findSplitIndex(text: String, isFirstChunk: Boolean): Int {
        val len = text.length
        // 1. Prefer newline breaks
        for (i in 0 until len) {
            if (text[i] == '\n' && i >= minSentenceChars) {
                return i + 1
            }
        }
        // 2. Sentence boundaries (. ! ?) followed by whitespace
        for (i in 0 until len - 1) {
            val c = text[i]
            val next = text[i + 1]
            if ((c == '.' || c == '!' || c == '?') && next.isWhitespace() && i + 1 >= minSentenceChars) {
                // Avoid splitting on common decimals like 3.14 or abbreviations like "e.g."
                val prev = if (i > 0) text[i - 1] else ' '
                if (c == '.' && prev.isDigit()) continue
                return i + 1
            }
        }
        // 3. For the very first chunk, speak quickly on comma/colon/semicolon once long enough
        if (isFirstChunk && len >= minFirstClauseChars) {
            for (i in minFirstClauseChars - 1 until len - 1) {
                val c = text[i]
                if ((c == ',' || c == ';' || c == ':') && text[i + 1].isWhitespace()) {
                    return i + 1
                }
            }
        }
        // 4. Safety cap for long unpunctuated run-on sentences
        if (len >= maxUnpunctuatedChars) {
            val spaceIdx = text.lastIndexOf(' ', maxUnpunctuatedChars - 1)
            if (spaceIdx > minSentenceChars) return spaceIdx + 1
        }
        return -1
    }
}
