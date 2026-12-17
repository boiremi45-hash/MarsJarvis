package com.example.ai

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class CachedAiAnswer(
    val normalizedKey: String,
    val tokens: Set<String>,
    val answer: String,
    val providerUsed: String,
    val cachedAtMs: Long
)

object AiResponseCacheHelper {
    const val DEFAULT_TTL_MS: Long = 60L * 60L * 1000L // 1 hour
    const val CACHE_LOOKUP_TIMEOUT_MS: Long = 500L // 0.5s bounded cache lookup timeout
    const val DUPLICATE_COMMAND_WINDOW_MS: Long = 500L // 0.5s duplicate-dispatch guard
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

    private val deviceActionKeywordRegex = Regex(
        "\\b(?:open|launch|start|close|call|dial|ring|phone|text|sms|message|send|whatsapp|telegram|instagram|tiktok|youtube|spotify|netflix|facebook|twitter|chrome|maps|gmail|play|pause|resume|skip|next|previous|turn on|turn off|toggle|enable|disable|alarm|timer|remind|reminder|note|notes|task|tasks|todo|delete|uninstall|remove|clear|tap|click|press|scroll|swipe|go back|go home|navigate|directions|screenshot|screen|visible|volume|brightness|flashlight|torch|wifi|bluetooth|location|settings|battery|camera|photo|selfie|picture|pay|transfer|post|comment|reply|contact|contacts|app|apps|install|calendar|schedule|storage|scan|share|hide orb|show orb|star|hash)\\b",
        RegexOption.IGNORE_CASE
    )

    fun needsDeviceActionContext(rawPrompt: String): Boolean {
        val lower = rawPrompt.trim().lowercase(Locale.US)
        if (lower.isEmpty()) return false
        if (lower.contains('*') || lower.contains('#')) return true
        if (actionPrefixes.any { lower.startsWith(it) }) return true
        if (pronounRegex.containsMatchIn(lower)) return true
        return deviceActionKeywordRegex.containsMatchIn(lower)
    }

    fun shouldBypassCache(
        rawPrompt: String,
        isScreenQuestion: Boolean = false,
        hasPronounReference: Boolean = false
    ): Boolean {
        if (isScreenQuestion || hasPronounReference) return true
        val lower = rawPrompt.trim().lowercase(Locale.US)
        if (lower.length < 2) return true
        if (dynamicOrLiveKeywords.any { lower.contains(it) }) return true
        if (actionPrefixes.any { lower.startsWith(it) }) return true
        if (pronounRegex.containsMatchIn(lower)) return true
        return false
    }
}

/**
 * Suppresses accidental duplicate dispatch of the exact same command within [windowMs] (default 0.5s)
 * while still allowing intentional repeated questions after the window to hit [AiResponseCache].
 */
class DuplicateCommandGuard(
    private val windowMs: Long = AiResponseCacheHelper.DUPLICATE_COMMAND_WINDOW_MS
) {
    private val lock = Any()
    private var lastKey: String = ""
    private var lastAcceptedAtMs: Long = 0L

    fun shouldSuppress(rawCommand: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = AiResponseCacheHelper.normalizeQuestion(rawCommand)
        if (key.isEmpty()) return false
        synchronized(lock) {
            if (key == lastKey && nowMs - lastAcceptedAtMs in 0L until windowMs) {
                return true
            }
            lastKey = key
            lastAcceptedAtMs = nowMs
            return false
        }
    }

    fun reset() {
        synchronized(lock) {
            lastKey = ""
            lastAcceptedAtMs = 0L
        }
    }
}

class AiResponseCache(
    private val ttlMs: Long = AiResponseCacheHelper.DEFAULT_TTL_MS,
    private val maxEntries: Int = 80
) {
    private val lock = Any()
    private val exactIndex = ConcurrentHashMap<String, CachedAiAnswer>(maxEntries + 1)
    private val entries = LinkedHashMap<String, CachedAiAnswer>(maxEntries + 1, 0.75f, true)

    fun get(rawPrompt: String, nowMs: Long = System.currentTimeMillis()): CachedAiAnswer? {
        val key = AiResponseCacheHelper.normalizeQuestion(rawPrompt)
        if (key.isEmpty()) return null

        // Lock-free O(1) fast path for exact normalized matches
        val fastHit = exactIndex[key]
        if (fastHit != null) {
            if (nowMs - fastHit.cachedAtMs <= ttlMs) {
                return fastHit
            } else {
                exactIndex.remove(key, fastHit)
            }
        }

        val queryTokens = AiResponseCacheHelper.tokenize(key)
        if (queryTokens.size < 3) return null

        synchronized(lock) {
            pruneExpiredLocked(nowMs)

            val exact = entries[key]
            if (exact != null) return exact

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
        val item = CachedAiAnswer(
            normalizedKey = key,
            tokens = tokens,
            answer = trimmedAnswer,
            providerUsed = providerUsed,
            cachedAtMs = nowMs
        )

        exactIndex[key] = item
        synchronized(lock) {
            pruneExpiredLocked(nowMs)
            entries[key] = item
            while (entries.size > maxEntries) {
                val eldestKey = entries.entries.firstOrNull()?.key ?: break
                entries.remove(eldestKey)
                exactIndex.remove(eldestKey)
            }
        }
    }

    fun clear() {
        exactIndex.clear()
        synchronized(lock) {
            entries.clear()
        }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    private fun pruneExpiredLocked(nowMs: Long) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.cachedAtMs > ttlMs) {
                iterator.remove()
                exactIndex.remove(entry.key, entry.value)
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
    private val minFirstClauseChars: Int = 26,
    private val minFirstSentenceChars: Int = 5,
    private val minSentenceChars: Int = 14,
    private val maxUnpunctuatedChars: Int = 120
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
        val requiredSentenceChars = if (isFirstChunk) minFirstSentenceChars else minSentenceChars
        // 1. Prefer newline breaks
        for (i in 0 until len) {
            if (text[i] == '\n' && i >= requiredSentenceChars) {
                return i + 1
            }
        }
        // 2. Sentence boundaries (. ! ?) followed by whitespace
        for (i in 0 until len - 1) {
            val c = text[i]
            val next = text[i + 1]
            if ((c == '.' || c == '!' || c == '?') && next.isWhitespace() && i + 1 >= requiredSentenceChars) {
                val prev = if (i > 0) text[i - 1] else ' '
                if (c == '.' && prev.isDigit()) continue
                return i + 1
            }
        }
        // 3. For the very first chunk, speak quickly on comma/colon/semicolon once long enough
        if (isFirstChunk && len >= minFirstClauseChars) {
            for (i in (minFirstClauseChars - 1).coerceAtLeast(1) until len - 1) {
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
