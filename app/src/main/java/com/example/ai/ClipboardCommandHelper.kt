package com.example.ai

import java.util.Locale

enum class CopyCommandKind {
    SPECIFIC_TEXT,
    HIGHLIGHTED_OR_LAST_REPLY,
    LAST_REPLY,
    SCREEN_ALL_TEXT,
    CODE,
    LINK,
    NUMBER,
    PASSWORD
}

data class CopyCommandRequest(
    val kind: CopyCommandKind,
    val specificText: String = ""
)

/**
 * Pure JVM-testable helper for Jarvis-style Copy to Keyboard/Clipboard & Paste commands.
 */
object ClipboardCommandHelper {

    private val leadingWakeRegex = Regex(
        "^(?:hey\\s+|hi\\s+|ok\\s+|okay\\s+)?(?:mars\\s+|jarvis\\s+|luna\\s+|tony\\s+)?(?:please\\s+)?(?:can\\s+you\\s+|could\\s+you\\s+)?",
        RegexOption.IGNORE_CASE
    )

    private val fencedCodeRegex = Regex("```(?:[a-zA-Z0-9_+#.-]*)\\s*\\n?([\\s\\S]*?)```")
    private val inlineCodeRegex = Regex("`([^`\\n]{3,})`")
    private val urlRegex = Regex("https?://[^\\s<>\"')\\]]+", RegexOption.IGNORE_CASE)
    private val domainRegex = Regex("\\b(?:www\\.)?[a-z0-9-]+(?:\\.[a-z0-9-]+)+(?:/[^\\s<>\"')]*)?", RegexOption.IGNORE_CASE)
    private val phoneRegex = Regex("(?<!\\w)(?:\\+?\\d[\\d\\s().-]{6,}\\d)(?!\\w)")
    private val passwordLineRegex = Regex(
        "(?:password|passcode|pin|secret|key|token)\\s*(?:is|:|=)\\s*[\"']?([^\\s\"',;]{4,})[\"']?",
        RegexOption.IGNORE_CASE
    )

    private val lastReplyPhrases = setOf(
        "copy your last answer",
        "copy your last reply",
        "copy your last message",
        "copy your last response",
        "copy last answer",
        "copy last reply",
        "copy last message",
        "copy last response",
        "copy what you just said",
        "copy what you said",
        "copy that answer",
        "copy the last answer",
        "copy the last reply",
        "copy your answer",
        "copy your reply",
        "copy your response"
    )

    private val genericThisPhrases = setOf(
        "copy this",
        "copy that",
        "copy it",
        "copy am",
        "copy this text",
        "copy that text",
        "copy this paragraph",
        "copy that paragraph",
        "copy this message",
        "copy that message",
        "copy to keyboard",
        "copy to clipboard",
        "copy this to keyboard",
        "copy this to clipboard",
        "copy that to keyboard",
        "copy that to clipboard",
        "copy am to keyboard",
        "copy am to clipboard",
        "copy text to keyboard",
        "copy text to clipboard",
        "copy highlighted",
        "copy highlighted text",
        "copy the highlighted text"
    )

    private val screenAllPhrases = setOf(
        "copy the text on screen",
        "copy text on screen",
        "copy text on the screen",
        "copy the text on the screen",
        "copy text on my screen",
        "copy everything on screen",
        "copy everything on the screen",
        "copy everything on my screen",
        "copy all text on screen",
        "copy all text on the screen",
        "copy all on screen",
        "copy screen text",
        "copy this page",
        "copy whole page",
        "copy entire screen",
        "copy entire page"
    )

    private val codePhrases = setOf(
        "copy the code",
        "copy code",
        "copy this code",
        "copy that code",
        "copy code block",
        "copy the code block",
        "copy the snippet",
        "copy snippet"
    )

    private val linkPhrases = setOf(
        "copy the link",
        "copy link",
        "copy this link",
        "copy that link",
        "copy the url",
        "copy url",
        "copy this url",
        "copy website link",
        "copy the website link"
    )

    private val numberPhrases = setOf(
        "copy the number",
        "copy number",
        "copy this number",
        "copy that number",
        "copy phone number",
        "copy the phone number",
        "copy that phone number",
        "copy this phone number"
    )

    private val passwordPhrases = setOf(
        "copy the password",
        "copy password",
        "copy this password",
        "copy that password",
        "copy the passcode",
        "copy passcode",
        "copy the pin",
        "copy the key",
        "copy the token"
    )

    private val pastePhrases = setOf(
        "paste",
        "paste it",
        "paste that",
        "paste am",
        "paste am here",
        "paste here",
        "paste it here",
        "paste that here",
        "paste clipboard",
        "paste from clipboard",
        "paste text",
        "paste the text"
    )

    fun parseCopyCommand(rawPrompt: String): CopyCommandRequest? {
        val trimmed = rawPrompt.trim()
        if (trimmed.isBlank()) return null
        val stripped = leadingWakeRegex.replace(trimmed, "").trim()
        if (!stripped.lowercase(Locale.US).startsWith("copy ")) return null

        val norm = stripped
            .lowercase(Locale.US)
            .replace(Regex("[.?!]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        return when {
            norm in screenAllPhrases -> CopyCommandRequest(CopyCommandKind.SCREEN_ALL_TEXT)
            norm in lastReplyPhrases -> CopyCommandRequest(CopyCommandKind.LAST_REPLY)
            norm in codePhrases -> CopyCommandRequest(CopyCommandKind.CODE)
            norm in linkPhrases -> CopyCommandRequest(CopyCommandKind.LINK)
            norm in numberPhrases -> CopyCommandRequest(CopyCommandKind.NUMBER)
            norm in passwordPhrases -> CopyCommandRequest(CopyCommandKind.PASSWORD)
            norm in genericThisPhrases -> CopyCommandRequest(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY)
            else -> {
                // Specific text: e.g. "Copy hello world" -> preserve exact casing/punctuation after "copy "
                val specific = stripped
                    .replaceFirst(Regex("^copy\\s+", RegexOption.IGNORE_CASE), "")
                    .removeSuffix(".")
                    .trim()
                    .removeSurrounding("\"")
                    .removeSurrounding("'")
                    .trim()
                if (specific.isBlank()) {
                    null
                } else {
                    CopyCommandRequest(
                        kind = CopyCommandKind.SPECIFIC_TEXT,
                        specificText = specific
                    )
                }
            }
        }
    }

    fun isPasteCommand(rawPrompt: String): Boolean {
        val trimmed = rawPrompt.trim()
        if (trimmed.isBlank()) return false
        val stripped = leadingWakeRegex.replace(trimmed, "").trim()
        val norm = stripped
            .lowercase(Locale.US)
            .replace(Regex("[.?!]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return norm in pastePhrases
    }

    fun hasCodeBlock(text: String): Boolean {
        if (text.isBlank()) return false
        return fencedCodeRegex.containsMatchIn(text) || inlineCodeRegex.containsMatchIn(text)
    }

    fun extractCodeBlock(text: String): String? {
        if (text.isBlank()) return null
        val fencedMatches = fencedCodeRegex.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .toList()
        if (fencedMatches.isNotEmpty()) {
            return fencedMatches.joinToString("\n\n")
        }
        val inline = inlineCodeRegex.find(text)?.groupValues?.getOrNull(1)?.trim()
        return inline?.takeIf { it.isNotBlank() }
    }

    fun extractUrl(text: String): String? {
        if (text.isBlank()) return null
        val full = urlRegex.find(text)?.value?.trimEnd('.', ',', ';')
        if (!full.isNullOrBlank()) return full
        val bare = domainRegex.find(text)?.value?.trimEnd('.', ',', ';')
        return bare?.takeIf { it.contains('.') && it.length >= 4 }
    }

    fun extractPhoneOrNumber(text: String): String? {
        if (text.isBlank()) return null
        val phone = phoneRegex.find(text)?.value?.trim()
        if (!phone.isNullOrBlank()) return phone
        val fallbackDigits = Regex("\\b\\d{4,}\\b").find(text)?.value?.trim()
        return fallbackDigits?.takeIf { it.isNotBlank() }
    }

    fun extractPassword(text: String): String? {
        if (text.isBlank()) return null
        return passwordLineRegex.find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    fun formatCopiedConfirmation(copiedText: String): String {
        val compact = copiedText.replace(Regex("\\s+"), " ").trim()
        val snippet = if (compact.length > 60) {
            compact.take(60).trimEnd() + "..."
        } else {
            compact
        }
        return "Copied \u2705 - $snippet Now paste anywhere."
    }

    fun formatPreview(text: String, maxChars: Int = 80): String {
        val compact = text.replace(Regex("\\s+"), " ").trim()
        return if (compact.length > maxChars) compact.take(maxChars).trimEnd() + "..." else compact
    }
}
